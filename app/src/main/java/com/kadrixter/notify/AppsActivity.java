package com.kadrixter.notify;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** White/black list of apps whose notifications are read. */
public class AppsActivity extends Activity {
    static final String[] MESSENGERS = {
            "com.discord", "com.facebook.orca", "com.facebook.mlite", "com.whatsapp", "com.whatsapp.w4b",
            "org.telegram.messenger", "org.thoughtcrime.securesms", "com.google.android.apps.messaging",
            "com.android.mms", "com.motorola.messaging", "com.instagram.android", "com.snapchat.android",
            "com.Slack", "com.microsoft.teams", "com.viber.voip", "com.google.android.gm"
    };

    private static final class App {
        String pkg, label;
        Drawable icon;
    }

    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private Set<String> selected = new HashSet<>();
    private String mode;
    private final Adapter adapter = new Adapter();
    private ListView list;
    private TextView hint;
    private EditText search;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, 0);

        root.addView(Ui.text(this, "Aplikacje", 26, Ui.TEXT));

        RadioGroup rg = new RadioGroup(this);
        String[] labels = {"Wszystkie aplikacje", "Tylko zaznaczone (biała lista)", "Wszystkie oprócz zaznaczonych (czarna lista)"};
        String[] values = {"all", "white", "black"};
        mode = Prefs.str(this, "appMode");
        for (int i = 0; i < values.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setText(labels[i]);
            r.setTextColor(Ui.TEXT);
            r.setTextSize(15);
            r.setId(View.generateViewId());
            final String v = values[i];
            rg.addView(r);
            if (v.equals(mode)) r.setChecked(true);
            r.setOnCheckedChangeListener((btn, on) -> { if (on) setMode(v); });
        }
        root.addView(rg);

        hint = Ui.text(this, "", 13, Ui.SUB);
        hint.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        root.addView(hint);

        LinearLayout buttons = Ui.row(this, root);
        Ui.button(this, buttons, "Zaznacz komunikatory", v -> {
            if ("all".equals(mode)) return;
            for (App a : all) for (String m : MESSENGERS) if (a.pkg.equals(m)) selected.add(a.pkg);
            save();
            sortAndFilter();
        });
        Ui.button(this, buttons, "Odznacz wszystko", v -> {
            if ("all".equals(mode)) return;
            selected.clear();
            save();
            sortAndFilter();
        });

        search = new EditText(this);
        search.setHint("Szukaj aplikacji…");
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.SUB);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        root.addView(search, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setOnItemClickListener((parent, view, pos, id) -> toggle(shown.get(pos)));
        root.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        setContentView(root);

        setMode(mode);
        new Thread(this::loadApps).start();
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        List<App> out = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            App a = new App();
            a.pkg = pkg;
            a.label = ri.loadLabel(pm).toString();
            out.add(a);
        }
        runOnUiThread(() -> {
            all.clear();
            all.addAll(out);
            sortAndFilter();
        });
    }

    private void setMode(String m) {
        mode = m;
        Prefs.put(this, "appMode", m);
        selected = "black".equals(m) ? Prefs.set(this, "black") : Prefs.set(this, "white");
        switch (m) {
            case "white": hint.setText("Czytam TYLKO zaznaczone aplikacje."); break;
            case "black": hint.setText("Czytam wszystko OPRÓCZ zaznaczonych aplikacji."); break;
            default: hint.setText("Czytam wszystkie aplikacje. Wybierz białą lub czarną listę, żeby zaznaczać.");
        }
        list.setAlpha("all".equals(m) ? 0.4f : 1f);
        sortAndFilter();
    }

    private void toggle(App a) {
        if ("all".equals(mode)) return;
        if (!selected.remove(a.pkg)) selected.add(a.pkg);
        save();
        adapter.notifyDataSetChanged();
    }

    private void save() {
        Prefs.put(this, "black".equals(mode) ? "black" : "white", selected);
    }

    private void sortAndFilter() {
        Collator col = Collator.getInstance(new Locale("pl", "PL"));
        all.sort((x, y) -> {
            boolean sx = selected.contains(x.pkg), sy = selected.contains(y.pkg);
            if (sx != sy) return sx ? -1 : 1;
            return col.compare(x.label, y.label);
        });
        filter();
    }

    private void filter() {
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (App a : all) if (q.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convert;
            if (row == null) {
                row = new LinearLayout(AppsActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int p = Ui.dp(AppsActivity.this, 8);
                row.setPadding(0, p, 0, p);
                ImageView icon = new ImageView(AppsActivity.this);
                int s = Ui.dp(AppsActivity.this, 36);
                row.addView(icon, new LinearLayout.LayoutParams(s, s));
                TextView name = Ui.text(AppsActivity.this, "", 16, Ui.TEXT);
                name.setPadding(Ui.dp(AppsActivity.this, 14), 0, 0, 0);
                row.addView(name, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
                CheckBox cb = new CheckBox(AppsActivity.this);
                cb.setClickable(false);
                cb.setFocusable(false);
                row.addView(cb);
            }
            App a = shown.get(pos);
            if (a.icon == null) {
                try { a.icon = getPackageManager().getApplicationIcon(a.pkg); } catch (Exception ignored) { }
            }
            ((ImageView) row.getChildAt(0)).setImageDrawable(a.icon);
            ((TextView) row.getChildAt(1)).setText(a.label);
            ((CheckBox) row.getChildAt(2)).setChecked(selected.contains(a.pkg));
            return row;
        }
    }
}
