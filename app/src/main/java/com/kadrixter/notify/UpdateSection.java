package com.kadrixter.notify;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** "Aktualizacje" section: checks GitHub Releases and installs on button press. */
final class UpdateSection {
    private static volatile boolean updating = false;
    private static volatile UpdateSection current;

    private final Activity a;
    private final ExecutorService io;
    private final int currentVersion;
    private TextView status;
    private Button button;
    private int latest = -1;

    UpdateSection(Activity a, ExecutorService io) {
        this.a = a;
        this.io = io;
        this.currentVersion = BuildConfigCompat.versionCode(a);
    }

    void build(LinearLayout root) {
        LinearLayout c = Ui.section(a, root, "Aktualizacje");
        status = Ui.text(a, "Wersja " + BuildConfigCompat.versionName(a) + " (" + currentVersion + ")", 14, Ui.SUB);
        status.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 4));
        c.addView(status);
        button = Ui.button(a, c, "Sprawdź aktualizacje", v -> onButton());
    }

    void onResume() {
        current = this;
        if (!updating) check();
    }

    void onPause() {
        if (current == this) current = null;
    }

    private void onButton() {
        if (updating) return;
        if (latest > currentVersion) install();
        else check();
    }

    private void check() {
        setStatus("Sprawdzanie aktualizacji…", null);
        io.execute(() -> {
            try {
                int v = Updater.fetchLatestVersion();
                String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
                latest = v;
                if (v > currentVersion) setStatus("Dostępna nowa wersja (" + v + ")", "Zaktualizuj");
                else if (v > 0) setStatus("Masz najnowszą wersję · sprawdzono " + time, "Sprawdź aktualizacje");
                else setStatus("Brak wydań na GitHubie · " + time, "Sprawdź aktualizacje");
            } catch (Exception e) {
                setStatus("Brak połączenia z GitHubem", "Spróbuj ponownie");
            }
        });
    }

    private void install() {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            setStatus("Zezwól na instalowanie z tego źródła i kliknij ponownie.", "Zaktualizuj");
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName())));
            return;
        }
        updating = true;
        int v = latest;
        setStatus("Pobieranie wersji " + v + "…", null);
        io.execute(() -> {
            try {
                File apk = Updater.download(a, v);
                setStatus("Instalowanie wersji " + v + "…", null);
                Updater.install(a, apk);
            } catch (Exception e) {
                updating = false;
                setStatus("Błąd aktualizacji: " + e.getMessage(), "Zaktualizuj");
            }
        });
    }

    static void onInstallFailed(String message) {
        updating = false;
        UpdateSection s = current;
        if (s != null) s.setStatus("Instalacja nieudana" + (message != null ? ": " + message : ""), "Zaktualizuj");
    }

    /** label == null disables the button while work is in progress. */
    private void setStatus(String text, String label) {
        a.runOnUiThread(() -> {
            status.setText(text);
            button.setEnabled(label != null);
            if (label != null) button.setText(label);
        });
    }
}
