package de.ronny.pololauncher;

import java.util.Locale;

/** Sortiert Apps grob in Reiter der App-Seite (Fahren, Medien, Werkzeuge) nach Name und Paketname. Ohne Android. */
final class AppCategory {
    static final int ALL = 0;
    static final int DRIVING = 1;
    static final int MEDIA = 2;
    static final int TOOLS = 3;
    static final String[] TAB_LABELS = {"Alle", "Fahren", "Medien", "Werkzeuge"};

    private static final String[] DRIVING_WORDS = {
            "carplay", "android auto", "androidauto", "dab", "radio", "blitzer", "tank", "navi", "maps", "karte",
            "fahrzeug", "obd", "front cam", "frontcam", "rückfahr", "rueckfahr", "dashcam", "polo", "waze",
            "sygic", "tomtom", "parken", "verkehr", "speedcam", "fuel", "gas"};
    private static final String[] MEDIA_WORDS = {
            "music", "musik", "spotify", "youtube", "video", "galerie", "gallery", "foto", "photo", "player",
            "bluetooth", "av-in", "avin", "tv", "kamera", "camera", "podcast", "netflix", "audio", "mediathek"};

    private AppCategory() {}

    /** Reiter einer App: {@link #DRIVING}, {@link #MEDIA} oder {@link #TOOLS} (alles andere). */
    static int of(String label, String packageName) {
        String name = (label == null ? "" : label).toLowerCase(Locale.ROOT);
        String both = name + " " + (packageName == null ? "" : packageName.toLowerCase(Locale.ROOT));
        if (containsAny(name, both, DRIVING_WORDS)) return DRIVING;
        if (containsAny(name, both, MEDIA_WORDS)) return MEDIA;
        return TOOLS;
    }

    /** True, wenn die App unter diesem Reiter erscheint ({@link #ALL} zeigt alles). */
    static boolean matches(int tab, String label, String packageName) {
        return tab == ALL || of(label, packageName) == tab;
    }

    /** Kurze Wörter (bis 4 Buchstaben) zählen nur im App-Namen, damit sie nicht zufällig in Paketnamen treffen. */
    private static boolean containsAny(String name, String both, String[] words) {
        for (String word : words) {
            if ((word.length() <= 4 ? name : both).contains(word)) return true;
        }
        return false;
    }
}
