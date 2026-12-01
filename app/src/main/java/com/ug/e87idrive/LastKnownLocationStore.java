package com.ug.e87idrive;

import android.content.Context;
import android.location.Location;

/** Private last fix used only to choose regional online updates after the UI process is gone. */
final class LastKnownLocationStore {
    private static final String PREFS = "e87_last_location";
    private static final String KEY_FIX_TIME = "fix_time";
    private static final long MAX_FIX_AGE_MS = 20L * 60L * 1_000L;
    private LastKnownLocationStore() { }

    static void save(Context context, Location location) {
        if (location == null || !Double.isFinite(location.getLatitude())
                || !Double.isFinite(location.getLongitude())) return;
        long fixTime = location.getTime();
        if (!isFreshFix(location)) return;
        android.content.SharedPreferences.Editor editor = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("lat", Double.doubleToRawLongBits(location.getLatitude()))
                .putLong("lon", Double.doubleToRawLongBits(location.getLongitude()))
                .putLong(KEY_FIX_TIME, fixTime);
        if (location.hasAccuracy() && Float.isFinite(location.getAccuracy())) {
            editor.putFloat("accuracy", location.getAccuracy());
        } else {
            editor.remove("accuracy");
        }
        editor.apply();
    }

    static boolean isFreshFix(Location location) {
        if (location == null || location.getTime() <= 0L) return false;
        long age = System.currentTimeMillis() - location.getTime();
        return age >= -2L * 60L * 1_000L && age <= MAX_FIX_AGE_MS;
    }

    static Location read(Context context) {
        android.content.SharedPreferences preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!preferences.contains("lat") || !preferences.contains("lon")) return null;
        long now = System.currentTimeMillis();
        // Old installations stored the write time instead of the GPS fix time. Discard those
        // entries once so a stale coordinate cannot masquerade as the car's current region.
        long fixTime = preferences.getLong(KEY_FIX_TIME, 0L);
        if (fixTime <= 0L || fixTime > now + 2L * 60L * 1_000L
                || now - fixTime > MAX_FIX_AGE_MS) {
            preferences.edit().remove("lat").remove("lon").remove("time")
                    .remove(KEY_FIX_TIME).remove("accuracy").apply();
            return null;
        }
        Location location = new Location("persisted-update-location");
        location.setLatitude(Double.longBitsToDouble(preferences.getLong("lat", 0L)));
        location.setLongitude(Double.longBitsToDouble(preferences.getLong("lon", 0L)));
        location.setTime(fixTime);
        if (preferences.contains("accuracy")) {
            location.setAccuracy(preferences.getFloat("accuracy", 0f));
        }
        location.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());
        return location;
    }
}
