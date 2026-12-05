package com.kadrixter.notify;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Recent notifications (in memory only): what was read or skipped, and why. */
final class History {
    private History() {}

    static final class Entry {
        final long time;
        final String app, text, reason;
        Entry(String app, String text, String reason) {
            this.time = System.currentTimeMillis();
            this.app = app; this.text = text; this.reason = reason;
        }
    }

    private static final Deque<Entry> items = new ArrayDeque<>();
    private static int version = 0;

    static synchronized void add(String app, String text, String reason) {
        items.addFirst(new Entry(app, text, reason));
        while (items.size() > 30) items.removeLast();
        version++;
    }

    static synchronized List<Entry> recent() { return new ArrayList<>(items); }

    static synchronized int version() { return version; }
}
