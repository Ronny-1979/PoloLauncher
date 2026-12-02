package de.ronny.pololauncher;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public final class RoadClosuresTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    private static long berlin(int y, int mo, int d, int h, int mi, int s) {
        return ZonedDateTime.of(y, mo, d, h, mi, s, 0, ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli();
    }

    public static void main(String[] args) throws Exception {
        json();
        coordinates();
        dates();
        fixture();
        style();
        System.out.println("RoadClosuresTest: all cases passed");
    }

    private static void json() {
        Object v = MiniJson.parse("{\"a\":[1,2.5,-3e2,true,false,null],\"b\":\"Stra\\u00dfe \\\"x\\\"\\n\",\"c\":{}}");
        Map<?, ?> m = (Map<?, ?>) v;
        check(((List<?>) m.get("a")).size() == 6, "array size");
        check(((List<?>) m.get("a")).get(2).equals(-300d), "exponent");
        check("Straße \"x\"\n".equals(m.get("b")), "string escapes");
        check(((Map<?, ?>) m.get("c")).isEmpty(), "empty object");
        for (String bad : new String[] {"{\"a\":1} x", "{\"a\":", "[1,2", "{\"a\" 1}", "\"abc", "", "[1,]x"}) {
            boolean threw = false;
            try { MiniJson.parse(bad); } catch (IllegalArgumentException e) { threw = true; }
            check(threw, "bad JSON rejected: " + bad);
        }
    }

    private static void coordinates() {
        // reference values from PROJ (EPSG:25833 -> EPSG:4326)
        double[][] ref = {
            {321844.5369994945, 5710159.662998122, 12.432385537550823, 51.51443052802035},
            {382159.7299999309, 5631496.67999956, 13.326939249328621, 50.823185819616015},
            {300000, 5600000, 12.17868895132829, 50.51774074575428},
            {500000, 5700000, 15.0, 51.45118220677982}};
        for (double[] r : ref) {
            double[] ll = RoadClosures.toWgs84(33, r[0], r[1]);
            check(ll != null, "plausible point");
            check(Math.abs(ll[0] - r[2]) < 2e-6 && Math.abs(ll[1] - r[3]) < 2e-6,
                    "UTM33 conversion " + ll[0] + "," + ll[1] + " vs " + r[2] + "," + r[3]);
        }
        check(RoadClosures.toWgs84(33, 0, 0) == null, "implausible point rejected");
        check(RoadClosures.toWgs84(0, 13.1, 51.3) != null, "lon/lat passes through");
        check(RoadClosures.zoneOf(null) == 0, "no crs = lon/lat");
    }

    private static void dates() {
        check(RoadClosures.date("02.12.2026", false) == berlin(2026, 12, 2, 0, 0, 0), "start date = midnight");
        check(RoadClosures.date("02.12.2026", true) == berlin(2026, 12, 2, 23, 59, 59), "end date = end of day");
        check(RoadClosures.date("10.08.2026  06 Uhr", false) == berlin(2026, 8, 10, 6, 0, 0), "hour in summer time");
        check(RoadClosures.date("08.12.2026  16 Uhr", true) == berlin(2026, 12, 8, 16, 0, 59), "end hour");
        for (String bad : new String[] {null, "", "2.12.2026", "32.13.2026", "ab.cd.efgh", "02-12-2026"})
            check(RoadClosures.date(bad, false) == -1L, "bad date " + bad);
        check(RoadClosures.stamp("20261202170048.4642495") == berlin(2026, 12, 2, 17, 0, 48), "time stamp");
        check(RoadClosures.stamp("x") == 0L, "bad stamp");
        check(RoadClosures.classify("Vollsperrung") == RoadClosures.FULL, "full");
        check(RoadClosures.classify("Halbseitige Sperrung") == RoadClosures.PART, "half");
        check(RoadClosures.classify("Sperrung für LKW") == RoadClosures.PART, "trucks");
        check(RoadClosures.classify("Zeitweiliges Halte- oder Parkverbot") == 0, "parking ban hidden");
    }

    private static void fixture() throws Exception {
        String text = new String(Files.readAllBytes(Paths.get("tests/fixtures/closures_sample.geojson")), StandardCharsets.UTF_8);
        RoadClosures.Parsed p = RoadClosures.parse(text);
        check(p.features >= 15, "fixture feature count " + p.features);
        check(p.skipped >= 1, "parking ban skipped");
        check(p.items.size() == p.features - p.skipped, "counts add up");
        check(p.stampMs > 0L, "data stamp read");
        long now = berlin(2026, 12, 2, 12, 0, 0);
        RoadClosures.Item bahnhof = null;
        for (RoadClosures.Item i : p.items) if (i.street.startsWith("Bahnhofstraße") && i.place.startsWith("Oschatz")) bahnhof = i;
        check(bahnhof != null, "Bahnhofstraße Oschatz present");
        check(bahnhof.kind == RoadClosures.FULL, "Bahnhofstraße is a full closure");
        check(RoadClosures.active(bahnhof, now), "active in December");
        check(!RoadClosures.active(bahnhof, berlin(2026, 10, 18, 12, 0, 0)), "not yet active in October");
        check(!RoadClosures.active(bahnhof, berlin(2026, 12, 24, 0, 0, 1)), "over after 23.12.");
        check(bahnhof.lon[0] > 13.0 && bahnhof.lon[0] < 13.2 && bahnhof.lat[0] > 51.25 && bahnhof.lat[0] < 51.35, "position near Oschatz");

        String fc = RoadClosures.featureCollection(p.items, now, true);
        Map<?, ?> root = (Map<?, ?>) MiniJson.parse(fc);
        List<?> features = (List<?>) root.get("features");
        check(features.size() == 2 * RoadClosures.countActive(p.items, now, true), "one line and one sign point per closure");
        check(features.size() >= 16, "enough active closures near Oschatz: " + features.size());
        int full = 0;
        for (Object o : features) {
            Map<?, ?> props = (Map<?, ?>) ((Map<?, ?>) o).get("properties");
            if ("f".equals(props.get("k"))) full++;
            Map<?, ?> geometry = (Map<?, ?>) ((Map<?, ?>) o).get("geometry");
            List<?> coords = (List<?>) geometry.get("coordinates");
            if ("Point".equals(geometry.get("type"))) {
                check(coords.size() == 2 && String.valueOf(props.get("k")).startsWith("s"), "sign point");
                continue;
            }
            check(coords.size() >= 2, "line has points");
        }
        check(full == RoadClosures.countActive(p.items, now, false), "full closures counted");
        String onlyFull = RoadClosures.featureCollection(p.items, now, false);
        check(((List<?>) ((Map<?, ?>) MiniJson.parse(onlyFull)).get("features")).size() == 2 * full, "restrictions switched off");
        check(((List<?>) ((Map<?, ?>) MiniJson.parse(RoadClosures.featureCollection(p.items, berlin(2030, 1, 1, 0, 0, 0), true))).get("features")).isEmpty(),
                "nothing active in 2030");

        double[] mid = RoadClosures.midpoint(bahnhof);
        double minLon = 1e9, maxLon = -1e9, minLat = 1e9, maxLat = -1e9;
        for (int i = 0; i < bahnhof.lon.length; i++) {
            minLon = Math.min(minLon, bahnhof.lon[i]); maxLon = Math.max(maxLon, bahnhof.lon[i]);
            minLat = Math.min(minLat, bahnhof.lat[i]); maxLat = Math.max(maxLat, bahnhof.lat[i]);
        }
        check(mid[0] >= minLon && mid[0] <= maxLon && mid[1] >= minLat && mid[1] <= maxLat, "sign midpoint lies on the line's extent");
        double[] m2 = RoadClosures.midpoint(new RoadClosures.Item("t", "S", "", "", "", "", "Vollsperrung", "", "", "",
                0L, Long.MAX_VALUE, 1, new double[] {13.0, 13.0, 13.0}, new double[] {51.0, 51.001, 51.004}));
        check(Math.abs(m2[1] - 51.002) < 1e-9 && Math.abs(m2[0] - 13.0) < 1e-9, "midpoint by length: " + m2[1]);
        RoadClosures.Item hit = RoadClosures.nearest(p.items, now, true, bahnhof.lat[0], bahnhof.lon[0], 20);
        check(hit != null && hit.street.startsWith("Bahnhofstraße"), "tap on the line finds it");
        check(RoadClosures.nearest(p.items, now, true, 51.0, 12.0, 50) == null, "tap far away finds nothing");
        String text2 = RoadClosures.describe(bahnhof);
        check(text2.startsWith("Vollsperrung · Bahnhofstraße"), "describe head: " + text2);
        check(text2.contains("bis 23.12.2026"), "describe end: " + text2);
        for (RoadClosures.Item i : p.items)
            if (i.kind == RoadClosures.PART && RoadClosures.active(i, now)) {
                check(RoadClosures.nearest(p.items, now, false, i.lat[0], i.lon[0], 1) == null
                        || RoadClosures.nearest(p.items, now, false, i.lat[0], i.lon[0], 1).kind == RoadClosures.FULL,
                        "restrictions hidden for taps when switched off");
                break;
            }
    }

    private static void style() {
        String fc = "{\"type\":\"FeatureCollection\",\"features\":[]}";
        String plain = OfflineStyleComposer.compose(null, null, new String[] {"sachsen"}, new String[] {"mbtiles:///x.mbtiles"},
                "{\"id\":\"a\",\"type\":\"fill\",\"source\":\"@SRC@\",\"source-layer\":\"land\"}\n", "#fff");
        check(plain.equals(OfflineStyleComposer.compose(null, null, new String[] {"sachsen"}, new String[] {"mbtiles:///x.mbtiles"},
                "{\"id\":\"a\",\"type\":\"fill\",\"source\":\"@SRC@\",\"source-layer\":\"land\"}\n", "#fff", null, null)), "no overlay = unchanged");
        for (boolean night : new boolean[] {false, true}) for (boolean restrictions : new boolean[] {false, true}) {
            String json = OfflineStyleComposer.compose(null, null, new String[] {"sachsen", "thueringen"},
                    new String[] {"mbtiles:///x.mbtiles", "mbtiles:///y.mbtiles"},
                    "{\"id\":\"a@SRC@\",\"type\":\"fill\",\"source\":\"@SRC@\",\"source-layer\":\"land\"}\n", "#fff",
                    RoadClosureStyle.source(fc), RoadClosureStyle.layers(night, restrictions));
            Map<?, ?> style = (Map<?, ?>) MiniJson.parse(json);
            check(((Map<?, ?>) style.get("sources")).containsKey("closures"), "closure source present");
            List<?> layers = (List<?>) style.get("layers");
            Object last = ((Map<?, ?>) layers.get(layers.size() - 1)).get("id");
            check("closure-sign-full".equals(last), "closure layers on top (signs last)");
            boolean hasSignPart = false;
            for (Object l : layers) if ("closure-sign-part".equals(((Map<?, ?>) l).get("id"))) hasSignPart = true;
            check(hasSignPart == restrictions, "restriction sign follows the setting");
            boolean hasPart = false;
            for (Object l : layers) if ("closure-part".equals(((Map<?, ?>) l).get("id"))) hasPart = true;
            check(hasPart == restrictions, "restriction layer follows the setting");
        }
        // overlay without any region source must still produce a valid source map
        Map<?, ?> noRegion = (Map<?, ?>) MiniJson.parse(OfflineStyleComposer.compose(null, null, new String[0], new String[0], "", "#fff",
                RoadClosureStyle.source(fc), RoadClosureStyle.layers(false, true)));
        check(((Map<?, ?>) noRegion.get("sources")).size() == 1, "overlay-only sources valid");
    }
}
