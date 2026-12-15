package com.kadrixter.notify;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shows the battery of the connected headphones in a notification.
 * Left / right / case come from BLE advertisements (Apple AirPods/Beats, Google Fast Pair);
 * other headphones give one overall level through the Bluetooth stack.
 */
final class BatteryMonitor {
    static final String CHANNEL = "battery";
    static final int NOTIF_ID = 4201;
    private static final String ACTION_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL";
    private static final ParcelUuid FAST_PAIR = ParcelUuid.fromString("0000FE2C-0000-1000-8000-00805F9B34FB");
    private static final int APPLE = 0x004C;
    private static final long BLE_FRESH_MS = 10 * 60_000L;
    private static final int MIN_RSSI = -80;

    /** One line for the app screen, "" when nothing is connected. */
    static volatile String summary = "";

    private final ReaderService svc;
    private final NotificationManager nm;
    private final Handler main = new Handler(Looper.getMainLooper());

    private BluetoothDevice target;
    private String targetName = "";
    private boolean car;
    private int generic = -1;

    private int left = -1, right = -1, kase = -1, single = -1;
    private boolean chL, chR, chC, chS;
    private long bleTime;
    private int bleRssi;
    private String bleAddr, bleSource;

    private BluetoothLeScanner scanner;
    private boolean scanning;
    private boolean warned;
    private String lastKey;
    private boolean receiverOn;

    private final Runnable periodic = new Runnable() {
        @Override public void run() {
            refresh();
            main.postDelayed(this, 60_000);
        }
    };
    private final Runnable postNow = this::post;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTION_BATTERY.equals(i.getAction())) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d != null && target != null && d.getAddress().equals(target.getAddress())) {
                    generic = valid(i.getIntExtra(EXTRA_BATTERY, -1));
                    post();
                    return;
                }
            }
            main.postDelayed(BatteryMonitor.this::refresh, 1500);
            main.postDelayed(BatteryMonitor.this::refresh, 5000);
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { main.post(() -> onAdvert(r)); }
        @Override public void onBatchScanResults(List<ScanResult> rs) { for (ScanResult r : rs) main.post(() -> onAdvert(r)); }
        @Override public void onScanFailed(int code) { scanning = false; }
    };

    BatteryMonitor(ReaderService svc) {
        this.svc = svc;
        nm = svc.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Bateria słuchawek", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setDescription("Poziom baterii słuchawek i etui");
        nm.createNotificationChannel(ch);
    }

    void start() {
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(ACTION_BATTERY);
        try {
            if (Build.VERSION.SDK_INT >= 33) svc.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
            else svc.registerReceiver(receiver, f);
            receiverOn = true;
        } catch (Exception ignored) { }
        main.removeCallbacks(periodic);
        main.postDelayed(periodic, 1500);
    }

    void stop() {
        main.removeCallbacksAndMessages(null);
        if (receiverOn) {
            try { svc.unregisterReceiver(receiver); } catch (Exception ignored) { }
            receiverOn = false;
        }
        stopScan();
        cancel();
    }

    static boolean canScan(Context c) {
        String p = Build.VERSION.SDK_INT >= 31 ? Manifest.permission.BLUETOOTH_SCAN
                : Manifest.permission.ACCESS_FINE_LOCATION;
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------------------------------------------------------- state

    void refresh() {
        BtWatcher bt = svc.bt();
        BluetoothDevice t = (!Prefs.bool(svc, "batteryNotif") || bt == null) ? null : bt.batteryTarget(svc);
        if (t == null) {
            target = null;
            resetBle();
            stopScan();
            cancel();
            return;
        }
        if (target == null || !t.getAddress().equals(target.getAddress())) {
            target = t;
            resetBle();
            warned = false;
            lastKey = null;
        }
        try {
            String n = t.getName();
            targetName = n != null ? n : t.getAddress();
        } catch (SecurityException e) {
            targetName = t.getAddress();
        }
        car = Prefs.set(svc, "cars").contains(t.getAddress());
        generic = readGeneric(t);
        startScan();
        post();
    }

    private void resetBle() {
        left = right = kase = single = -1;
        chL = chR = chC = chS = false;
        bleTime = 0;
        bleAddr = null;
        bleSource = null;
    }

    private static int valid(int v) { return v >= 0 && v <= 100 ? v : -1; }

    /** Hidden but app-callable BluetoothDevice#getBatteryLevel (the level shown in Bluetooth settings). */
    private static int readGeneric(BluetoothDevice d) {
        try {
            Object o = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
            return o instanceof Integer ? valid((Integer) o) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private boolean isApple() {
        String n = targetName.toLowerCase(Locale.ROOT);
        return n.contains("airpods") || n.contains("beats");
    }

    // ---------------------------------------------------------------- BLE

    private void startScan() {
        if (scanning || !canScan(svc)) return;
        BluetoothManager bm = svc.getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null || !ad.isEnabled()) return;
        scanner = ad.getBluetoothLeScanner();
        if (scanner == null) return;
        List<ScanFilter> filters = new ArrayList<>();
        filters.add(new ScanFilter.Builder()
                .setManufacturerData(APPLE, new byte[]{0x07}, new byte[]{(byte) 0xFF}).build());
        filters.add(new ScanFilter.Builder().setServiceData(FAST_PAIR, new byte[0]).build());
        ScanSettings s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build();
        try {
            scanner.startScan(filters, s, scanCallback);
            scanning = true;
        } catch (Exception ignored) { }
    }

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        try { if (scanner != null) scanner.stopScan(scanCallback); } catch (Exception ignored) { }
    }

    private void onAdvert(ScanResult r) {
        if (target == null) return;
        ScanRecord rec = r.getScanRecord();
        if (rec == null || r.getRssi() < MIN_RSSI) return;
        long now = SystemClock.elapsedRealtime();
        String addr = r.getDevice().getAddress();
        // Rotating addresses: keep the strongest nearby source, switch only if it goes quiet.
        boolean same = addr.equals(bleAddr);
        if (!same && bleTime != 0 && now - bleTime < 20_000 && r.getRssi() < bleRssi + 3) return;

        boolean ok;
        if (isApple()) {
            byte[] d = rec.getManufacturerSpecificData(APPLE);
            ok = d != null && parseApple(d);
            if (ok) bleSource = "AirPods (BLE)";
        } else {
            byte[] d = rec.getServiceData(FAST_PAIR);
            ok = d != null && parseFastPair(d);
            if (ok) bleSource = "Fast Pair (BLE)";
        }
        if (!ok) return;
        bleTime = now;
        bleRssi = r.getRssi();
        bleAddr = addr;
        main.removeCallbacks(postNow);
        main.postDelayed(postNow, 400);
    }

    private static int apple(int v) { return v == 10 ? 100 : (v < 10 ? v * 10 : -1); }

    private boolean parseApple(byte[] d) {
        if (d.length < 8 || d[0] != 0x07) return false;
        boolean flip = (d[5] & 0x20) == 0;
        int hi = (d[6] >> 4) & 0xF, lo = d[6] & 0xF;
        int c = d[7] & 0xF, ch = (d[7] >> 4) & 0xF;
        left = apple(flip ? hi : lo);
        right = apple(flip ? lo : hi);
        int cs = apple(c);
        if (cs >= 0) kase = cs;
        chL = (ch & (flip ? 2 : 1)) != 0;
        chR = (ch & (flip ? 1 : 2)) != 0;
        chC = (ch & 4) != 0;
        single = -1;
        return left >= 0 || right >= 0 || kase >= 0;
    }

    /** Fast Pair "account key data" advertisement with the battery notification field. */
    private boolean parseFastPair(byte[] d) {
        if (d.length <= 3) return false; // discoverable mode: model id only
        int i = 1;
        while (i < d.length) {
            int h = d[i] & 0xFF, len = (h >> 4) & 0xF, type = h & 0xF;
            if (i + 1 + len > d.length) return false;
            if ((type == 0b0011 || type == 0b0100) && len >= 1 && len <= 3) {
                int[] v = new int[3];
                boolean[] c = new boolean[3];
                for (int k = 0; k < 3; k++) v[k] = -1;
                for (int k = 0; k < len; k++) {
                    int b = d[i + 1 + k] & 0xFF;
                    v[k] = (b & 0x7F) == 0x7F ? -1 : valid(b & 0x7F);
                    c[k] = (b & 0x80) != 0;
                }
                if (len == 1) {
                    single = v[0]; chS = c[0];
                    left = right = -1;
                } else {
                    left = v[0]; chL = c[0];
                    right = v[1]; chR = c[1];
                    if (len == 3 && v[2] >= 0) { kase = v[2]; chC = c[2]; }
                    single = -1;
                }
                return true;
            }
            i += 1 + len;
        }
        return false;
    }

    // ---------------------------------------------------------------- notification

    private void cancel() {
        nm.cancel(NOTIF_ID);
        summary = "";
        lastKey = null;
    }

    private static String pct(int v, boolean charging) {
        return v < 0 ? "–" : v + "%" + (charging ? " ⚡" : "");
    }

    private void post() {
        if (target == null) return;
        boolean ble = bleTime != 0 && SystemClock.elapsedRealtime() - bleTime < BLE_FRESH_MS
                && (left >= 0 || right >= 0 || kase >= 0);
        boolean split = ble && (left >= 0 || right >= 0);
        int one = ble && single >= 0 ? single : generic;
        boolean oneCh = ble && single >= 0 && chS;

        if (car && !split && one < 0) {
            postCar();
            return;
        }

        String text;
        if (split) {
            text = "L " + pct(left, chL) + " · P " + pct(right, chR) + (kase >= 0 ? " · Etui " + pct(kase, chC) : "");
        } else if (one >= 0) {
            text = "Bateria " + pct(one, oneCh) + (ble && kase >= 0 ? " · Etui " + pct(kase, chC) : "");
        } else {
            text = "Słuchawki nie podają baterii";
        }
        summary = "🔋 " + targetName + ": " + text;

        if (!car) lowBatteryWarning(split, one);

        String key = car + "|" + targetName + "|" + text;
        if (key.equals(lastKey)) return;
        lastKey = key;

        RemoteViews small = new RemoteViews(svc.getPackageName(), R.layout.notif_battery);
        RemoteViews big = new RemoteViews(svc.getPackageName(), R.layout.notif_battery_big);
        for (RemoteViews rv : new RemoteViews[]{small, big}) {
            boolean isBig = rv == big;
            boolean showCase = ble && kase >= 0;
            cell(rv, R.id.cell_l, R.id.val_l, R.id.bar_l, isBig ? "" : "L ", left, chL, split);
            cell(rv, R.id.cell_r, R.id.val_r, R.id.bar_r, isBig ? "" : "P ", right, chR, split);
            cell(rv, R.id.cell_s, R.id.val_s, R.id.bar_s, isBig || car ? "" : "🎧 ", one, oneCh, !split);
            cell(rv, R.id.cell_c, R.id.val_c, R.id.bar_c, isBig ? "" : "Etui ", kase, chC, showCase);
        }
        big.setTextViewText(R.id.label_s, car ? "Bateria" : "Słuchawki");
        big.setTextViewText(R.id.title, targetName);
        String src = ble ? bleSource : (generic >= 0 ? "Bluetooth" : "brak danych o baterii");
        big.setTextViewText(R.id.footer, "Źródło: " + src + " · "
                + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));

        PendingIntent open = PendingIntent.getActivity(svc, 0, new Intent(svc, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(svc, CHANNEL)
                .setSmallIcon(car ? R.drawable.ic_car : R.drawable.ic_headphones)
                .setContentTitle(targetName)
                .setContentText(text)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColor(0xFF2A2A2A)
                .build();
        try { nm.notify(NOTIF_ID, n); } catch (Exception ignored) { }
    }

    /** A device marked as car (radio, hands-free kit) reports no battery: show the car profile instead. */
    private void postCar() {
        boolean reading = Prefs.bool(svc, "enabled");
        String text = reading ? "Tryb auto · czytam powiadomienia" : "Tryb auto · czytanie wyłączone";
        String detail = carDetail(svc);
        summary = "Tryb auto: " + detail;

        String key = "car|" + targetName + "|" + text + "|" + detail;
        if (key.equals(lastKey)) return;
        lastKey = key;

        PendingIntent open = PendingIntent.getActivity(svc, 0, new Intent(svc, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(svc, CHANNEL)
                .setSmallIcon(R.drawable.ic_car)
                .setContentTitle(targetName)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text + "\n" + detail))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColor(0xFF2A2A2A)
                .build();
        try { nm.notify(NOTIF_ID, n); } catch (Exception ignored) { }
    }

    /** Car profile in one line, e.g. "tylko kto pisze · szybkość 1,00× · głośność 100%". */
    static String carDetail(Context c) {
        String content;
        switch (Prefs.str(c, "car_content")) {
            case "sender": content = "tylko kto pisze"; break;
            case "app": content = "tylko nazwa aplikacji"; break;
            default: content = "kto pisze + wiadomość";
        }
        return content + " · szybkość " + String.format(Locale.getDefault(), "%.2f×", Prefs.integer(c, "car_rate") / 100f)
                + " · głośność " + Prefs.integer(c, "car_volume") + "%";
    }

    private static void cell(RemoteViews rv, int cellId, int valId, int barId, String prefix,
                             int level, boolean charging, boolean visible) {
        rv.setViewVisibility(cellId, visible ? android.view.View.VISIBLE : android.view.View.GONE);
        if (!visible) return;
        rv.setTextViewText(valId, prefix + pct(level, charging));
        rv.setProgressBar(barId, 100, Math.max(level, 0), false);
        if (Build.VERSION.SDK_INT >= 31) {
            int color = charging ? 0xFF42A5F5 : level > 50 ? 0xFF4CAF50 : level > 20 ? 0xFFFFC107 : 0xFFF44336;
            rv.setColorStateList(barId, "setProgressTintList", ColorStateList.valueOf(color));
        }
    }

    private void lowBatteryWarning(boolean split, int one) {
        int min;
        if (split) {
            min = Math.min(left < 0 || chL ? 101 : left, right < 0 || chR ? 101 : right);
        } else {
            min = one < 0 ? 101 : one;
        }
        if (min > 25) warned = false;
        if (min <= 15 && !warned && Prefs.bool(svc, "lowBatteryVoice")) {
            warned = true;
            svc.speak("Uwaga, słaba bateria słuchawek. " + min + " procent.");
        }
    }
}
