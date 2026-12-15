package com.kadrixter.notify;

import android.app.Notification;
import android.app.Person;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PowerManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Reads new notifications aloud, filtered by the user's settings. */
public class ReaderService extends NotificationListenerService
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static volatile ReaderService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> lastSpoken = new HashMap<>();
    private final Map<String, Long> lastTime = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();
    private final Grouper grouper = new Grouper();
    private final Calls calls = new Calls();

    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private int ttsGen = 0;
    private BtWatcher bt;
    private BatteryMonitor battery;
    private AudioManager audio;
    private PowerManager power;
    private AudioFocusRequest activeFocus;
    private SpeechQueue queue;

    @Override
    public void onListenerConnected() {
        instance = this;
        audio = getSystemService(AudioManager.class);
        power = getSystemService(PowerManager.class);
        bt = new BtWatcher(this);
        queue = new SpeechQueue(this, new PiperEngine(this), () -> main.post(this::releaseIfIdle));
        initTts();
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(this);
        battery = new BatteryMonitor(this);
        battery.start();
    }

    @Override
    public void onListenerDisconnected() { shutdown(); }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (instance == this) instance = null;
        Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(this);
        if (queue != null) { queue.shutdown(); queue = null; }
        if (tts != null) { tts.shutdown(); tts = null; }
        ttsReady = false;
        release();
        if (battery != null) { battery.stop(); battery = null; }
        if (bt != null) { bt.close(); bt = null; }
    }

    private void initTts() {
        if (queue != null) queue.setTts(null);
        if (tts != null) tts.shutdown();
        ttsReady = false;
        final int gen = ++ttsGen;
        String engine = Prefs.str(this, "engine");
        TextToSpeech.OnInitListener l = status -> onTtsInit(gen, status);
        tts = engine.isEmpty() ? new TextToSpeech(this, l) : new TextToSpeech(this, l, engine);
    }

    private void onTtsInit(int gen, int status) {
        if (gen != ttsGen || tts == null || status != TextToSpeech.SUCCESS) return;
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { done(id); }
            @Override public void onError(String id) { done(id); }
            @Override public void onStop(String id, boolean interrupted) { done(id); }
        });
        Speech.apply(this, tts);
        if (queue != null) queue.setTts(tts);
        ttsReady = true;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        if ("batteryNotif".equals(key) || "devices".equals(key) || "cars".equals(key) || "enabled".equals(key)
                || "car_content".equals(key) || "car_rate".equals(key) || "car_volume".equals(key)) {
            if (battery != null) battery.refresh();
        } else if ("engine".equals(key)) initTts();
        else if (ttsReady && ("voice".equals(key) || "rate".equals(key) || "pitch".equals(key))) {
            Speech.apply(this, tts);
        }
    }

    static ReaderService get() { return instance; }

    boolean isReady() { return ttsReady || Piper.installed(this, Prefs.str(this, "piperPl")); }

    private void done(String id) {
        SpeechQueue q = queue;
        if (q != null) q.utteranceDone(id);
    }

    /** Name of the selected device connected right now, "" if none, null if the service is off. */
    static String activeDevice(Context ctx) {
        ReaderService s = instance;
        if (s == null || s.bt == null) return null;
        return s.bt.selectedConnected(ctx);
    }

    BtWatcher bt() { return bt; }

    void refreshBluetooth() {
        if (bt != null) bt.close();
        bt = new BtWatcher(this);
        if (battery != null) main.postDelayed(battery::refresh, 1500);
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName()) || !Prefs.bool(this, "enabled")) return;

        Notification n = sbn.getNotification();
        if (Notification.CATEGORY_CALL.equals(n.category)) {
            handleCall(sbn, n, pkg);
            return;
        }
        if ((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_GROUP_SUMMARY
                | Notification.FLAG_FOREGROUND_SERVICE)) != 0) return;
        String cat = n.category;
        if (Notification.CATEGORY_PROGRESS.equals(cat) || Notification.CATEGORY_SERVICE.equals(cat)
                || Notification.CATEGORY_TRANSPORT.equals(cat) || Notification.CATEGORY_SYSTEM.equals(cat)
                || Notification.CATEGORY_CALL.equals(cat)) return;

        Msg m = extract(n.extras);
        if (m == null) return;
        String key = sbn.getKey();
        String raw = m.sender + "|" + m.body;
        if (raw.equals(lastSpoken.get(key))) return;
        if (lastSpoken.size() > 300) lastSpoken.clear();
        lastSpoken.put(key, raw);

        String label = appLabel(pkg);
        String shown = (m.sender != null ? m.sender + ": " : "") + m.body;
        boolean car = bt != null && bt.carConnected(this);
        String reason = skipReason(pkg, key, car);
        if (reason != null) {
            History.add(label, shown, reason);
            return;
        }
        boolean cont = Prefs.bool(this, "groupSame") && grouper.continues(
                pkg + "|" + m.sender + "|" + m.convo, Prefs.integer(this, "groupGap") * 60_000L);
        String[] parts = compose(label, m, car, cont);
        if ((parts[0] + parts[1]).trim().isEmpty()) return;
        lastTime.put(key, System.currentTimeMillis());
        boolean en = Prefs.bool(this, "autoLang") && Lang.isEnglish(parts[1]);
        speakParts(parts[0], parts[1], en ? "en" : "pl", car);
        History.add(label, shown, null);
    }

    /** Announces an incoming call once: "Dzwoni Kuba" (phone) or "Discord. Dzwoni Kuba". */
    private void handleCall(StatusBarNotification sbn, Notification n, String pkg) {
        if (!Prefs.bool(this, "announceCalls") || !Calls.isIncoming(n) || !calls.firstTime(sbn.getKey())) return;
        String label = appLabel(pkg);
        String caller = Calls.caller(n);
        String reason = null;
        if (Prefs.bool(this, "requireDevice") && (bt == null || bt.selectedConnected(this).isEmpty())) {
            reason = "wybrane słuchawki niepołączone";
        } else if (Prefs.bool(this, "respectDnd") && getCurrentInterruptionFilter() > INTERRUPTION_FILTER_ALL) {
            Ranking r = new Ranking();
            RankingMap map = getCurrentRanking();
            if (map != null && map.getRanking(sbn.getKey(), r) && !r.matchesInterruptionFilter()) {
                reason = "tryb Nie przeszkadzać";
            }
        }
        if (reason == null && Prefs.bool(this, "quiet") && inQuietHours()) reason = "godziny ciszy";
        if (reason == null && !isReady()) reason = "syntezator mowy niegotowy";
        History.add(label, "Połączenie" + (caller != null ? ": " + caller : ""), reason);
        if (reason != null) return;
        grouper.reset();
        boolean car = bt != null && bt.carConnected(this);
        speakParts(Calls.text(this, pkg, label, caller), "", "pl", car);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        lastSpoken.remove(sbn.getKey());
        calls.removed(sbn.getKey());
    }

    private String skipReason(String pkg, String key, boolean car) {
        String mode = Prefs.str(this, "appMode");
        if ("white".equals(mode) && !Prefs.set(this, "white").contains(pkg)) return "aplikacja spoza białej listy";
        if ("black".equals(mode) && Prefs.set(this, "black").contains(pkg)) return "aplikacja na czarnej liście";

        if (Prefs.bool(this, "requireDevice") && (bt == null || bt.selectedConnected(this).isEmpty())) {
            return "wybrane słuchawki niepołączone";
        }

        Ranking r = new Ranking();
        RankingMap map = getCurrentRanking();
        boolean ranked = map != null && map.getRanking(key, r);
        if (Prefs.bool(this, "skipSilent") && ranked
                && r.getImportance() < android.app.NotificationManager.IMPORTANCE_DEFAULT) {
            return "ciche powiadomienie";
        }
        if (Prefs.bool(this, "respectDnd") && ranked
                && getCurrentInterruptionFilter() > INTERRUPTION_FILTER_ALL && !r.matchesInterruptionFilter()) {
            return "tryb Nie przeszkadzać";
        }
        if (Prefs.bool(this, "skipCall") && audio != null) {
            int mode2 = audio.getMode();
            if (mode2 == AudioManager.MODE_IN_CALL || mode2 == AudioManager.MODE_IN_COMMUNICATION
                    || mode2 == AudioManager.MODE_RINGTONE) return "trwa rozmowa";
        }
        if (Profile.bool(this, car, "skipScreenOn") && power != null && power.isInteractive()) return "ekran włączony";
        if (Prefs.bool(this, "quiet") && inQuietHours()) return "godziny ciszy";
        int cooldown = Prefs.integer(this, "cooldown");
        Long last = lastTime.get(key);
        if (cooldown > 0 && last != null && System.currentTimeMillis() - last < cooldown * 1000L) {
            return "przerwa dla tej rozmowy";
        }
        if (!isReady()) return "syntezator mowy niegotowy";
        return null;
    }

    private boolean inQuietHours() {
        Calendar c = Calendar.getInstance();
        int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int from = Prefs.integer(this, "quietFrom"), to = Prefs.integer(this, "quietTo");
        return from <= to ? (now >= from && now < to) : (now >= from || now < to);
    }

    // ---------------------------------------------------------------- text

    private static final class Msg {
        String sender, convo, body;
        boolean messaging;
    }

    /** Uses MessagingStyle (Discord, Messenger, WhatsApp…) when present, title + text otherwise. */
    private static Msg extract(Bundle ex) {
        Msg m = new Msg();
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence convo = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
            Bundle last = (Bundle) msgs[msgs.length - 1];
            CharSequence body = last.getCharSequence("text");
            CharSequence sender = last.getCharSequence("sender");
            if (sender == null) {
                Parcelable p = last.getParcelable("sender_person");
                if (p instanceof Person) sender = ((Person) p).getName();
            }
            if (body != null) {
                if (sender == null) return null; // our own message
                m.messaging = true;
                m.sender = sender.toString();
                if (convo != null && !convo.toString().equals(m.sender)) m.convo = convo.toString();
                m.body = body.toString();
                return m;
            }
        }
        CharSequence body = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (body == null) body = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (body == null && title == null) return null;
        m.sender = title != null ? title.toString() : null;
        m.body = body != null ? body.toString() : "";
        return m;
    }

    /** Returns {head, body}: head is who / app name, body the message. */
    private String[] compose(String label, Msg m, boolean car, boolean cont) {
        String who = m.sender;
        if (who != null && m.convo != null) who += " na " + m.convo;
        String body = clean(m.body);
        String head, text;
        switch (Profile.str(this, car, "content")) {
            case "app":
                return new String[]{"Powiadomienie z " + label, ""};
            case "sender":
                if (cont) return new String[]{"Kolejna wiadomość", ""};
                if (m.messaging) head = "Wiadomość od " + who;
                else head = who != null ? who : "Powiadomienie z " + label;
                text = "";
                break;
            default:
                if (cont) return new String[]{body.isEmpty() && who != null ? who : "", body};
                head = who != null ? who : "";
                text = body;
        }
        if (Profile.bool(this, car, "readApp")) head = head.isEmpty() ? label : label + ". " + head;
        return new String[]{head, text};
    }

    private String clean(String s) {
        if (Prefs.bool(this, "stripLinks")) s = s.replaceAll("(https?://|www\\.)\\S+", "link");
        if (Prefs.bool(this, "stripEmoji")) {
            s = s.replaceAll("<a?:\\w+:\\d+>", " ").replaceAll(":[A-Za-z_][A-Za-z0-9_]+:", " ");
            StringBuilder b = new StringBuilder();
            s.codePoints().forEach(cp -> {
                int t = Character.getType(cp);
                if (t == Character.OTHER_SYMBOL || t == Character.SURROGATE || t == Character.PRIVATE_USE
                        || cp == 0xFE0F || cp == 0x200D || (cp >= 0x1F3FB && cp <= 0x1F3FF)) return;
                b.appendCodePoint(cp);
            });
            s = b.toString();
        }
        s = s.replaceAll("\\s+", " ").trim();
        int max = Prefs.integer(this, "maxLen");
        if (max > 0 && s.length() > max) {
            int cut = s.lastIndexOf(' ', max);
            s = s.substring(0, cut > max / 2 ? cut : max) + ", i tak dalej";
        }
        return s;
    }

    private String appLabel(String pkg) {
        String l = labels.get(pkg);
        if (l != null) return l;
        try {
            PackageManager pm = getPackageManager();
            l = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            l = pkg;
        }
        labels.put(pkg, l);
        return l;
    }

    // ---------------------------------------------------------------- speaking

    void speak(String text) {
        speakParts(text, "", "pl", bt != null && bt.carConnected(this));
    }

    /** Speaks head in Polish and body in bodyLang; rate and volume come from the active profile. */
    synchronized void speakParts(String head, String body, String bodyLang, boolean car) {
        if (queue == null) return;
        boolean flush = Prefs.bool(this, "interrupt");
        if (activeFocus == null) {
            String f = Prefs.str(this, "focus");
            if (!"none".equals(f) && audio != null) {
                activeFocus = new AudioFocusRequest.Builder("pause".equals(f)
                        ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                        : AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(Speech.attrs()).build();
                audio.requestAudioFocus(activeFocus);
            }
        }
        int rate = Profile.integer(this, car, "rate");
        float volume = Profile.integer(this, car, "volume") / 100f;
        if ("en".equals(bodyLang) && !body.isEmpty()) {
            if (!head.isEmpty()) {
                enqueue(head, "pl", rate, volume, flush);
                flush = false;
            }
            enqueue(body, "en", rate, volume, flush);
        } else {
            enqueue(head.isEmpty() ? body : body.isEmpty() ? head : head + ". " + body, "pl", rate, volume, flush);
        }
    }

    /** Piper voice for the language if one is chosen and downloaded, the system voice otherwise. */
    private void enqueue(String text, String lang, int rate, float volume, boolean flush) {
        String id = Prefs.str(this, "en".equals(lang) ? "piperEn" : "piperPl");
        if (!Piper.installed(this, id)) id = null;
        queue.add(new SpeechQueue.Item(text, lang, id, rate, volume), flush);
    }

    synchronized void stopSpeaking() {
        if (queue != null) queue.stop();
        release();
    }

    private synchronized void releaseIfIdle() {
        if (queue == null || queue.pending() == 0) release();
    }

    private synchronized void release() {
        if (activeFocus != null && audio != null) audio.abandonAudioFocusRequest(activeFocus);
        activeFocus = null;
    }
}
