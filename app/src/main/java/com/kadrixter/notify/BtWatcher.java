package com.kadrixter.notify;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.SparseArray;

import java.util.HashSet;
import java.util.Set;

/** Keeps Bluetooth audio profile proxies open and reports which devices are connected. */
final class BtWatcher {
    private final SparseArray<BluetoothProfile> proxies = new SparseArray<>();
    private final BluetoothAdapter adapter;

    BtWatcher(Context ctx) {
        BluetoothManager bm = ctx.getSystemService(BluetoothManager.class);
        adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !hasPermission(ctx)) return;
        int[] profiles = Build.VERSION.SDK_INT >= 33
                ? new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.LE_AUDIO}
                : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET};
        for (int p : profiles) {
            try {
                adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        proxies.put(profile, proxy);
                    }
                    @Override public void onServiceDisconnected(int profile) {
                        proxies.remove(profile);
                    }
                }, p);
            } catch (SecurityException ignored) { }
        }
    }

    static boolean hasPermission(Context ctx) {
        return Build.VERSION.SDK_INT < 31
                || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Addresses of currently connected audio devices. */
    Set<String> connected() {
        Set<String> out = new HashSet<>();
        for (int i = 0; i < proxies.size(); i++) {
            try {
                for (BluetoothDevice d : proxies.valueAt(i).getConnectedDevices()) out.add(d.getAddress());
            } catch (SecurityException ignored) { }
        }
        return out;
    }

    /** Connected audio devices, without duplicates across profiles. */
    java.util.List<BluetoothDevice> connectedDevices() {
        java.util.List<BluetoothDevice> out = new java.util.ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < proxies.size(); i++) {
            try {
                for (BluetoothDevice d : proxies.valueAt(i).getConnectedDevices()) {
                    if (seen.add(d.getAddress())) out.add(d);
                }
            } catch (SecurityException ignored) { }
        }
        return out;
    }

    /** Device whose battery to show: a selected one if connected, else any connected headset. */
    BluetoothDevice batteryTarget(Context ctx) {
        Set<String> sel = Prefs.set(ctx, "devices");
        java.util.List<BluetoothDevice> con = connectedDevices();
        for (BluetoothDevice d : con) if (sel.contains(d.getAddress())) return d;
        return con.isEmpty() ? null : con.get(0);
    }

    /** Names of connected devices that the user selected, empty if none. */
    String selectedConnected(Context ctx) {
        Set<String> sel = Prefs.set(ctx, "devices");
        sel.addAll(Prefs.set(ctx, "cars"));
        for (String a : connected()) {
            if (sel.contains(a)) {
                try {
                    String n = adapter.getRemoteDevice(a).getName();
                    return n != null ? n : a;
                } catch (SecurityException e) {
                    return a;
                }
            }
        }
        return "";
    }

    /** True if a device marked as car is connected. */
    boolean carConnected(Context ctx) {
        Set<String> cars = Prefs.set(ctx, "cars");
        if (cars.isEmpty()) return false;
        for (String a : connected()) if (cars.contains(a)) return true;
        return false;
    }

    void close() {
        if (adapter == null) return;
        for (int i = 0; i < proxies.size(); i++) {
            adapter.closeProfileProxy(proxies.keyAt(i), proxies.valueAt(i));
        }
        proxies.clear();
    }
}
