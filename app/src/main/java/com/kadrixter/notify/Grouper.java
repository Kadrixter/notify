package com.kadrixter.notify;

/** Remembers who spoke last, so a run of messages from one person names them only once. */
final class Grouper {
    private String lastThread;
    private long lastAt;

    /** True if this message continues the previous one (same app and sender, within the gap). */
    synchronized boolean continues(String thread, long gapMs) {
        long now = System.currentTimeMillis();
        boolean same = thread.equals(lastThread) && now - lastAt < gapMs;
        lastThread = thread;
        lastAt = now;
        return same;
    }

    synchronized void reset() { lastThread = null; }
}
