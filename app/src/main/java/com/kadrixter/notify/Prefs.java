package com.kadrixter.notify;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("notify", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return sp(c).getBoolean("enabled", true); }

    static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("enabled", v).apply(); }

    static Set<String> devices(Context c) {
        return new HashSet<>(sp(c).getStringSet("devices", new HashSet<>()));
    }

    static void setDevice(Context c, String address, boolean selected) {
        Set<String> s = devices(c);
        if (selected) s.add(address); else s.remove(address);
        sp(c).edit().putStringSet("devices", s).apply();
    }
}
