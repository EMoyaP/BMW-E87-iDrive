package com.ug.e87idrive;

import android.location.Location;
import java.util.List;

/** Chooses the nearest station inside the fixed driving radius. */
final class DrivingFuelStationPolicy {
    static final double DRIVING_RADIUS_KM = 7d;
    private static final double CLOSE_VISIBLE_KM = 1.25d;
    private static final float FORWARD_SECTOR_DEGREES = 85f;

    private DrivingFuelStationPolicy() { }

    static FuelStationProvider.Station select(Location location,
                                               List<FuelStationProvider.Station> stations) {
        if (location == null) return null;
        Float bearing = location.hasBearing() && Float.isFinite(location.getBearing())
                ? location.getBearing() : null;
        return select(location.getLatitude(), location.getLongitude(), bearing, stations);
    }

    static FuelStationProvider.Station select(double latitude, double longitude, Float bearing,
                                               List<FuelStationProvider.Station> stations) {
        if (stations == null || stations.isEmpty()) return null;
        if (bearing == null || !Float.isFinite(bearing)) return select(stations);
        FuelStationProvider.Station nearestVisible = null;
        FuelStationProvider.Station nearestAny = null;
        for (FuelStationProvider.Station station : stations) {
            if (!eligible(station)) continue;
            if (nearestAny == null || nearer(station, nearestAny)) nearestAny = station;
            float stationBearing = bearingDegrees(latitude, longitude,
                    station.latitude, station.longitude);
            boolean ahead = angularDifference(bearing, stationBearing)
                    <= FORWARD_SECTOR_DEGREES;
            boolean nearby = station.distanceKm <= CLOSE_VISIBLE_KM;
            if ((ahead || nearby)
                    && (nearestVisible == null || nearer(station, nearestVisible))) {
                nearestVisible = station;
            }
        }
        // Prefer a station ahead or close enough to be immediately relevant. If none qualifies,
        // retain the nearest available station so the card does not disappear on winding roads.
        return nearestVisible != null ? nearestVisible : nearestAny;
    }

    static FuelStationProvider.Station select(List<FuelStationProvider.Station> stations) {
        if (stations == null || stations.isEmpty()) return null;
        FuelStationProvider.Station selected = null;
        for (FuelStationProvider.Station station : stations) {
            if (!eligible(station)) continue;
            if (selected == null || nearer(station, selected)) selected = station;
        }
        return selected;
    }

    private static boolean eligible(FuelStationProvider.Station station) {
        return station != null && Double.isFinite(station.distanceKm)
                && station.distanceKm >= 0d && station.distanceKm <= DRIVING_RADIUS_KM
                && Double.isFinite(station.latitude) && station.latitude >= -90d
                && station.latitude <= 90d && Double.isFinite(station.longitude)
                && station.longitude >= -180d && station.longitude <= 180d;
    }

    private static boolean nearer(FuelStationProvider.Station candidate,
                                  FuelStationProvider.Station current) {
        return candidate.distanceKm < current.distanceKm
                || (candidate.distanceKm == current.distanceKm && candidate.price < current.price);
    }

    static float angularDifference(float first, float second) {
        float difference = Math.abs(normalize(first) - normalize(second));
        return difference > 180f ? 360f - difference : difference;
    }

    /** Great-circle initial bearing, kept free of Android Location so this policy can be
     * exercised on the JVM and does not allocate two Location objects per station. */
    static float bearingDegrees(double fromLatitude, double fromLongitude,
                                double toLatitude, double toLongitude) {
        double lat1 = Math.toRadians(fromLatitude);
        double lat2 = Math.toRadians(toLatitude);
        double deltaLongitude = Math.toRadians(toLongitude - fromLongitude);
        double y = Math.sin(deltaLongitude) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2)
                - Math.sin(lat1) * Math.cos(lat2) * Math.cos(deltaLongitude);
        double bearing = Math.toDegrees(Math.atan2(y, x));
        return (float) ((bearing + 360d) % 360d);
    }

    private static float normalize(float value) {
        float normalized = value % 360f;
        return normalized < 0f ? normalized + 360f : normalized;
    }
}
