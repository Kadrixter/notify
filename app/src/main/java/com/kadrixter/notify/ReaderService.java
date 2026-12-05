package com.kadrixter.notify;

import android.app.Notification;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Reads new notifications aloud while one of the selected Bluetooth devices is connected. */
public class ReaderService extends NotificationListenerService {
    private static volatile ReaderService instance;

    private TextToSpeech tts;
    private boolean ttsReady;
    private BtWatcher bt;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private final Map<String, String> lastSpoken = new HashMap<>();
    private int pending = 0;

    @Override
    public void onListenerConnected() {
        instance = this;
        audio = getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs).build();
        bt = new BtWatcher(this);
        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            int r = tts.setLanguage(new Locale("pl", "PL"));
            if (r < 0) tts.setLanguage(Locale.getDefault());
            tts.setAudioAttributes(attrs);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { finished(); }
                @Override public void onError(String id) { finished(); }
            });
            ttsReady = true;
        });
    }

    @Override
    public void onListenerDisconnected() {
        shutdown();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (instance == this) instance = null;
        if (tts != null) { tts.shutdown(); tts = null; }
        ttsReady = false;
        if (bt != null) { bt.close(); bt = null; }
    }

    static ReaderService get() { return instance; }

    /** Name of the selected device that is connected right now, or "" (null if service is off). */
    static String activeDevice(Context ctx) {
        ReaderService s = instance;
        if (s == null || s.bt == null) return null;
        return s.bt.selectedConnected(ctx);
    }

    /** Re-opens Bluetooth proxies after the permission has been granted. */
    void refreshBluetooth() {
        if (bt != null) bt.close();
        bt = new BtWatcher(this);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!Prefs.enabled(this) || !ttsReady || bt == null) return;
        if (sbn.getPackageName().equals(getPackageName())) return;
        if (bt.selectedConnected(this).isEmpty()) return;

        Notification n = sbn.getNotification();
        if ((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_GROUP_SUMMARY
                | Notification.FLAG_FOREGROUND_SERVICE)) != 0) return;
        String cat = n.category;
        if (Notification.CATEGORY_PROGRESS.equals(cat) || Notification.CATEGORY_SERVICE.equals(cat)
                || Notification.CATEGORY_TRANSPORT.equals(cat) || Notification.CATEGORY_SYSTEM.equals(cat)) return;

        String text = extract(n.extras);
        if (text == null || text.isEmpty()) return;
        String key = sbn.getKey();
        if (text.equals(lastSpoken.get(key))) return;
        lastSpoken.put(key, text);
        if (lastSpoken.size() > 200) lastSpoken.clear();
        speak(text);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        lastSpoken.remove(sbn.getKey());
    }

    /** "Sender: message" — uses MessagingStyle (Discord, Messenger, WhatsApp…) when available. */
    private String extract(Bundle ex) {
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence convo = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
            Bundle last = (Bundle) msgs[msgs.length - 1];
            CharSequence body = last.getCharSequence("text");
            CharSequence sender = last.getCharSequence("sender");
            if (sender == null) {
                Parcelable p = last.getParcelable("sender_person");
                if (p instanceof android.app.Person) sender = ((android.app.Person) p).getName();
            }
            if (body != null) {
                if (sender == null) return null; // own message
                String who = sender.toString();
                if (convo != null && !convo.toString().equals(who)) who += " na " + convo;
                return who + ": " + body;
            }
        }
        CharSequence body = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (body == null) body = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (body == null && title == null) return null;
        if (title == null) return body.toString();
        if (body == null) return title.toString();
        return title + ": " + body;
    }

    synchronized void speak(String text) {
        if (!ttsReady) return;
        if (pending++ == 0) audio.requestAudioFocus(focus);
        tts.speak(text.replace(":", "."), TextToSpeech.QUEUE_ADD, null, "n" + System.nanoTime());
    }

    private synchronized void finished() {
        if (pending > 0 && --pending == 0) audio.abandonAudioFocusRequest(focus);
    }
}
