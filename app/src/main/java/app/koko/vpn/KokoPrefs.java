package app.koko.vpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Persistent user preferences for routing, custom bridges, and split tunneling. */
final class KokoPrefs {
    static final int MODE_AUTO = -1;
    private static final String PREFS = "koko_vpn_prefs";
    private static final String KEY_MODE = "preferred_mode";
    private static final String KEY_LAST_ROUTE = "last_working_route";
    private static final String KEY_CUSTOM_BRIDGES = "custom_bridges";
    private static final String KEY_EXCLUDED_APPS = "excluded_apps";

    private KokoPrefs() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int getPreferredMode(Context context) {
        int mode = prefs(context).getInt(KEY_MODE, MODE_AUTO);
        if (mode < MODE_AUTO || mode > RoutePolicy.CUSTOM) return MODE_AUTO;
        return mode;
    }

    static void setPreferredMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_MODE, mode).apply();
    }

    static int getLastWorkingRoute(Context context) {
        // Default to Snowflake so censored networks connect quickly on first launch.
        int route = prefs(context).getInt(KEY_LAST_ROUTE, RoutePolicy.SNOW);
        if (route < RoutePolicy.DIRECT || route > RoutePolicy.OBFS) return RoutePolicy.SNOW;
        return route;
    }

    static void setLastWorkingRoute(Context context, int route) {
        if (route >= RoutePolicy.DIRECT && route <= RoutePolicy.OBFS) {
            prefs(context).edit().putInt(KEY_LAST_ROUTE, route).apply();
        }
    }

    static String getCustomBridges(Context context) {
        return prefs(context).getString(KEY_CUSTOM_BRIDGES, "");
    }

    static void setCustomBridges(Context context, String raw) {
        prefs(context).edit().putString(KEY_CUSTOM_BRIDGES, raw == null ? "" : raw.trim()).apply();
    }

    static List<String> parsedCustomBridges(Context context) {
        String raw = getCustomBridges(context);
        if (raw.isEmpty()) return Collections.emptyList();
        ArrayList<String> out = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) continue;
            if (trimmed.toLowerCase(Locale.US).startsWith("bridge ")) {
                trimmed = trimmed.substring(7).trim();
            }
            if (!trimmed.isEmpty()) out.add(trimmed);
        }
        return out;
    }

    static Set<String> getExcludedApps(Context context) {
        Set<String> saved = prefs(context).getStringSet(KEY_EXCLUDED_APPS, null);
        return saved == null ? new HashSet<>() : new HashSet<>(saved);
    }

    static void setExcludedApps(Context context, Set<String> packages) {
        prefs(context).edit().putStringSet(KEY_EXCLUDED_APPS,
                packages == null ? new HashSet<>() : new HashSet<>(packages)).apply();
    }
}
