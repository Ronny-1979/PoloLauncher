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

    /** Updates stored copies (favourites, recents, last) of stations that appear in the fresh list, e.g. after a DAB+ scan. */
    static synchronized void refresh(Context c, List<WebStation> fresh) {
        SharedPreferences.Editor edit = prefs(c).edit();
        for (String key : new String[]{"favorites", "recents"}) {
            List<WebStation> list = WebStationList.parse(prefs(c).getString(key, ""));
            boolean changed = false;
            for (int i = 0; i < list.size(); i++) {
                int at = WebStationList.indexOf(fresh, list.get(i).id);
                if (at >= 0 && !fresh.get(at).toLine().equals(list.get(i).toLine())) { list.set(i, fresh.get(at)); changed = true; }
            }
            if (changed) edit.putString(key, WebStationList.serialize(list));
        }
        WebStation last = WebStation.fromLine(prefs(c).getString("last", ""));
        if (last != null) {
            int at = WebStationList.indexOf(fresh, last.id);
            if (at >= 0) edit.putString("last", fresh.get(at).toLine());
        }
        edit.apply();
    }

    /** Removes the DAB+ stations from favourites (web radio favourites stay). */
    static synchronized void removeDabFavorites(Context c) {
        List<WebStation> list = favorites(c);
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).isDab()) { list.remove(i); changed = true; }
        if (changed) prefs(c).edit().putString("favorites", WebStationList.serialize(list)).apply();
    }

    /** Next or previous favourite after the given station; null without favourites. */
    static WebStation neighbourFavorite(Context c, String currentId, int delta) {
        return WebStationList.neighbour(favorites(c), currentId, delta);
    }
}
