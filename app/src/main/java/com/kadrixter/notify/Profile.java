package com.kadrixter.notify;

import android.content.Context;

/** Settings that differ in the car: "car_" + key is used while a device marked as car is connected. */
final class Profile {
    private Profile() {}

    static String str(Context c, boolean car, String k) { return Prefs.str(c, car ? "car_" + k : k); }

    static int integer(Context c, boolean car, String k) { return Prefs.integer(c, car ? "car_" + k : k); }

    static boolean bool(Context c, boolean car, String k) { return Prefs.bool(c, car ? "car_" + k : k); }
}
