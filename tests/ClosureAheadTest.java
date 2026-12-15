package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ClosureAheadTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private static RoadClosures.Item item(String id, int kind, double[] lon, double[] lat, long to) {
        return new RoadClosures.Item(id, "Wellerswalder Weg", "", "Oschatz", "", "Bau", kind == 1 ? "Vollsperrung" : "halbseitig",
                "", "01.12.2026", "23.12.2026", 0L, to, kind, lon, lat);
    }

    public static void main(String[] args) {
        long now = 1_000_000L, far = now + 10_000_000L;
        // north-south road at lon 13.0 from lat 51.300 to 51.310
        RoadClosures.Item full = item("a", 1, new double[]{13.0, 13.0}, new double[]{51.300, 51.310}, far);
        List<RoadClosures.Item> items = Collections.singletonList(full);

        check(Math.abs(ClosureAhead.lookahead(13.9) - 486.5) < 1, "lookahead 50 km/h");
        check(ClosureAhead.lookahead(1) == 250 && ClosureAhead.lookahead(100) == 1500, "lookahead clamp");

        ClosureAhead.Warning w = ClosureAhead.find(items, now, true, 51.297, 13.0, 0, 13.9);
        check(w != null && w.meters > 300 && w.meters < 370, "ahead found " + (w == null ? -1 : w.meters));
        check(ClosureAhead.find(items, now, true, 51.297, 13.0, 0, 0.5) == null, "below 5 km/h");
        check(ClosureAhead.find(items, now, true, 51.297, 13.0, 180, 13.9) == null, "driving away");
        check(ClosureAhead.find(items, now, true, 51.290, 13.0, 0, 13.9) == null, "too far");
        check(ClosureAhead.find(items, now, true, 51.297, 13.01, 0, 13.9) == null, "road beside us");
        check(ClosureAhead.find(items, far + 1, true, 51.297, 13.0, 0, 13.9) == null, "expired");
        // side street crossing our path is not warned
        RoadClosures.Item cross = item("c", 1, new double[]{12.998, 13.002}, new double[]{51.299, 51.299}, far);
        check(ClosureAhead.find(Collections.singletonList(cross), now, true, 51.297, 13.0, 0, 13.9) == null, "crossing street");
        // restrictions flag
        RoadClosures.Item part = item("p", 2, new double[]{13.0, 13.0}, new double[]{51.300, 51.310}, far);
        check(ClosureAhead.find(Collections.singletonList(part), now, false, 51.297, 13.0, 0, 13.9) == null, "restrictions off");
        check(ClosureAhead.find(Collections.singletonList(part), now, true, 51.297, 13.0, 0, 13.9) != null, "restrictions on");
        // full wins over restriction
        List<RoadClosures.Item> both = new ArrayList<>();
        both.add(part); both.add(full);
        check(ClosureAhead.find(both, now, true, 51.297, 13.0, 0, 13.9).item.id.equals("a"), "full wins");

        check(ClosureAhead.distanceText(800).equals("800 m"), "800 m");
        check(ClosureAhead.distanceText(333).equals("350 m"), "round 50");
        check(ClosureAhead.distanceText(1200).equals("1,2 km"), "km " + ClosureAhead.distanceText(1200));
        check(ClosureAhead.shortDate("23.12.2026  18 Uhr").equals("23.12."), "date");
        check(ClosureAhead.shortDate("offen").isEmpty() && ClosureAhead.shortDate(null).isEmpty(), "no date");
        String t = ClosureAhead.text(new ClosureAhead.Warning(full, 800));
        check(t.equals("Vollsperrung in 800 m: Wellerswalder Weg, bis 23.12. · Bau"), t);
        check(ClosureAhead.shortReason("  Zuckerrübenverladung ").equals("Zuckerrübenverladung"), "reason trimmed");
        check(ClosureAhead.shortReason("").isEmpty() && ClosureAhead.shortReason(null).isEmpty(), "no reason");
        String longReason = ClosureAhead.shortReason("Fahrbahnerneuerung mit Kanalbau und Leitungsverlegung");
        check(longReason.length() == 30 && longReason.endsWith("…"), "long reason cut: " + longReason);

        // tracker: once per closure, 15 s, quiet period
        ClosureAhead.Tracker tr = new ClosureAhead.Tracker();
        ClosureAhead.Banner b = tr.update(items, now, true, 51.297, 13.0, 0, 13.9);
        check(b != null && b.full, "tracker shows");
        check(tr.update(items, now + 10_000, true, 51.297, 13.0, 0, 13.9) != null, "still shown at 10 s");
        check(tr.update(items, now + 16_000, true, 51.297, 13.0, 0, 13.9) == null, "gone after 15 s");
        check(tr.update(items, now + 20_000, true, 51.297, 13.0, 0, 13.9) == null, "not announced again");
        check(tr.update(items, now + 16_000 + 11 * 60_000L, true, 51.297, 13.0, 0, 13.9) != null, "again after quiet time");
        // keeps for 4 s after leaving the view, then hides
        ClosureAhead.Tracker t2 = new ClosureAhead.Tracker();
        t2.update(items, now, true, 51.297, 13.0, 0, 13.9);
        check(t2.update(items, now + 2_000, true, 51.297, 13.0, 180, 13.9) != null, "kept 2 s");
        check(t2.update(items, now + 6_000, true, 51.297, 13.0, 180, 13.9) == null, "hidden after 4 s");
        System.out.println("ClosureAheadTest: all cases passed");
    }
}
