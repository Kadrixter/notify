package com.kadrixter.notify;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntFunction;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Small helpers to build the dark settings screens in code. */
final class Ui {
    private Ui() {}

    static final int BG = 0xFF000000, CARD = 0xFF0E0E0E, TEXT = 0xFFE6E6E6, SUB = 0xFF8C8C8C;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout section(Context c, LinearLayout root, String title) {
        TextView h = text(c, title.toUpperCase(), 12, SUB);
        h.setLetterSpacing(0.12f);
        h.setPadding(dp(c, 6), dp(c, 22), 0, dp(c, 8));
        root.addView(h);
        LinearLayout card = vertical(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(c, 18));
        bg.setStroke(dp(c, 1), 0xFF1C1C1C);
        card.setBackground(bg);
        int p = dp(c, 16);
        card.setPadding(p, dp(c, 8), p, dp(c, 10));
        root.addView(card, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return card;
    }

    static Switch toggle(Context c, LinearLayout parent, String title, String desc, String key, Runnable after) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(c, 10), 0, dp(c, 10));
        LinearLayout texts = vertical(c);
        texts.addView(text(c, title, 16, TEXT));
        if (desc != null) texts.addView(text(c, desc, 13, SUB));
        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        Switch sw = new Switch(c);
        sw.setChecked(Prefs.bool(c, key));
        sw.setOnCheckedChangeListener((b, on) -> {
            Prefs.put(c, key, on);
            if (after != null) after.run();
        });
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
        return sw;
    }

    static void seek(Context c, LinearLayout parent, String title, String key, int min, int max, int mult,
                     IntFunction<String> fmt) {
        TextView label = text(c, "", 15, TEXT);
        label.setPadding(0, dp(c, 12), 0, dp(c, 2));
        SeekBar sb = new SeekBar(c);
        sb.setMin(min);
        sb.setMax(max);
        int val = Prefs.integer(c, key) / mult;
        sb.setProgress(val);
        label.setText(title + ": " + fmt.apply(val * mult));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                label.setText(title + ": " + fmt.apply(p * mult));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { Prefs.put(c, key, s.getProgress() * mult); }
        });
        parent.addView(label);
        parent.addView(sb);
    }

    static Spinner spinner(Context c, LinearLayout parent, String title) {
        TextView l = text(c, title, 13, SUB);
        l.setPadding(0, dp(c, 12), 0, 0);
        parent.addView(l);
        Spinner s = new Spinner(c);
        parent.addView(s, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return s;
    }

    /** Fills a spinner and stores the chosen value under key; after runs only on a real change. */
    static void bind(Spinner s, List<String> labels, List<String> values, String key, Runnable after) {
        Context c = s.getContext();
        ArrayAdapter<String> a = new ArrayAdapter<>(c, android.R.layout.simple_spinner_item, labels);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(Math.max(0, values.indexOf(Prefs.str(c, key))));
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos < values.size() && !values.get(pos).equals(Prefs.str(c, key))) {
                    Prefs.put(c, key, values.get(pos));
                    if (after != null) after.run();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
    }

    static Button button(Context c, LinearLayout parent, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = parent.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1)
                : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        parent.addView(b, lp);
        return b;
    }

    static LinearLayout row(Context c, LinearLayout parent) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(r, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return r;
    }
}
