package com.kadrixter.notify;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Applies voice settings to a TextToSpeech instance and lists voices. */
final class Speech {
    private Speech() {}

    static final Locale PL = new Locale("pl", "PL");
    private static final Pattern GOOGLE = Pattern.compile("^[a-z]{2,3}-[a-z]{2,3}-x-([a-z]+)-(local|network)$");

    static AudioAttributes attrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
    }

    static void apply(Context c, TextToSpeech tts) {
        String wanted = Prefs.str(c, "voice");
        boolean ok = false;
        if (!wanted.isEmpty()) {
            try {
                for (Voice v : tts.getVoices()) {
                    if (v.getName().equals(wanted)) {
                        ok = tts.setVoice(v) == TextToSpeech.SUCCESS;
                        break;
                    }
                }
            } catch (Exception ignored) { }
        }
        if (!ok) {
            try {
                if (tts.setLanguage(PL) < 0) tts.setLanguage(Locale.getDefault());
            } catch (Exception ignored) { }
        }
        tts.setSpeechRate(Prefs.integer(c, "rate") / 100f);
        tts.setPitch(Prefs.integer(c, "pitch") / 100f);
        tts.setAudioAttributes(attrs());
    }

    static Bundle params(Context c) { return params(Prefs.integer(c, "volume")); }

    static Bundle params(int volume) {
        Bundle b = new Bundle();
        b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume / 100f);
        return b;
    }

    /** Best installed English voice of the engine: offline first, then US, then quality. */
    static Voice english(TextToSpeech tts) {
        Voice best = null;
        int bestScore = -1;
        try {
            for (Voice v : tts.getVoices()) {
                if (!"en".equals(v.getLocale().getLanguage())) continue;
                Set<String> f = v.getFeatures();
                if (f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                int score = v.getQuality() + (v.isNetworkConnectionRequired() ? 0 : 1000)
                        + ("US".equals(v.getLocale().getCountry()) ? 200 : 0);
                if (score > bestScore) { bestScore = score; best = v; }
            }
        } catch (Exception ignored) { }
        return best;
    }

    /** Switches to the user's voice ("pl") or an English one ("en"); rate comes from the profile. */
    static void useLang(Context c, TextToSpeech tts, String lang, int rate) {
        boolean done = false;
        if ("en".equals(lang)) {
            Voice v = english(tts);
            try {
                done = v != null ? tts.setVoice(v) == TextToSpeech.SUCCESS : tts.setLanguage(Locale.US) >= 0;
            } catch (Exception ignored) { }
        }
        if (!done) apply(c, tts);
        tts.setSpeechRate(rate / 100f);
    }

    /** Polish voices of the engine; all voices if it has no Polish ones. */
    static List<Voice> voices(TextToSpeech tts) {
        List<Voice> pl = new ArrayList<>(), all = new ArrayList<>();
        try {
            Set<Voice> vs = tts.getVoices();
            if (vs != null) for (Voice v : vs) {
                all.add(v);
                if ("pl".equals(v.getLocale().getLanguage())) pl.add(v);
            }
        } catch (Exception ignored) { }
        List<Voice> out = pl.isEmpty() ? all : pl;
        out.sort((a, b) -> label(a).compareToIgnoreCase(label(b)));
        return out;
    }

    static String label(Voice v) {
        String n = v.getName();
        String out;
        Matcher m = GOOGLE.matcher(n);
        if (m.matches()) {
            out = "Głos " + m.group(1).toUpperCase(Locale.ROOT)
                    + ("network".equals(m.group(2)) ? " · online, lepsza jakość" : " · offline");
        } else if (n.endsWith("-language")) {
            out = "Standardowy";
        } else {
            out = n;
        }
        if (!"pl".equals(v.getLocale().getLanguage())) out += " (" + v.getLocale().getDisplayName() + ")";
        Set<String> f = v.getFeatures();
        if (f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) out += " · do pobrania";
        return out;
    }
}
