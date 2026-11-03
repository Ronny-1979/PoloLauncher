package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.List;

/**
 * Alle auswählbaren Karten-Regionen: Deutschland (14 Pakete) und seine Nachbarländer samt Polen.
 *
 * Quelle ist überall Geofabrik: Karte = {path}-shortbread-1.0.mbtiles, Straßendaten = {path}-latest.osm.pbf.
 * Nicht jede Region hat bei Geofabrik eine Karten-Datei; das Auswahlmenü prüft das beim Öffnen.
 * Die deutschen Schlüssel sind unverändert (bereits installierte Dateien bleiben gültig),
 * ausländische Schlüssel tragen ein Länderkürzel als Präfix. Reine Java-Klasse.
 */
final class RegionCatalog {
    static final class Entry {
        final String key, name, country, path;
        /** minLon, minLat, maxLon, maxLat (grob, nur zur Auswahl der Kachelquelle an der Position). */
        final double[] box;
        Entry(String key, String name, String country, String path, double[] box) {
            this.key = key; this.name = name; this.country = country; this.path = path; this.box = box;
        }
        String mapUrl() { return "https://download.geofabrik.de/" + path + "-shortbread-1.0.mbtiles"; }
        String trafficUrl() { return "https://download.geofabrik.de/" + path + "-latest.osm.pbf"; }
    }

    static final String DE = "Deutschland";
    static final String PL = "Polen";
    static final String[] COUNTRIES = {DE, "Tschechien", "Österreich", "Schweiz", "Luxemburg",
            "Belgien", "Niederlande", "Dänemark", PL};

    private static final List<Entry> ALL = new ArrayList<>();

    private static void de(String key, String name, double a, double b, double c, double d) {
        ALL.add(new Entry(key, name, DE, "europe/germany/" + key, new double[]{a, b, c, d}));
    }

    private static void other(String country, String key, String name, String path,
                              double a, double b, double c, double d) {
        ALL.add(new Entry(key, name, country, path, new double[]{a, b, c, d}));
    }

    static {
        // Reihenfolge und Schlüssel der deutschen Pakete = GermanyOfflineStore.REGION_KEYS (durch Test geprüft).
        de("baden-wuerttemberg", "Baden-Württemberg", 7.51, 47.53, 10.50, 49.79);
        de("bayern", "Bayern", 8.97, 47.27, 13.84, 50.57);
        de("brandenburg", "Brandenburg (mit Berlin)", 11.27, 51.36, 14.77, 53.56);
        de("hamburg", "Hamburg", 8.42, 53.39, 10.33, 53.96);
        de("hessen", "Hessen", 7.77, 49.39, 10.24, 51.66);
        de("mecklenburg-vorpommern", "Mecklenburg-Vorpommern", 10.59, 53.11, 14.42, 54.70);
        de("niedersachsen", "Niedersachsen (mit Bremen)", 6.65, 51.30, 11.60, 53.90);
        de("nordrhein-westfalen", "Nordrhein-Westfalen", 5.86, 50.32, 9.46, 52.53);
        de("rheinland-pfalz", "Rheinland-Pfalz", 6.11, 48.97, 8.51, 50.94);
        de("saarland", "Saarland", 6.36, 49.11, 7.41, 49.64);
        de("sachsen-anhalt", "Sachsen-Anhalt", 10.56, 50.94, 13.19, 53.04);
        de("sachsen", "Sachsen", 11.87, 50.17, 15.04, 51.69);
        de("schleswig-holstein", "Schleswig-Holstein", 7.87, 53.36, 11.31, 55.06);
        de("thueringen", "Thüringen", 9.88, 50.20, 12.65, 51.65);

        other("Tschechien", "cz", "Tschechien", "europe/czech-republic", 12.09, 48.55, 18.86, 51.06);
        other("Österreich", "at", "Österreich", "europe/austria", 9.53, 46.37, 17.16, 49.02);
        other("Schweiz", "ch", "Schweiz", "europe/switzerland", 5.96, 45.82, 10.49, 47.81);
        other("Luxemburg", "lu", "Luxemburg", "europe/luxembourg", 5.73, 49.45, 6.53, 50.18);
        other("Belgien", "be", "Belgien", "europe/belgium", 2.54, 49.50, 6.41, 51.50);
        other("Niederlande", "nl", "Niederlande", "europe/netherlands", 3.36, 50.75, 7.23, 53.55);
        other("Dänemark", "dk", "Dänemark", "europe/denmark", 8.07, 54.56, 15.20, 57.75);

        pl("dolnoslaskie", "Niederschlesien", 14.8, 50.1, 17.8, 51.8);
        pl("kujawsko-pomorskie", "Kujawien-Pommern", 17.2, 52.3, 19.8, 53.7);
        pl("lodzkie", "Łódź", 18.0, 50.8, 20.6, 52.4);
        pl("lubelskie", "Lublin", 21.6, 50.2, 24.2, 52.3);
        pl("lubuskie", "Lebus", 14.5, 51.3, 16.4, 53.2);
        pl("malopolskie", "Kleinpolen", 19.0, 49.2, 21.5, 50.5);
        pl("mazowieckie", "Masowien", 19.2, 51.0, 23.2, 53.5);
        pl("opolskie", "Oppeln", 17.0, 49.9, 18.7, 51.2);
        pl("podkarpackie", "Karpatenvorland", 21.0, 49.0, 23.6, 50.9);
        pl("podlaskie", "Podlachien", 21.6, 52.6, 24.2, 54.4);
        pl("pomorskie", "Pommern", 16.7, 53.5, 19.6, 54.9);
        pl("slaskie", "Schlesien", 18.0, 49.4, 19.9, 51.0);
        pl("swietokrzyskie", "Heiligkreuz", 19.9, 50.2, 21.9, 51.2);
        pl("warminsko-mazurskie", "Ermland-Masuren", 19.2, 53.1, 22.9, 54.5);
        pl("wielkopolskie", "Großpolen", 15.7, 51.3, 19.0, 53.5);
        pl("zachodniopomorskie", "Westpommern", 14.1, 52.6, 16.7, 54.5);
    }

    private static void pl(String slug, String name, double a, double b, double c, double d) {
        other(PL, "pl-" + slug, name, "europe/poland/" + slug, a, b, c, d);
    }

    private RegionCatalog() {}

    static int size() { return ALL.size(); }
    static Entry at(int index) { return ALL.get(index); }

    static String[] keys() {
        String[] out = new String[ALL.size()];
        for (int i = 0; i < out.length; i++) out[i] = ALL.get(i).key;
        return out;
    }

    static Entry find(String key) {
        if (key == null) return null;
        for (Entry e : ALL) if (e.key.equals(key)) return e;
        return null;
    }

    static boolean known(String key) { return find(key) != null; }

    static List<Entry> ofCountry(String country) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : ALL) if (e.country.equals(country)) out.add(e);
        return out;
    }

    /** Länder mit nur einer Region (z. B. Tschechien): im Menü direkt ein Eintrag ohne Unterliste. */
    static boolean singleRegion(String country) { return ofCountry(country).size() == 1; }
}
