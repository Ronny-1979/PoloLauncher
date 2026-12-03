package de.ronny.pololauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

/** The five dock slots: app the user picked per slot (component "package/activity"); empty = the slot's default. */
final class DockSlot {
    private static final String PREFS = "dock_slot";
    static final int COUNT = 5;

    private DockSlot() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Saved component or null. */
    static ComponentName get(Context c, int slot) {
        return parse(prefs(c).getString(key(slot), ""));
    }

    static void set(Context c, int slot, ComponentName component) {
        prefs(c).edit().putString(key(slot), component == null ? "" : component.flattenToString()).apply();
    }

    static String key(int slot) { return "slot_" + slot; }

    static ComponentName parse(String text) {
        if (text == null || text.isEmpty()) return null;
        return ComponentName.unflattenFromString(text);
    }
}
