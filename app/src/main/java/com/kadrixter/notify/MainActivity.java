package com.kadrixter.notify;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final long INTERVAL_MS = 8000;

    private static volatile boolean updating = false;
    private static volatile MainActivity current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView status;
    private int currentVersion;
    private boolean askedForPermission = false;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            check();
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = this;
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
