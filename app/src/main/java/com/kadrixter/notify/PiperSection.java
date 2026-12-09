package com.kadrixter.notify;

import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** "Lepsze głosy" section: pick a Piper voice for Polish and English; it downloads on first pick. */
final class PiperSection {
    private final Activity a;
    private final ExecutorService io;
    private final Runnable test;
    private Spinner pl, en;
    private TextView status;
    private volatile boolean busy;

    PiperSection(Activity a, ExecutorService io, Runnable test) {
        this.a = a;
        this.io = io;
        this.test = test;
    }

    void build(LinearLayout root) {
        LinearLayout c = Ui.section(a, root, "Lepsze głosy (Piper)");
        TextView t = Ui.text(a, "Neuronowe głosy offline, brzmią dużo naturalniej niż systemowe. "
                + "Głos pobiera się raz (12–26 MB + 8 MB danych wymowy). Wysokość głosu działa tylko w systemowych.", 13, Ui.SUB);
        t.setPadding(0, Ui.dp(a, 6), 0, 0);
        c.addView(t);
        pl = Ui.spinner(a, c, "Głos polski");
        en = Ui.spinner(a, c, "Głos angielski (przy automatycznym języku)");
        status = Ui.text(a, "", 13, Ui.SUB);
        status.setPadding(0, Ui.dp(a, 6), 0, 0);
        c.addView(status);
        Ui.button(a, c, "Usuń pobrane głosy", v -> {
            if (busy) return;
            Piper.deleteAll(a);
            Prefs.put(a, "piperPl", "");
            Prefs.put(a, "piperEn", "");
            refresh();
            status.setText("Usunięto. Używane są głosy systemowe.");
        });
        refresh();
    }

    private void refresh() {
        bind(pl, "pl", "piperPl");
        bind(en, "en", "piperEn");
    }

    private void bind(Spinner s, String lang, String key) {
        List<String> labels = new ArrayList<>(), values = new ArrayList<>();
        labels.add("Systemowy (z sekcji Głos)");
        values.add("");
        for (Piper.V v : Piper.VOICES) {
            if (!v.lang.equals(lang)) continue;
            labels.add(v.label + (Piper.installed(a, v.id) ? " · pobrany" : " · pobierz " + v.mb + " MB"));
            values.add(v.id);
        }
        Ui.bind(s, labels, values, key, () -> chosen(key));
    }

    private void chosen(String key) {
        String id = Prefs.str(a, key);
        if (id.isEmpty() || Piper.installed(a, id)) {
            status.setText("");
            test.run();
            return;
        }
        if (busy) {
            Prefs.put(a, key, "");
            refresh();
            status.setText("Poczekaj, aż skończy się poprzednie pobieranie.");
            return;
        }
        busy = true;
        io.execute(() -> {
            String err = null;
            try {
                Piper.download(a, id, text -> a.runOnUiThread(() -> status.setText(text)));
            } catch (Exception e) {
                err = e.getMessage();
                Prefs.put(a, key, "");
            }
            busy = false;
            String msg = err == null ? "Gotowe. Głos pobrany." : "Nie udało się pobrać: " + err;
            boolean ok = err == null;
            a.runOnUiThread(() -> {
                refresh();
                status.setText(msg);
                if (ok) test.run();
            });
        });
    }
}
