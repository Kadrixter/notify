package com.kadrixter.notify;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Reopens the app after it has updated itself. */
public class UpdatedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(launch); } catch (Exception ignored) { }
        }
    }
}
