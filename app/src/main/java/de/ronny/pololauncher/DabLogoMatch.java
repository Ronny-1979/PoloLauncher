package de.ronny.pololauncher;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Finds the web radio directory entry that belongs to a DAB+ station name, so its logo can be used (pure, no Android). */
final class DabLogoMatch {
    private DabLogoMatch() {}

    /** Lower case, without accents, spaces and punctuation. */
    static String normalize(String name) {
        if (name == null) return "";
        String s = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * The best candidate that has a logo: an exact name match first, then a name that starts with the DAB name
     * (e.g. "MDR JUMP" – "MDR Jump Sachsen"), shortest first; null if nothing fits well enough.
     */
    static WebStation best(String dabName, List<WebStation> candidates) {
        String want = normalize(dabName);
        if (want.length() < 3 || candidates == null) return null;
        WebStation exact = null;
        WebStation prefix = null;
        int prefixLength = Integer.MAX_VALUE;
        for (WebStation c : candidates) {
            if (c.favicon.isEmpty() || !(c.favicon.startsWith("http://") || c.favicon.startsWith("https://"))) continue;
            String have = normalize(c.name);
            if (have.equals(want)) { if (exact == null) exact = c; }
            else if (want.length() >= 4 && have.startsWith(want) && have.length() < prefixLength) { prefix = c; prefixLength = have.length(); }
        }
        return exact != null ? exact : prefix;
    }
}
