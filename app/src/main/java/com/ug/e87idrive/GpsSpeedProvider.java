package com.ug.e87idrive;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class GpsSpeedProvider implements LocationListener {
    static final String PHONE_PROVIDER = "phone-gps";
    private static final long MAX_LOCATION_AGE_MS = 15_000L;
    private static final long MAX_SPEED_AGE_MS = 10_000L;
    private static final long MAX_INFERIOR_PROVIDER_HOLD_MS = 12_000L;
    /** Keep the user-confirmed phone GPS as the active map source; use the radio GPS as backup
     * only after several seconds without a fresh phone fix, preventing source ping-pong. */
    // Keep the bridge GPS as the active source for the whole freshness window. A 5 s
    // handover let the radio's coarse network fix replace a precise phone fix while the
    // road-limit lookup was still running, which cleared the sign moments after resolving it.
    private static final long PHONE_PRIMARY_HOLD_MS = MAX_LOCATION_AGE_MS;
    private static final long PHONE_FIX_MAX_AGE_FOR_HANDOVER_MS = 4_000L;
    /** Reject mock-location jumps and corrupted receiver values for this E87 dashboard. */
    static final double MAX_PLAUSIBLE_SPEED_KMH = 250d;
    static final String DEBUG_PREFERENCES = "ui";
    static final String KEY_LOG_COORDINATES = "debug_log_gps_coordinates";
    public interface Listener { void onLocation(Location location, Double kmh); }
    private final Context context;
    private final LocationManager lm;
    private final Listener listener;
    private Double kmh;
    private long timestamp, locationTimestamp;
    private long lastFixElapsedMs;
    private Location lastLocation;
    /** Last two GPS fixes used for a stable fallback speed. Network positions are never used. */
    private Location lastGpsSpeedLocation;
    private String lastGpsSpeedProvider = "";
    /** GPS anchor used only when the receiver publishes no usable course/bearing. */
    private Location lastGpsBearingLocation;
    private Float derivedBearing;
    private long derivedBearingAt;
    private String lastLoggedState = "";
    private long lastLoggedAt;
    private boolean started;
    private final DrivingRouteLogRecorder routeLogRecorder = new DrivingRouteLogRecorder();

    public GpsSpeedProvider(Context c, Listener l) {
        context=c; listener=l;
        lm=(LocationManager)c.getSystemService(Context.LOCATION_SERVICE);
    }

    public void start() {
        // MainActivity and VehicleDataRepository both depend on this provider.
        // Make start idempotent so Android does not receive duplicated GPS,
        // network and passive listeners after a resume/permission change.
        if (started) return;
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!fine && !coarse) {
            AppSessionLog.event("GPS", "Permiso de ubicación no concedido");
            return;
        }
        try {
            if (lm == null) {
                AppSessionLog.event("GPS", "LocationManager no disponible");
                return;
            }
            started = true;
            Location newest = null;
            ArrayList<String> enabled = new ArrayList<>();
            for (String provider : new String[]{LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                boolean available;
                try { available = lm.getAllProviders().contains(provider) && lm.isProviderEnabled(provider); }
                catch (Exception ignored) { available = false; }
                if (!available) continue;
                enabled.add(provider);
                // GPS is preferred for driving speed; network/passive make the fuel card useful
                // immediately while the receiver is acquiring a satellite fix.
                // Ask GNSS for up to 2 Hz. Hardware that only publishes 1 Hz keeps doing so;
                // SpeedLimitRepository throttles local map matching aggressively while parked.
                lm.requestLocationUpdates(provider, provider.equals(LocationManager.GPS_PROVIDER) ? 500 : 5000,
                        0, this);
                Location last = lm.getLastKnownLocation(provider);
                if (last != null && (newest == null || last.getTime() > newest.getTime())) newest = last;
                // API 30 on this head unit supports an active one-shot request. It complements
                // the listener after a cold start, where no cached location exists yet.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        lm.getCurrentLocation(provider, null, context.getMainExecutor(), location -> {
                            if (location != null) onLocationChanged(location);
                        });
                    } catch (Exception ignored) { }
                }
            }
            AppSessionLog.event("GPS", "Inicio · permiso=" + (fine ? "preciso" : "aproximado")
                    + " · proveedores activos=" + (enabled.isEmpty() ? "ninguno" : enabled));
            if (newest != null) onLocationChanged(newest);
        } catch(Exception error) {
            AppSessionLog.event("GPS", "Error al iniciar: " + error.getClass().getSimpleName());
        }
    }

    public void stop() {
        if (!started) return;
        started = false;
        try { lm.removeUpdates(this); } catch(Exception ignored) {}
    }
    public Double getKmh() { return freshSpeed(); }
    public Double getLastValue() { return freshSpeed(); }
    public long getLastTimestamp() { return timestamp; }
    public Location getLastLocation() {
        return lastLocation == null || !isFresh(lastFixElapsedMs, MAX_LOCATION_AGE_MS)
                ? null : new Location(lastLocation);
    }
    public long getLocationTimestamp() { return locationTimestamp; }

    static boolean coordinateLoggingEnabled(Context context) {
        return context != null && context.getSharedPreferences(DEBUG_PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(KEY_LOG_COORDINATES, false);
    }

    boolean isCoordinateLoggingEnabled() { return coordinateLoggingEnabled(context); }

    void setCoordinateLoggingEnabled(boolean enabled) {
        context.getSharedPreferences(DEBUG_PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_LOG_COORDINATES, enabled).apply();
        lastLoggedState = "";
        lastLoggedAt = 0L;
        AppSessionLog.event("GPS PRIVACIDAD", enabled
                ? "ACTIVADO por el usuario · el log incluirá coordenadas hasta desmarcar la opción"
                : "DESACTIVADO por el usuario · el log vuelve a omitir coordenadas");
        if (enabled && lastLocation != null) logLocationState(lastLocation, true);
    }

    public String diagnosticReport() {
        StringBuilder out = new StringBuilder(700);
        out.append("GPS ANDROID ESTÁNDAR · SOLO LECTURA\n");
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        out.append("permiso ubicación precisa=").append(fine).append('\n');
        out.append("permiso ubicación aproximada=").append(coarse).append('\n');
        out.append("escucha activa=").append(started).append('\n');
        if (lm == null) {
            out.append("LocationManager=no disponible\n");
            return out.toString();
        }
        try {
            List<String> providers = lm.getAllProviders();
            out.append("proveedores=").append(providers).append('\n');
            out.append("gps habilitado=").append(lm.isProviderEnabled(LocationManager.GPS_PROVIDER)).append('\n');
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                out.append("network habilitado=")
                        .append(lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)).append('\n');
            }
            if (providers.contains(LocationManager.PASSIVE_PROVIDER)) {
                out.append("pasivo habilitado=")
                        .append(lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)).append('\n');
            }
        } catch (Exception error) {
            out.append("estado proveedores no legible=").append(error.getClass().getSimpleName()).append('\n');
        }
        Location fix = lastLocation;
        if (fix == null) {
            out.append("última posición=(ninguna)\n");
        } else {
            long age = Math.max(0L, System.currentTimeMillis() - locationTimestamp);
            out.append("última posición: proveedor=").append(fix.getProvider())
                    .append(" · edad=").append(age).append(" ms")
                    .append(" · precisión=").append(fix.hasAccuracy()
                            ? String.format(Locale.ROOT, "%.1f m", fix.getAccuracy()) : "no publicada")
                    .append(" · velocidad=").append(fix.hasSpeed()
                            ? String.format(Locale.ROOT, "%.1f km/h", Math.max(0f, fix.getSpeed() * 3.6f))
                            : "no publicada").append('\n');
            if (isCoordinateLoggingEnabled()) {
                out.append("coordenadas DEBUG: lat=")
                        .append(String.format(Locale.ROOT, "%.6f", fix.getLatitude()))
                        .append(" · lon=")
                        .append(String.format(Locale.ROOT, "%.6f", fix.getLongitude())).append('\n');
            } else {
                out.append("coordenadas omitidas del diagnóstico por privacidad\n");
            }
        }
        return out.toString();
    }

    @Override public void onLocationChanged(Location l) {
        if (l == null || !Double.isFinite(l.getLatitude()) || !Double.isFinite(l.getLongitude())
                || l.getLatitude() == 0d && l.getLongitude() == 0d) return;
        long nowElapsed = SystemClock.elapsedRealtime();
        long candidateFixElapsed = fixElapsedRealtimeMs(l, nowElapsed);
        long ageMs = Math.max(0L, nowElapsed - candidateFixElapsed);
        if (ageMs > MAX_LOCATION_AGE_MS) {
            logRejectedLocation(l, "antigua " + ageMs + " ms");
            return;
        }
        if (!shouldAccept(l, candidateFixElapsed, nowElapsed)) {
            logRejectedLocation(l, "menos fiable que la posición activa");
            return;
        }
        Location speedSafe = new Location(l);
        boolean impossibleDirectSpeed = speedSafe.hasSpeed()
                && !isPlausibleSpeedKmh(speedSafe.getSpeed() * 3.6d);
        if (impossibleDirectSpeed) {
            speedSafe.removeSpeed();
            lastGpsSpeedLocation = null;
            lastGpsSpeedProvider = "";
            kmh = null;
            timestamp = 0L;
            logRejectedLocation(l, "velocidad GPS imposible "
                    + Math.round(l.getSpeed() * 3.6d) + " km/h");
        }
        Location accepted = withReliableBearing(speedSafe);
        lastLocation = new Location(accepted);
        lastFixElapsedMs = candidateFixElapsed;
        locationTimestamp = Math.max(0L, System.currentTimeMillis() - ageMs);
        if(accepted.hasSpeed()) {
            kmh=Math.max(0d,(double)accepted.getSpeed()*3.6);
            timestamp=locationTimestamp;
            lastGpsSpeedLocation = null;
            lastGpsSpeedProvider = "";
        } else if (LocationManager.GPS_PROVIDER.equals(accepted.getProvider())) {
            if (!LocationManager.GPS_PROVIDER.equals(lastGpsSpeedProvider)) {
                // A network-to-GPS handover is not a valid speed sample: the two positions may
                // come from different estimators and can be several hundred metres apart.
                lastGpsSpeedLocation = null;
            }
            Location speedPrevious = lastGpsSpeedLocation;
            lastGpsSpeedLocation = new Location(accepted);
            lastGpsSpeedProvider = LocationManager.GPS_PROVIDER;
            if (speedPrevious != null && accepted.getTime() > speedPrevious.getTime()) {
                long deltaMs = accepted.getTime() - speedPrevious.getTime();
                // GNSS on the radio commonly publishes at 2 Hz. A half-second pair is enough
                // for a fallback reading, while the accuracy threshold below still rejects
                // stationary jitter.
                if (deltaMs >= 500L && deltaMs <= 15_000L) {
                    double distance = speedPrevious.distanceTo(accepted);
                    double uncertainty = Math.max(3d, Math.max(
                            speedPrevious.hasAccuracy() ? speedPrevious.getAccuracy() : 0f,
                            accepted.hasAccuracy() ? accepted.getAccuracy() : 0f) * .35d);
                    double estimated = distance <= uncertainty ? 0d
                            : Math.max(0d, distance / (deltaMs / 1000d) * 3.6d);
                    if (isPlausibleSpeedKmh(estimated)) {
                        kmh = estimated;
                        timestamp = locationTimestamp;
                    } else {
                        kmh = null;
                        timestamp = 0L;
                        logRejectedLocation(accepted, "salto GPS incompatible con velocidad "
                                + Math.round(estimated) + " km/h");
                    }
                }
            }
        } else {
            lastGpsSpeedLocation = null;
            lastGpsSpeedProvider = "";
            if (PHONE_PROVIDER.equals(accepted.getProvider())) { kmh = null; timestamp = 0L; }
        }
        if (System.currentTimeMillis() - timestamp > MAX_SPEED_AGE_MS) kmh = null;
        routeLogRecorder.onLocation(accepted, freshSpeed(), locationTimestamp);
        long callbackStarted = SystemClock.elapsedRealtime();
        if(listener!=null) listener.onLocation(new Location(accepted), freshSpeed());
        AppSessionLog.sampledEvent("gps-delivery-cost", "GPS RENDIMIENTO",
                "antigüedad_fix_ms=" + ageMs + " · entrega_ms="
                        + (SystemClock.elapsedRealtime() - callbackStarted), 15_000L);
        logLocationState(accepted, false);
    }

    /**
     * Keep a trustworthy receiver course untouched. If Android reports no useful bearing,
     * derive it from two consecutive GPS fixes separated by more than their uncertainty.
     */
    private Location withReliableBearing(Location source) {
        Location result = new Location(source);
        if (!LocationManager.GPS_PROVIDER.equals(source.getProvider())) {
            lastGpsBearingLocation = null;
            derivedBearing = null;
            derivedBearingAt = 0L;
            return result;
        }
        boolean hasBearingAccuracy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && source.hasBearingAccuracy();
        float bearingAccuracy = hasBearingAccuracy ? source.getBearingAccuracyDegrees() : 0f;
        if (trustNativeBearing(source.hasBearing(), hasBearingAccuracy, bearingAccuracy)) {
            lastGpsBearingLocation = new Location(source);
            derivedBearing = source.getBearing();
            derivedBearingAt = SystemClock.elapsedRealtime();
            return result;
        }
        Location previous = lastGpsBearingLocation;
        lastGpsBearingLocation = new Location(source);
        long now = SystemClock.elapsedRealtime();
        if (previous != null && source.getTime() > previous.getTime()) {
            long deltaMs = source.getTime() - previous.getTime();
            float accuracy = Math.max(previous.hasAccuracy() ? previous.getAccuracy() : 0f,
                    source.hasAccuracy() ? source.getAccuracy() : 0f);
            float distance = previous.distanceTo(source);
            if (deltaMs >= 300L && deltaMs <= 15_000L
                    && distance >= Math.max(6f, accuracy * .70f)) {
                derivedBearing = previous.bearingTo(source);
                derivedBearingAt = now;
            }
        }
        if (derivedBearing != null && now - derivedBearingAt <= 8_000L) {
            result.setBearing(derivedBearing);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                result.setBearingAccuracyDegrees(15f);
            }
        } else {
            result.removeBearing();
        }
        return result;
    }

    static boolean trustNativeBearing(boolean hasBearing, boolean hasBearingAccuracy,
                                      float bearingAccuracyDegrees) {
        return hasBearing && (!hasBearingAccuracy || Float.isFinite(bearingAccuracyDegrees)
                && bearingAccuracyDegrees <= 20f);
    }

    static boolean isPlausibleSpeedKmh(double speedKmh) {
        return Double.isFinite(speedKmh) && speedKmh >= 0d
                && speedKmh <= MAX_PLAUSIBLE_SPEED_KMH;
    }

    private Double freshSpeed() {
        return kmh != null && timestamp > 0L
                && System.currentTimeMillis() - timestamp <= MAX_SPEED_AGE_MS ? kmh : null;
    }

    private boolean shouldAccept(Location candidate, long candidateFixElapsed, long nowElapsed) {
        if (lastLocation == null || !isFresh(lastFixElapsedMs, MAX_LOCATION_AGE_MS)) return true;
        long deltaMs = candidateFixElapsed - lastFixElapsedMs;
        boolean currentPhone = PHONE_PROVIDER.equals(lastLocation.getProvider());
        boolean candidatePhone = PHONE_PROVIDER.equals(candidate.getProvider());
        if (candidatePhone) {
            // The Bridge validates phone fixes before calling this method. Permit the initial
            // handover even if the radio's monotonic timestamp is slightly newer; the phone
            // packet is still fresh and is the preferred position source while connected.
            if (nowElapsed - candidateFixElapsed > PHONE_FIX_MAX_AGE_FOR_HANDOVER_MS) return false;
            return !currentPhone || deltaMs > 0L
                    || candidate.getTime() > lastLocation.getTime();
        }
        if (currentPhone && nowElapsed - lastFixElapsedMs < PHONE_PRIMARY_HOLD_MS) {
            return false;
        }
        if (deltaMs < -1_000L) return false;
        // Some Android location implementations (and the standard emulator) reuse the same
        // elapsedRealtime value for injected fixes. A newer wall-clock fix from the very same
        // provider is still valid when its coordinates really changed. Network-to-GPS handover
        // remains governed by the stricter provider/accuracy policy below.
        if (deltaMs <= 0L && safeEquals(candidate.getProvider(), lastLocation.getProvider())
                && candidate.getTime() > lastLocation.getTime()
                && (candidate.getLatitude() != lastLocation.getLatitude()
                || candidate.getLongitude() != lastLocation.getLongitude())) return true;
        float candidateAccuracy = candidate.hasAccuracy() ? candidate.getAccuracy() : Float.MAX_VALUE;
        float currentAccuracy = lastLocation.hasAccuracy() ? lastLocation.getAccuracy() : Float.MAX_VALUE;
        boolean currentGps = LocationManager.GPS_PROVIDER.equals(lastLocation.getProvider());
        boolean candidateGps = LocationManager.GPS_PROVIDER.equals(candidate.getProvider());
        return preferCandidate(deltaMs, currentGps, candidateGps, currentAccuracy,
                candidateAccuracy, nowElapsed - lastFixElapsedMs);
    }

    /** Genuine phone fix in the app's own pipeline, never injected into Android's providers. */
    void acceptPhoneLocation(org.json.JSONObject data) {
        double lat = data.optDouble("latitude", Double.NaN);
        double lon = data.optDouble("longitude", Double.NaN);
        double accuracy = data.optDouble("accuracyM", Double.NaN);
        long age = data.optLong("ageMs", -1L);
        if (!Double.isFinite(lat) || Math.abs(lat) > 90d || !Double.isFinite(lon)
                || Math.abs(lon) > 180d || !Double.isFinite(accuracy) || accuracy < 0d
                || accuracy > 40d || age < 0L || age > 3_000L) return;
        // Phone/radio monotonic clocks have unrelated origins. Rebase the reported age to
        // this radio, with a conservative allowance for the bounded local HTTP transfer.
        long radioAge = age + 1_000L;
        Location fix = new Location(PHONE_PROVIDER);
        fix.setLatitude(lat); fix.setLongitude(lon); fix.setAccuracy((float) accuracy);
        fix.setTime(System.currentTimeMillis() - radioAge);
        fix.setElapsedRealtimeNanos(Math.max(1L, SystemClock.elapsedRealtime() - radioAge) * 1_000_000L);
        double speed = data.optDouble("speedMps", Double.NaN);
        if (Double.isFinite(speed) && isPlausibleSpeedKmh(speed * 3.6d)) fix.setSpeed((float) speed);
        double bearing = data.optDouble("bearing", Double.NaN);
        if (Double.isFinite(bearing) && bearing >= 0d && bearing < 360d) fix.setBearing((float) bearing);
        onLocationChanged(fix);
        AppSessionLog.sampledEvent("phone-gps-receive", "GPS TELÉFONO",
                "Paquete recibido · precisión_m=" + Math.round(accuracy)
                        + " · seleccionado=" + (lastLocation != null
                        && PHONE_PROVIDER.equals(lastLocation.getProvider())), 10_000L);
    }

    private static boolean safeEquals(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    static boolean preferCandidate(long deltaMs, boolean currentGps, boolean candidateGps,
                                   float currentAccuracy, float candidateAccuracy,
                                   long currentAgeMs) {
        if (deltaMs < -1_000L) return false;
        if (currentGps && !candidateGps && currentAgeMs < MAX_INFERIOR_PROVIDER_HOLD_MS
                && candidateAccuracy >= currentAccuracy) return false;
        return deltaMs > 0L || candidateAccuracy < currentAccuracy;
    }

    private static boolean isFresh(long fixElapsedMs, long maxAgeMs) {
        return fixElapsedMs > 0L && SystemClock.elapsedRealtime() - fixElapsedMs <= maxAgeMs;
    }

    private static long fixElapsedRealtimeMs(Location location, long nowElapsed) {
        long fixElapsed = location.getElapsedRealtimeNanos() / 1_000_000L;
        if (fixElapsed > 0L && fixElapsed <= nowElapsed + 1_000L) return fixElapsed;
        long wallAge = location.getTime() <= 0L ? 0L
                : Math.max(0L, System.currentTimeMillis() - location.getTime());
        return Math.max(1L, nowElapsed - wallAge);
    }

    private void logRejectedLocation(Location location, String reason) {
        long now = System.currentTimeMillis();
        if (now - lastLoggedAt < 5_000L) return;
        lastLoggedAt = now;
        AppSessionLog.event("GPS", "Posición descartada · proveedor=" + location.getProvider()
                + " · motivo=" + reason);
    }

    private void logLocationState(Location l, boolean force) {
        String logState = "proveedor=" + l.getProvider() + " · precisión="
                + (l.hasAccuracy() ? Math.round(l.getAccuracy()) + "m" : "no publicada")
                + " · velocidad=" + (kmh == null ? "no publicada"
                : Math.round(kmh) + " km/h")
                + (l.hasSpeed() ? " (directa)" : " (estimada/ausente)")
                + (isCoordinateLoggingEnabled()
                ? String.format(Locale.ROOT, " · lat=%.6f · lon=%.6f",
                        l.getLatitude(), l.getLongitude()) : "");
        long now = System.currentTimeMillis();
        if (!logState.equals(lastLoggedState) && (force || now - lastLoggedAt >= 5_000L)) {
            lastLoggedState = logState;
            lastLoggedAt = now;
            AppSessionLog.event("GPS", logState);
        }
    }
    @Override public void onStatusChanged(String p,int s,Bundle e) {
        AppSessionLog.event("GPS", "Estado proveedor=" + p + " · código=" + s);
    }
    @Override public void onProviderEnabled(String p) {
        AppSessionLog.event("GPS", "Proveedor habilitado=" + p);
    }
    @Override public void onProviderDisabled(String p) {
        AppSessionLog.event("GPS", "Proveedor deshabilitado=" + p);
    }
}
