package com.kadrixter.notify;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Plays utterances one after another, each with Piper or the system TTS, so the two never overlap. */
final class SpeechQueue {
    static final class Item {
        final String text, lang, piperId;
        final int rate;
        final float volume;
        Item(String text, String lang, String piperId, int rate, float volume) {
            this.text = text; this.lang = lang; this.piperId = piperId; this.rate = rate; this.volume = volume;
        }
    }

    private final Context ctx;
    private final PiperEngine piper;
    private final Runnable onIdle;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicInteger pending = new AtomicInteger();
    private final Map<String, CountDownLatch> waits = new ConcurrentHashMap<>();
    private volatile AtomicBoolean cancel = new AtomicBoolean();
    private volatile TextToSpeech tts;

    SpeechQueue(Context ctx, PiperEngine piper, Runnable onIdle) {
        this.ctx = ctx;
        this.piper = piper;
        this.onIdle = onIdle;
    }

    void setTts(TextToSpeech t) { tts = t; }

    int pending() { return pending.get(); }

    void add(Item it, boolean flush) {
        if (flush) stop();
        AtomicBoolean mine = cancel;
        pending.incrementAndGet();
        worker.execute(() -> {
            try {
                if (!mine.get()) play(it, mine);
            } catch (Throwable ignored) {
            } finally {
                if (pending.decrementAndGet() == 0) onIdle.run();
            }
        });
    }

    private void play(Item it, AtomicBoolean mine) throws InterruptedException {
        if (it.piperId != null && piper.play(it.piperId, it.text, it.rate / 100f, it.volume, mine)) return;
        TextToSpeech t = tts;
        if (t == null) return;
        String id = "q" + System.nanoTime();
        CountDownLatch done = new CountDownLatch(1);
        waits.put(id, done);
        try {
            Speech.useLang(ctx, t, it.lang, it.rate);
            t.speak(it.text, TextToSpeech.QUEUE_ADD, Speech.params(Math.round(it.volume * 100)), id);
            long limit = System.currentTimeMillis() + 8000 + it.text.length() * 150L;
            while (!mine.get() && System.currentTimeMillis() < limit) {
                if (done.await(100, TimeUnit.MILLISECONDS)) break;
            }
        } finally {
            waits.remove(id);
        }
    }

    /** Called by the system TTS listener when an utterance ends in any way. */
    void utteranceDone(String id) {
        CountDownLatch l = waits.get(id);
        if (l != null) l.countDown();
    }

    void stop() {
        cancel.set(true);
        cancel = new AtomicBoolean();
        TextToSpeech t = tts;
        if (t != null) t.stop();
        piper.stop();
    }

    void shutdown() {
        stop();
        worker.execute(piper::release);
        worker.shutdown();
    }
}
