package com.kadrixter.notify;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Tells English messages from Polish ones (also Polish typed without diacritics). */
final class Lang {
    private Lang() {}

    // Words that are common in English and do not exist in Polish ("i", "a", "to", "on", "no" left out).
    private static final Set<String> EN = new HashSet<>(Arrays.asList(
            "the", "is", "are", "was", "were", "you", "your", "you're", "i'm", "it", "it's", "and", "of",
            "in", "for", "with", "what", "how", "this", "that", "my", "me", "we", "they", "have", "has",
            "do", "does", "don't", "can", "can't", "not", "yes", "be", "will", "just", "but", "at", "if",
            "are", "there", "here", "about", "would", "should", "could", "get", "got", "going", "know",
            "like", "want", "need", "think", "see", "good", "thanks", "thank", "please", "where", "when",
            "why", "who", "from", "all", "now", "today", "tomorrow", "let's", "let", "hey", "hello", "an"));
    private static final Set<String> PL = new HashSet<>(Arrays.asList(
            "nie", "jest", "sie", "się", "co", "jak", "tak", "ze", "że", "na", "w", "z", "do", "mi",
            "ja", "ty", "ale", "czy", "juz", "już", "mam", "masz", "siema", "elo", "jestem", "bo",
            "tam", "tu", "ten", "ta", "jutro", "dzis", "dziś", "teraz", "gdzie", "kiedy", "dlaczego",
            "wiem", "moze", "może", "chce", "chcę", "idziesz", "dobra", "dzieki", "dzięki", "pa", "hej"));

    static boolean isEnglish(String s) {
        if (s == null) return false;
        String low = s.toLowerCase(Locale.ROOT);
        if (low.matches("(?s).*[ąćęłńóśźż].*")) return false;
        int words = 0, en = 0, pl = 0;
        for (String w : low.split("[^a-z']+")) {
            if (w.isEmpty()) continue;
            words++;
            if (EN.contains(w)) en++;
            if (PL.contains(w)) pl++;
        }
        return words >= 2 && en >= 2 && en > pl * 2 && en * 4 >= words;
    }
}
