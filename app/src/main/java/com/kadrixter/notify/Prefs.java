package com.kadrixter.notify;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** All settings with their defaults in one place, shared by the UI and the reader service. */
final class Prefs {
    private Prefs() {}

    private static final Map<String, Object> D = new HashMap<>();
    static {
        D.put("enabled", true);
        D.put("requireDevice", true);
        D.put("appMode", "all");          // all | white | black
        D.put("engine", "");
        D.put("voice", "");
        D.put("rate", 100);
        D.put("pitch", 100);
        D.put("volume", 100);
        D.put("content", "full");         // full | sender | app
        D.put("readApp", false);
        D.put("maxLen", 250);
        D.put("stripLinks", true);
        D.put("stripEmoji", true);
        D.put("interrupt", false);
        D.put("skipCall", true);
        D.put("respectDnd", true);
        D.put("skipSilent", true);
        D.put("skipScreenOn", false);
        D.put("cooldown", 0);
        D.put("quiet", false);
        D.put("quietFrom", 23 * 60);
        D.put("quietTo", 7 * 60);
        D.put("focus", "duck");           // duck | pause | none
        D.put("batteryNotif", true);
        D.put("lowBatteryVoice", true);
        D.put("groupSame", true);
        D.put("groupGap", 5);             // minutes
        D.put("announceCalls", true);
        D.put("autoLang", true);
        D.put("piperPl", "");
        D.put("piperEn", "");
        D.put("car_content", "full");
        D.put("car_readApp", true);
        D.put("car_rate", 100);
        D.put("car_volume", 100);
        D.put("car_skipScreenOn", false);
    }

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("notify", Context.MODE_PRIVATE);
    }

    static boolean bool(Context c, String k) { return sp(c).getBoolean(k, (Boolean) D.get(k)); }

    static int integer(Context c, String k) { return sp(c).getInt(k, (Integer) D.get(k)); }

    static String str(Context c, String k) { return sp(c).getString(k, (String) D.get(k)); }

    static Set<String> set(Context c, String k) {
        return new HashSet<>(sp(c).getStringSet(k, new HashSet<>()));
    }

    static void put(Context c, String k, Object v) {
        SharedPreferences.Editor e = sp(c).edit();
        if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Set) {
            @SuppressWarnings("unchecked") Set<String> s = (Set<String>) v;
            e.putStringSet(k, new HashSet<>(s));
        } else e.putString(k, String.valueOf(v));
        e.apply();
    }

    static void setMember(Context c, String k, String value, boolean on) {
        Set<String> s = set(c, k);
        if (on) s.add(value); else s.remove(value);
        put(c, k, s);
    }
}
