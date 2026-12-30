package de.ronny.pololauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/** Favourites, recently played stations and the last station of the web radio (SharedPreferences). */
final class WebRadioStore {
    private static final String PREFS = "webradio";

    private WebRadioStore() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static synchronized List<WebStation> favorites(Context c) { return WebStationList.parse(prefs(c).getString("favorites", "")); }

    static synchronized List<WebStation> recents(Context c) { return WebStationList.parse(prefs(c).getString("recents", "")); }

    static synchronized boolean isFavorite(Context c, String id) { return WebStationList.indexOf(favorites(c), id) >= 0; }

    /** Adds or removes; returns the new state (true = now a favourite). */
    static synchronized boolean toggleFavorite(Context c, WebStation s) {
        List<WebStation> list = favorites(c);
        boolean now;
        if (WebStationList.indexOf(list, s.id) >= 0) { WebStationList.remove(list, s.id); now = false; }
        else now = WebStationList.add(list, s);
        prefs(c).edit().putString("favorites", WebStationList.serialize(list)).apply();
        return now;
    }

    static synchronized void markPlayed(Context c, WebStation s) {
        List<WebStation> list = recents(c);
        WebStationList.pushRecent(list, s);
        prefs(c).edit().putString("recents", WebStationList.serialize(list)).putString("last", s.toLine()).apply();
    }

    /** True while the web radio should continue after a restart (it was playing and not stopped by the user or taken over by DAB+). */
    static boolean resumeWanted(Context c) { return prefs(c).getBoolean("resume", false); }

    static void setResumeWanted(Context c, boolean wanted) { prefs(c).edit().putBoolean("resume", wanted).apply(); }

    static synchronized WebStation last(Context c) { return WebStation.fromLine(prefs(c).getString("last", "")); }

    /** Next or previous favourite after the given station; null without favourites. */
    static WebStation neighbourFavorite(Context c, String currentId, int delta) {
        return WebStationList.neighbour(favorites(c), currentId, delta);
    }
}
