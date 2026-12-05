package com.kadrixter.notify;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class MainActivity extends Activity {
    private static final long UPDATE_INTERVAL_MS = 8000;
    private static final long UI_INTERVAL_MS = 2000;
    private static final String SAMPLE = "Discord. Kuba. Siema, tak brzmi wybrany głos.";

    private static volatile boolean updating = false;
    private static volatile MainActivity current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private int currentVersion;
    private boolean askedForPermission = false;
    private long lastCheck = 0;
    private int shownHistory = -1;

    private TextView status, accessState, btState, batteryState, appsSummary;
    private Button quietButton;
    private LinearLayout accessButtons, devices, history;
    private Spinner engineSpinner, voiceSpinner;
    private TextToSpeech uiTts;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if (lastCheck == 0 || now - lastCheck >= UPDATE_INTERVAL_MS) {
                lastCheck = now;
                check();
            }
            refreshState();
            handler.postDelayed(this, UI_INTERVAL_MS);
        }
    };

    // ---------------------------------------------------------------- layout

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentVersion = BuildConfigCompat.versionCode(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        LinearLayout root = Ui.vertical(this);
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, Ui.dp(this, 40));
        sv.addView(root);
        setContentView(sv);

        buildHeader(root);
        buildStatus(root);
        buildReading(root);
        buildApps(root);
        buildVoice(root);
        buildContent(root);
        buildWhenNot(root);
        buildMusic(root);
        buildBattery(root);
        buildRecommended(root);
        LinearLayout h = Ui.section(this, root, "Ostatnie powiadomienia");
        history = Ui.vertical(this);
        h.addView(history);

        requestMissingPermissions();
        initUiTts();
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout head = Ui.vertical(this);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_bell);
        int s = Ui.dp(this, 88);
        head.addView(logo, new LinearLayout.LayoutParams(s, s));
        TextView name = Ui.text(this, "Notify", 30, Ui.TEXT);
        name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
        head.addView(name);
        head.addView(Ui.text(this, "wersja " + BuildConfigCompat.versionName(this) + " (" + currentVersion + ")", 13, Ui.SUB));
        status = Ui.text(this, "Sprawdzanie aktualizacji…", 12, Ui.SUB);
        status.setGravity(Gravity.CENTER);
        head.addView(status);
        root.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    private void buildStatus(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Stan");
        accessState = Ui.text(this, "", 15, Ui.TEXT);
        accessState.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        c.addView(accessState);
        accessButtons = Ui.vertical(this);
        Ui.button(this, accessButtons, "Nadaj dostęp do powiadomień",
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        Ui.button(this, accessButtons, "Informacje o aplikacji (ustawienia z ograniczeniami)",
                v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
        c.addView(accessButtons);
        btState = Ui.text(this, "", 15, Ui.TEXT);
        btState.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        c.addView(btState);
        batteryState = Ui.text(this, "", 15, Ui.TEXT);
        batteryState.setPadding(0, 0, 0, Ui.dp(this, 6));
        c.addView(batteryState);
    }

    private void buildReading(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Czytanie");
        Ui.toggle(this, c, "Czytaj powiadomienia", null, "enabled", null);
        Ui.toggle(this, c, "Tylko przy wybranych słuchawkach",
                "Wyłączone = czyta zawsze, także przez głośnik", "requireDevice", null);
        TextView t = Ui.text(this, "Wybrane urządzenia Bluetooth", 13, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        c.addView(t);
        devices = Ui.vertical(this);
        c.addView(devices);
    }

    private void buildApps(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Aplikacje");
        appsSummary = Ui.text(this, "", 15, Ui.TEXT);
        appsSummary.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(appsSummary);
        Ui.button(this, c, "Biała / czarna lista aplikacji",
                v -> startActivity(new Intent(this, AppsActivity.class)));
    }

    private void buildVoice(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Głos");
        engineSpinner = Ui.spinner(this, c, "Silnik mowy (zainstalowane w telefonie)");
        voiceSpinner = Ui.spinner(this, c, "Głos");
        Ui.seek(this, c, "Szybkość", "rate", 50, 250, 1, v -> String.format(Locale.US, "%.2f×", v / 100f));
        Ui.seek(this, c, "Wysokość", "pitch", 50, 200, 1, v -> String.format(Locale.US, "%.2f×", v / 100f));
        Ui.seek(this, c, "Głośność", "volume", 10, 100, 1, v -> v + "%");
        LinearLayout r = Ui.row(this, c);
        Ui.button(this, r, "▶ Test", v -> test());
        Ui.button(this, r, "■ Stop", v -> {
            ReaderService s = ReaderService.get();
            if (s != null) s.stopSpeaking();
            if (uiTts != null) uiTts.stop();
        });
        LinearLayout r2 = Ui.row(this, c);
        Ui.button(this, r2, "Pobierz głosy", v -> installVoices());
        Ui.button(this, r2, "Ustawienia mowy", v -> openTtsSettings());
    }

    private void buildContent(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Co czytać");
        Spinner content = Ui.spinner(this, c, "Treść");
        Ui.bind(content, Arrays.asList("Kto pisze + wiadomość", "Tylko kto pisze", "Tylko nazwa aplikacji"),
                Arrays.asList("full", "sender", "app"), "content", null);
        Ui.toggle(this, c, "Mów nazwę aplikacji", "np. „Discord. Kuba. Siema”", "readApp", null);
        Ui.seek(this, c, "Maks. długość", "maxLen", 0, 50, 10, v -> v == 0 ? "bez limitu" : v + " znaków");
        Ui.toggle(this, c, "Linki jako słowo „link”", null, "stripLinks", null);
        Ui.toggle(this, c, "Pomijaj emoji", "także :emotki: z Discorda", "stripEmoji", null);
        Ui.toggle(this, c, "Nowe przerywa poprzednie", "Wyłączone = czyta po kolei", "interrupt", null);
    }

    private void buildWhenNot(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Kiedy nie czytać");
        Ui.toggle(this, c, "Podczas rozmowy", "telefon, Discord voice, WhatsApp, Messenger…", "skipCall", null);
        Ui.toggle(this, c, "W trybie Nie przeszkadzać", null, "respectDnd", null);
        Ui.toggle(this, c, "Ciche powiadomienia", "te bez dźwięku, np. reklamy i promocje", "skipSilent", null);
        Ui.toggle(this, c, "Gdy ekran jest włączony", "bo i tak widzisz powiadomienie", "skipScreenOn", null);
        Ui.seek(this, c, "Przerwa dla tej samej rozmowy", "cooldown", 0, 30, 1, v -> v == 0 ? "brak" : v + " s");
        Ui.toggle(this, c, "Godziny ciszy", null, "quiet", null);
        quietButton = Ui.button(this, c, "", v -> pickQuietHours());
        updateQuietButton();
    }

    private void buildMusic(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Muzyka w tle");
        Spinner s = Ui.spinner(this, c, "Podczas czytania");
        Ui.bind(s, Arrays.asList("Ściszaj muzykę", "Pauzuj muzykę", "Nic nie zmieniaj"),
                Arrays.asList("duck", "pause", "none"), "focus", null);
    }

    private void buildBattery(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Bateria słuchawek");
        Ui.toggle(this, c, "Bateria w powiadomieniu", "lewa, prawa i etui na pasku powiadomień", "batteryNotif", null);
        Ui.toggle(this, c, "Ostrzeżenie głosem", "gdy słuchawki spadną do 15%", "lowBatteryVoice", null);
        TextView t = Ui.text(this, "AirPods / Beats: lewa, prawa i etui.\n"
                + "Słuchawki z Google Fast Pair (Sony, JBL, Soundcore, Nothing, Realme, OnePlus, Pixel Buds…): "
                + "lewa, prawa i etui, jeśli je rozgłaszają (zwykle po otwarciu etui).\n"
                + "Pozostałe: jeden poziom baterii, taki jak w ustawieniach Bluetooth.", 13, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        c.addView(t);
    }

    private void buildRecommended(LinearLayout root) {
        LinearLayout c = Ui.section(this, root, "Rekomendacje");
        TextView t = Ui.text(this, "Jednym kliknięciem: tylko komunikatory, krótko i bez spamu.", 14, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(t);
        Ui.button(this, c, "Zastosuj rekomendowane ustawienia", v -> new AlertDialog.Builder(this)
                .setTitle("Rekomendowane ustawienia")
                .setMessage("• Biała lista: zainstalowane komunikatory (Discord, Messenger, WhatsApp, Telegram, SMS, Instagram…)\n"
                        + "• Nazwa aplikacji przed wiadomością\n"
                        + "• Maks. 200 znaków, linki jako „link”, bez emoji\n"
                        + "• Nie czyta podczas rozmów, w trybie Nie przeszkadzać ani cichych powiadomień\n"
                        + "• 3 s przerwy dla tej samej rozmowy – grupy nie zaspamują\n"
                        + "• Muzyka ściszana, nie pauzowana\n"
                        + "• Szybkość 1,10×")
                .setPositiveButton("Zastosuj", (d, w) -> applyRecommended())
                .setNegativeButton("Anuluj", null)
                .show());
    }

    private void applyRecommended() {
        Set<String> white = Prefs.set(this, "white");
        for (String pkg : AppsActivity.MESSENGERS) {
            try {
                getPackageManager().getPackageInfo(pkg, 0);
                white.add(pkg);
            } catch (Exception ignored) { }
        }
        Prefs.put(this, "white", white);
        Prefs.put(this, "appMode", "white");
        Prefs.put(this, "enabled", true);
        Prefs.put(this, "requireDevice", true);
        Prefs.put(this, "content", "full");
        Prefs.put(this, "readApp", true);
        Prefs.put(this, "maxLen", 200);
        Prefs.put(this, "stripLinks", true);
        Prefs.put(this, "stripEmoji", true);
        Prefs.put(this, "interrupt", false);
        Prefs.put(this, "skipCall", true);
        Prefs.put(this, "respectDnd", true);
        Prefs.put(this, "skipSilent", true);
        Prefs.put(this, "skipScreenOn", false);
        Prefs.put(this, "cooldown", 3);
        Prefs.put(this, "focus", "duck");
        Prefs.put(this, "rate", 110);
        recreate();
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        current = this;
        loadDevices();
        shownHistory = -1;
        lastCheck = 0;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
        if (current == this) current = null;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        if (uiTts != null) uiTts.shutdown();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        ReaderService s = ReaderService.get();
        if (s != null) s.refreshBluetooth();
        loadDevices();
    }

    private void requestMissingPermissions() {
        List<String> need = new ArrayList<>();
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            need.add(Manifest.permission.BLUETOOTH_CONNECT);
            need.add(Manifest.permission.BLUETOOTH_SCAN);
        } else {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        need.removeIf(p -> checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    // ---------------------------------------------------------------- state

    private boolean hasNotificationAccess() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(this, ReaderService.class).flattenToString());
    }

    private void refreshState() {
        boolean granted = hasNotificationAccess();
        ReaderService s = ReaderService.get();
        accessButtons.setVisibility(granted ? View.GONE : View.VISIBLE);
        if (!granted) {
            accessState.setText("✕ Brak dostępu do powiadomień.\nJeśli przełącznik jest wyszarzony: Informacje o aplikacji → ⋮ → „Zezwalaj na ustawienia z ograniczeniami”.");
        } else if (s == null) {
            accessState.setText("… Usługa czytania się uruchamia");
        } else {
            accessState.setText(s.isReady() ? "✓ Dostęp do powiadomień, syntezator gotowy" : "… Syntezator mowy się ładuje");
        }

        String bt;
        if (!Prefs.bool(this, "enabled")) bt = "○ Czytanie wyłączone";
        else if (!Prefs.bool(this, "requireDevice")) bt = "● Czytam zawsze (bez wymogu słuchawek)";
        else if (!BtWatcher.hasPermission(this)) bt = "✕ Brak uprawnienia „Urządzenia w pobliżu”";
        else {
            String dev = ReaderService.activeDevice(this);
            if (dev == null) bt = "";
            else if (dev.isEmpty()) bt = "○ Wybrane słuchawki niepołączone – nie czytam";
            else bt = "● Połączono: " + dev + " – czytam";
        }
        btState.setText(bt);
        String bat = BatteryMonitor.summary;
        batteryState.setVisibility(bat.isEmpty() ? View.GONE : View.VISIBLE);
        batteryState.setText("🔋 " + bat);

        String mode = Prefs.str(this, "appMode");
        if ("white".equals(mode)) appsSummary.setText("Tylko zaznaczone: " + Prefs.set(this, "white").size() + " aplikacji");
        else if ("black".equals(mode)) appsSummary.setText("Wszystkie oprócz " + Prefs.set(this, "black").size() + " aplikacji");
        else appsSummary.setText("Wszystkie aplikacje");

        refreshHistory();
    }

    private void refreshHistory() {
        int v = History.version();
        if (v == shownHistory) return;
        shownHistory = v;
        history.removeAllViews();
        List<History.Entry> items = History.recent();
        if (items.isEmpty()) {
            TextView t = Ui.text(this, "Jeszcze nic. Tu zobaczysz, co zostało przeczytane, a co pominięte i dlaczego.", 13, Ui.SUB);
            t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            history.addView(t);
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.getDefault());
        for (History.Entry e : items) {
            LinearLayout item = Ui.vertical(this);
            item.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            item.addView(Ui.text(this, f.format(new Date(e.time)) + " · " + e.app
                    + (e.reason == null ? " · ✓ przeczytane" : " · pominięte: " + e.reason), 12, Ui.SUB));
            TextView body = Ui.text(this, e.text, 14, e.reason == null ? Ui.TEXT : 0xFF6A6A6A);
            body.setMaxLines(2);
            item.addView(body);
            history.addView(item);
        }
    }

    private void loadDevices() {
        devices.removeAllViews();
        if (!BtWatcher.hasPermission(this)) {
            addInfo("Brak uprawnienia Bluetooth („Urządzenia w pobliżu”).");
            return;
        }
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null) { addInfo("Brak Bluetooth."); return; }
        Set<String> selected = Prefs.set(this, "devices");
        Set<BluetoothDevice> bonded;
        try { bonded = ad.getBondedDevices(); } catch (SecurityException e) { bonded = null; }
        if (bonded == null || bonded.isEmpty()) {
            addInfo("Brak sparowanych urządzeń. Sparuj słuchawki w ustawieniach Bluetooth.");
            return;
        }
        for (BluetoothDevice d : bonded) {
            String name;
            try { name = d.getName(); } catch (SecurityException e) { name = null; }
            CheckBox cb = new CheckBox(this);
            cb.setText(name != null ? name : d.getAddress());
            cb.setTextColor(Ui.TEXT);
            cb.setTextSize(16);
            cb.setChecked(selected.contains(d.getAddress()));
            String addr = d.getAddress();
            cb.setOnCheckedChangeListener((b, on) -> Prefs.setMember(this, "devices", addr, on));
            devices.addView(cb);
        }
    }

    private void addInfo(String text) {
        TextView t = Ui.text(this, text, 14, Ui.SUB);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        devices.addView(t);
    }

    // ---------------------------------------------------------------- voice

    private void initUiTts() {
        if (uiTts != null) uiTts.shutdown();
        final TextToSpeech[] ref = new TextToSpeech[1];
        TextToSpeech.OnInitListener l = st -> { if (ref[0] == uiTts) onUiTtsReady(st); };
        String engine = Prefs.str(this, "engine");
        uiTts = engine.isEmpty() ? new TextToSpeech(this, l) : new TextToSpeech(this, l, engine);
        ref[0] = uiTts;
    }

    private void onUiTtsReady(int st) {
        if (isFinishing() || uiTts == null) return;
        List<String> el = new ArrayList<>(), ev = new ArrayList<>();
        el.add("Domyślny systemowy");
        ev.add("");
        for (TextToSpeech.EngineInfo e : uiTts.getEngines()) {
            el.add(e.label);
            ev.add(e.name);
        }
        Ui.bind(engineSpinner, el, ev, "engine", () -> {
            Prefs.put(this, "voice", "");
            initUiTts();
        });

        List<String> vl = new ArrayList<>(), vv = new ArrayList<>();
        vl.add(st == TextToSpeech.SUCCESS ? "Domyślny (polski)" : "Silnik niedostępny");
        vv.add("");
        if (st == TextToSpeech.SUCCESS) {
            for (Voice v : Speech.voices(uiTts)) {
                vl.add(Speech.label(v));
                vv.add(v.getName());
            }
        }
        Ui.bind(voiceSpinner, vl, vv, "voice", () -> handler.postDelayed(this::test, 400));
    }

    private void test() {
        ReaderService s = ReaderService.get();
        if (s != null && s.isReady()) {
            s.stopSpeaking();
            s.speak(SAMPLE);
        } else if (uiTts != null) {
            Speech.apply(this, uiTts);
            uiTts.speak(SAMPLE, TextToSpeech.QUEUE_FLUSH, Speech.params(this), "test");
        }
    }

    private void installVoices() {
        String engine = Prefs.str(this, "engine");
        if (engine.isEmpty() && uiTts != null) engine = uiTts.getDefaultEngine();
        try {
            Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
            if (engine != null && !engine.isEmpty()) i.setPackage(engine);
            startActivity(i);
        } catch (Exception e) {
            openTtsSettings();
        }
    }

    private void openTtsSettings() {
        try {
            startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ---------------------------------------------------------------- quiet hours

    private static String hm(int m) { return String.format(Locale.US, "%02d:%02d", m / 60, m % 60); }

    private void updateQuietButton() {
        quietButton.setText("Cisza od " + hm(Prefs.integer(this, "quietFrom"))
                + " do " + hm(Prefs.integer(this, "quietTo")) + " (zmień)");
    }

    private void pickQuietHours() {
        int from = Prefs.integer(this, "quietFrom");
        new TimePickerDialog(this, (v1, h1, m1) -> {
            Prefs.put(this, "quietFrom", h1 * 60 + m1);
            int to = Prefs.integer(this, "quietTo");
            new TimePickerDialog(this, (v2, h2, m2) -> {
                Prefs.put(this, "quietTo", h2 * 60 + m2);
                updateQuietButton();
            }, to / 60, to % 60, true).show();
            updateQuietButton();
        }, from / 60, from % 60, true).show();
    }

    // ---------------------------------------------------------------- auto-update

    private void check() {
        if (updating) return;
        io.execute(() -> {
            try {
                int latest = Updater.fetchLatestVersion();
                String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
                if (latest > currentVersion) runOnUiThread(() -> startUpdate(latest));
                else if (latest > 0) setStatus("Aktualna wersja · sprawdzono " + time);
                else setStatus("Brak informacji o wersji · " + time);
            } catch (Exception e) {
                setStatus("Brak połączenia · ponowię za 8 s");
            }
        });
    }

    private void startUpdate(int latest) {
        if (updating) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            setStatus("Dostępna wersja " + latest + ". Zezwól na instalowanie z tego źródła.");
            if (!askedForPermission) {
                askedForPermission = true;
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            }
            return;
        }
        updating = true;
        setStatus("Pobieranie wersji " + latest + "…");
        io.execute(() -> {
            try {
                File apk = Updater.download(this, latest);
                setStatus("Instalowanie wersji " + latest + "…");
                Updater.install(this, apk);
            } catch (Exception e) {
                updating = false;
                setStatus("Błąd aktualizacji: " + e.getMessage());
            }
        });
    }

    static void onInstallFailed(String message) {
        updating = false;
        MainActivity a = current;
        if (a != null) a.setStatus("Instalacja nieudana" + (message != null ? ": " + message : ""));
    }

    private void setStatus(String text) {
        runOnUiThread(() -> status.setText(text));
    }
}
