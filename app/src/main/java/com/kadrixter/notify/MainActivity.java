package com.kadrixter.notify;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final long INTERVAL_MS = 8000;

    private static volatile boolean updating = false;
    private static volatile MainActivity current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView status;
    private TextView btState;
    private Button access;
    private int currentVersion;
    private boolean askedForPermission = false;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            check();
            refreshState();
            handler.postDelayed(this, INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        currentVersion = BuildConfigCompat.versionCode(this);
        ((TextView) findViewById(R.id.version)).setText(
                "wersja " + BuildConfigCompat.versionName(this) + " (" + currentVersion + ")");
        setStatus("Sprawdzanie aktualizacji…");

        btState = findViewById(R.id.btState);
        access = findViewById(R.id.access);
        access.setOnClickListener(v -> startActivity(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        Switch enabled = findViewById(R.id.enabled);
        enabled.setChecked(Prefs.enabled(this));
        enabled.setOnCheckedChangeListener((b, on) -> Prefs.setEnabled(this, on));
        findViewById(R.id.test).setOnClickListener(v -> {
            ReaderService s = ReaderService.get();
            if (s != null) s.speak("Kuba: siema, to jest test powiadomienia");
            else btState.setText("Najpierw nadaj dostęp do powiadomień.");
        });

        if (!BtWatcher.hasPermission(this)) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        ReaderService s = ReaderService.get();
        if (s != null) s.refreshBluetooth();
        loadDevices();
    }

    private boolean hasNotificationAccess() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(this, ReaderService.class).flattenToString());
    }

    private void loadDevices() {
        LinearLayout list = findViewById(R.id.devices);
        list.removeAllViews();
        if (!BtWatcher.hasPermission(this)) {
            addInfo(list, "Brak uprawnienia Bluetooth (\"Urządzenia w pobliżu\").");
            return;
        }
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null) { addInfo(list, "Brak Bluetooth."); return; }
        Set<String> selected = Prefs.devices(this);
        Set<BluetoothDevice> bonded;
        try { bonded = ad.getBondedDevices(); } catch (SecurityException e) { bonded = null; }
        if (bonded == null || bonded.isEmpty()) {
            addInfo(list, "Brak sparowanych urządzeń. Sparuj słuchawki w ustawieniach Bluetooth.");
            return;
        }
        for (BluetoothDevice d : bonded) {
            String name;
            try { name = d.getName(); } catch (SecurityException e) { name = null; }
            CheckBox cb = new CheckBox(this);
            cb.setText(name != null ? name : d.getAddress());
            cb.setTextColor(0xFFD0D0D0);
            cb.setTextSize(16);
            cb.setChecked(selected.contains(d.getAddress()));
            String addr = d.getAddress();
            cb.setOnCheckedChangeListener((b, on) -> Prefs.setDevice(this, addr, on));
            list.addView(cb);
        }
    }

    private void addInfo(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF9A9A9A);
        list.addView(t);
    }

    private void refreshState() {
        boolean granted = hasNotificationAccess();
        access.setVisibility(granted ? View.GONE : View.VISIBLE);
        String dev = ReaderService.activeDevice(this);
        if (!granted) btState.setText("Notify nie ma dostępu do powiadomień.");
        else if (dev == null) btState.setText("Usługa czytania uruchamia się…");
        else if (dev.isEmpty()) btState.setText("● Żadne wybrane urządzenie nie jest połączone — nie czytam.");
        else btState.setText("● Połączono: " + dev + " — czytam powiadomienia.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = this;
        loadDevices();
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
    }

    private void check() {
        if (updating) return;
        io.execute(() -> {
            try {
                int latest = Updater.fetchLatestVersion();
                String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
                if (latest > currentVersion) {
                    runOnUiThread(() -> startUpdate(latest));
                } else if (latest > 0) {
                    setStatus("Aktualna wersja · sprawdzono " + time);
                } else {
                    setStatus("Brak informacji o wersji · " + time);
                }
            } catch (Exception e) {
                setStatus("Brak połączenia · ponowię za 8 s");
            }
        });
    }

    private void startUpdate(int latest) {
        if (updating) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            setStatus("Dostępna wersja " + latest + ".\nZezwól na instalowanie aplikacji z tego źródła.");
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
