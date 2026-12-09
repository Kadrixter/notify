package com.kadrixter.notify;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Arrays;
import java.util.Locale;

/** "Samochód" section: settings used while a Bluetooth device marked as car is connected. */
final class CarSection {
    private CarSection() {}

    static void build(Context c, LinearLayout root) {
        LinearLayout s = Ui.section(c, root, "Samochód");
        TextView t = Ui.text(c, "Działa, gdy połączone jest urządzenie oznaczone jako „Auto” na liście wyżej.", 13, Ui.SUB);
        t.setPadding(0, Ui.dp(c, 6), 0, 0);
        s.addView(t);
        Spinner content = Ui.spinner(c, s, "Treść w aucie");
        Ui.bind(content, Arrays.asList("Kto pisze + wiadomość", "Tylko kto pisze", "Tylko nazwa aplikacji"),
                Arrays.asList("full", "sender", "app"), "car_content", null);
        Ui.toggle(c, s, "Mów nazwę aplikacji", null, "car_readApp", null);
        Ui.seek(c, s, "Szybkość w aucie", "car_rate", 50, 250, 1, v -> String.format(Locale.US, "%.2f×", v / 100f));
        Ui.seek(c, s, "Głośność w aucie", "car_volume", 10, 100, 1, v -> v + "%");
        Ui.toggle(c, s, "Nie czytaj przy włączonym ekranie", "w aucie ekran często świeci przez nawigację",
                "car_skipScreenOn", null);
    }
}
