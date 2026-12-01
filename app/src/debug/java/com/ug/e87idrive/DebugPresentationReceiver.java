package com.ug.e87idrive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.location.provider.ProviderProperties;
import android.os.SystemClock;

/**
 * Debug-build-only helper for reproducible documentation screenshots. It never ships in a
 * release APK and it does not feed, alter or emulate CAN, MCU, PDC or OEM services.
 */
public final class DebugPresentationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || (context.getApplicationInfo().flags
                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        boolean active = intent.getBooleanExtra("active", false);
        context.getSharedPreferences("ui", Context.MODE_PRIVATE).edit()
                .putBoolean("debug_presentation_active", active)
                .apply();
        if (!intent.hasExtra("latitude") || !intent.hasExtra("longitude")) return;
        injectGpsFix(context, intent);
    }

    /** Injects a complete GPS fix only into the debug emulator after adb grants mock-location. */
    @SuppressWarnings("deprecation")
    private static void injectGpsFix(Context context, Intent intent) {
        try {
            LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (manager == null) return;
            try {
                addGpsTestProvider(manager);
            } catch (IllegalArgumentException ignored) {
                // The test provider is already installed by a prior playback fix.
            }
            manager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true);
            Location fix = new Location(LocationManager.GPS_PROVIDER);
            fix.setLatitude(numberExtra(intent, "latitude", 0d));
            fix.setLongitude(numberExtra(intent, "longitude", 0d));
            // Beat a more precise emulator/network fix so the app's normal provider-quality
            // filter accepts route replay points after a prior simulated stop.
            fix.setAccuracy((float) numberExtra(intent, "accuracy", 1d));
            fix.setSpeed((float) (numberExtra(intent, "speed_kmh", 0d) / 3.6d));
            fix.setBearing((float) numberExtra(intent, "bearing", 0d));
            fix.setTime(System.currentTimeMillis());
            // Leave a small margin for emulator/provider clock rounding during validation.
            fix.setElapsedRealtimeNanos(Math.max(1L,SystemClock.elapsedRealtimeNanos()-100_000_000L));
            manager.setTestProviderLocation(LocationManager.GPS_PROVIDER, fix);
        } catch (SecurityException ignored) {
            android.util.Log.e("DebugPresentation", "Mock location no autorizado; selecciona "
                    + "BMW iDrive debug en las opciones de ubicación simulada", ignored);
        } catch (IllegalArgumentException rejectedFix) {
            android.util.Log.w("DebugPresentation", "Mock GPS fix rejected", rejectedFix);
        }
    }

    private static double numberExtra(Intent intent, String key, double fallback) {
        android.os.Bundle extras = intent.getExtras();
        if (extras == null) return fallback;
        Object value = extras.get(key);
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    /**
     * ProviderProperties values are compile-time ints. Android's legacy test-provider method
     * accepts the same integer contract on API 30, so the constants are inlined and no API-31
     * class is resolved by a radio running API 30.
     */
    @android.annotation.SuppressLint("NewApi")
    private static void addGpsTestProvider(LocationManager manager) {
        manager.addTestProvider(LocationManager.GPS_PROVIDER,
                false, false, false, false, true, true, true,
                ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE);
    }
}
