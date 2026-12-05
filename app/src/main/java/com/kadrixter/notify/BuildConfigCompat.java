package com.kadrixter.notify;

import android.content.Context;
import android.content.pm.PackageInfo;

final class BuildConfigCompat {
    private BuildConfigCompat() {}

    private static PackageInfo info(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (Exception e) {
            return null;
        }
    }

    static int versionCode(Context c) {
        PackageInfo p = info(c);
        return p == null ? 0 : (int) p.getLongVersionCode();
    }

    static String versionName(Context c) {
        PackageInfo p = info(c);
        return p == null ? "?" : p.versionName;
    }
}
