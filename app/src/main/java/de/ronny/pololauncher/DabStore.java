package de.ronny.pololauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The DAB+ stations found by the last scan (stored as common stations, see {@link DabEntry}). */
final class DabStore {
    private static final String PREFS = "dab";

    private DabStore() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static synchronized List<WebStation> stations(Context c) { return WebStationList.parse(prefs(c).getString("stations", "")); }

    /** Replaces the list with the scan result (sorted by name) and updates favourites/recents with the new tuning data. */
    static synchronized void saveScan(Context c, List<DabEntry> found) {
        List<WebStation> list = new ArrayList<>();
        for (DabEntry e : found) {
            WebStation s = e.toStation();
            if (WebStationList.indexOf(list, s.id) < 0) list.add(s);
        }
        list.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        prefs(c).edit().putString("stations", WebStationList.serialize(list)).putLong("scanned", System.currentTimeMillis()).apply();
        WebRadioStore.refresh(c, list);
    }
}
