package com.kadrixter.notify;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Catalog of Piper neural voices and their download from the "voices" GitHub release. */
final class Piper {
    private Piper() {}

    private static final String BASE = "https://github.com/Kadrixter/notify/releases/download/voices/";

    static final class V {
        final String id, label, lang;
        final int mb;
        V(String id, String label, String lang, int mb) { this.id = id; this.label = label; this.lang = lang; this.mb = mb; }
    }

    static final List<V> VOICES = Arrays.asList(
            new V("pl_PL-gosia-medium", "Gosia · kobieta", "pl", 12),
            new V("pl_PL-justyna_wg_glos-medium", "Justyna · kobieta", "pl", 12),
            new V("pl_PL-darkman-medium", "Darkman · mężczyzna", "pl", 12),
            new V("pl_PL-meski_wg_glos-medium", "Męski · mężczyzna", "pl", 12),
            new V("pl_PL-bass-high", "Bass · mężczyzna, wysoka jakość", "pl", 26),
            new V("en_US-amy-medium", "Amy · kobieta", "en", 12),
            new V("en_US-lessac-medium", "Lessac · kobieta", "en", 12),
            new V("en_US-ryan-high", "Ryan · mężczyzna, wysoka jakość", "en", 25));

    interface Progress { void on(String text); }

    static File root(Context c) { return new File(c.getFilesDir(), "piper"); }

    static File dir(Context c, String id) { return new File(root(c), id); }

    static File espeak(Context c) { return new File(root(c), "espeak-ng-data"); }

    static boolean installed(Context c, String id) {
        if (id == null || id.isEmpty()) return false;
        File d = dir(c, id);
        return new File(d, "model.onnx").isFile() && new File(d, "tokens.txt").isFile()
                && new File(espeak(c), "phontab").isFile();
    }

    /** Downloads the pronunciation data (once) and the voice. Blocking, call off the main thread. */
    static void download(Context c, String id, Progress p) throws IOException {
        if (!new File(espeak(c), "phontab").isFile()) fetch(c, "espeak-ng-data.zip", root(c), "dane wymowy", p);
        File tmp = new File(root(c), id + ".part");
        deleteTree(tmp);
        fetch(c, id + ".zip", tmp, "głos", p);
        File d = dir(c, id);
        deleteTree(d);
        if (!tmp.renameTo(d)) throw new IOException("nie można zapisać głosu");
    }

    static void deleteAll(Context c) { deleteTree(root(c)); }

    private static void fetch(Context c, String name, File into, String what, Progress p) throws IOException {
        File zip = new File(c.getCacheDir(), name);
        HttpURLConnection con = (HttpURLConnection) new URL(BASE + name).openConnection();
        con.setInstanceFollowRedirects(true);
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setRequestProperty("User-Agent", "Notify-Android");
        try {
            if (con.getResponseCode() != 200) throw new IOException("HTTP " + con.getResponseCode());
            long total = con.getContentLengthLong(), done = 0;
            int lastPct = -1;
            try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(zip)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != lastPct) {
                        lastPct = pct;
                        p.on("Pobieranie: " + what + (pct >= 0 ? " " + pct + "%" : "…"));
                    }
                }
            }
        } finally {
            con.disconnect();
        }
        p.on("Rozpakowywanie: " + what + "…");
        unzip(zip, into);
        zip.delete();
    }

    private static void unzip(File zip, File into) throws IOException {
        String base = into.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            while ((e = z.getNextEntry()) != null) {
                File f = new File(into, e.getName());
                if (!f.getCanonicalPath().startsWith(base)) throw new IOException("zły plik w paczce");
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(f)) {
                    int n;
                    while ((n = z.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
        }
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
