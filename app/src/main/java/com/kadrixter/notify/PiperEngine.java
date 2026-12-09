package com.kadrixter.notify;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Synthesizes with a Piper voice and plays it. Keeps the two most recent voices loaded. */
final class PiperEngine {
    private final Context ctx;
    private final Map<String, OfflineTts> loaded = new LinkedHashMap<>();
    private volatile AudioTrack track;

    PiperEngine(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    /** Blocking. Returns false if the voice could not be used (caller falls back to the system voice). */
    boolean play(String id, String text, float speed, float volume, AtomicBoolean cancelled) {
        OfflineTts tts;
        GeneratedAudio audio;
        try {
            tts = load(id);
            if (tts == null) return false;
            audio = tts.generate(text, 0, speed);
        } catch (Throwable t) {
            return false;
        }
        if (cancelled.get()) return true;
        float[] s = audio.getSamples();
        if (s.length == 0) return false; // nothing generated: let the system voice read it
        short[] pcm = new short[s.length];
        for (int i = 0; i < s.length; i++) {
            float v = Math.max(-1f, Math.min(1f, s[i]));
            pcm[i] = (short) (v * 32767);
        }
        int rate = audio.getSampleRate();
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(Speech.attrs())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        try {
            t.write(pcm, 0, pcm.length);
            t.setVolume(volume);
            track = t;
            t.play();
            long end = SystemClock.elapsedRealtime() + pcm.length * 1000L / rate + 500;
            while (!cancelled.get() && SystemClock.elapsedRealtime() < end
                    && t.getPlaybackHeadPosition() < pcm.length) {
                SystemClock.sleep(30);
            }
        } finally {
            track = null;
            try { t.stop(); } catch (Exception ignored) { }
            t.release();
        }
        return true;
    }

    void stop() {
        AudioTrack t = track;
        if (t != null) try { t.pause(); } catch (Exception ignored) { }
    }

    synchronized void release() {
        for (OfflineTts t : loaded.values()) t.release();
        loaded.clear();
    }

    private synchronized OfflineTts load(String id) {
        OfflineTts t = loaded.remove(id);
        if (t == null) {
            if (!Piper.installed(ctx, id)) return null;
            File d = Piper.dir(ctx, id);
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(new File(d, "model.onnx").getAbsolutePath());
            vits.setTokens(new File(d, "tokens.txt").getAbsolutePath());
            vits.setDataDir(Piper.espeak(ctx).getAbsolutePath());
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(2);
            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(model);
            t = new OfflineTts(null, cfg);
        }
        loaded.put(id, t);
        while (loaded.size() > 2) {
            Iterator<OfflineTts> it = loaded.values().iterator();
            it.next().release();
            it.remove();
        }
        return t;
    }
}
