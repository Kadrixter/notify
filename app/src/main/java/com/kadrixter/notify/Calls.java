package com.kadrixter.notify;

import android.app.Notification;
import android.app.Person;
import android.content.Context;
import android.os.Bundle;
import android.os.Parcelable;
import android.telecom.TelecomManager;

import java.util.HashSet;
import java.util.Set;

/** Detects incoming-call notifications (phone, Discord, WhatsApp…) and builds "Dzwoni Kuba". */
final class Calls {
    private static final int CALL_TYPE_INCOMING = 1;
    private final Set<String> announced = new HashSet<>();

    static boolean isIncoming(Notification n) {
        int type = n.extras.getInt("android.callType", 0);
        return type == CALL_TYPE_INCOMING || (type == 0 && n.fullScreenIntent != null);
    }

    /** First time this call notification is seen; later updates of the same ringing call are ignored. */
    synchronized boolean firstTime(String key) {
        if (announced.size() > 50) announced.clear();
        return announced.add(key);
    }

    synchronized void removed(String key) { announced.remove(key); }

    static String caller(Notification n) {
        Bundle ex = n.extras;
        Parcelable p = ex.getParcelable("android.callPerson");
        if (p instanceof Person && ((Person) p).getName() != null) return ((Person) p).getName().toString();
        CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE);
        return t != null ? t.toString() : null;
    }

    static String text(Context c, String pkg, String label, String caller) {
        String who = caller == null || caller.trim().isEmpty() ? "Połączenie przychodzące" : "Dzwoni " + caller;
        String dialer = null;
        try {
            TelecomManager tm = c.getSystemService(TelecomManager.class);
            if (tm != null) dialer = tm.getDefaultDialerPackage();
        } catch (Exception ignored) { }
        return pkg.equals(dialer) ? who : label + ". " + who;
    }
}
