package com.ug.e87idrive;

import android.location.Location;

/** Resolves one road limit using the same source priority for every dashboard widget. */
final class SpeedResolutionCoordinator {
    private final SpeedLimitRepository speedLimits;
    private final DgtSpeedRepository dgtSpeeds;
    private final TomTomRoadDataRepository tomTomRoadData;
    private String observedRoadId;
    private int observedRoadFixes;
    private long lastObservedFixToken = Long.MIN_VALUE;

    SpeedResolutionCoordinator(SpeedLimitRepository speedLimits, DgtSpeedRepository dgtSpeeds) {
        this(speedLimits, dgtSpeeds, null);
    }

    SpeedResolutionCoordinator(SpeedLimitRepository speedLimits, DgtSpeedRepository dgtSpeeds,
                               TomTomRoadDataRepository tomTomRoadData) {
        this.speedLimits = speedLimits;
        this.dgtSpeeds = dgtSpeeds;
        this.tomTomRoadData = tomTomRoadData;
    }

    Result resolve(Location location) {
        if (speedLimits == null) return new Result(null, false, false,
                "REPOSITORIO_LOCAL_NO_DISPONIBLE");
        SpeedLimitRepository.Match osm = speedLimits.lookup(location);
        // The local matcher runs off the UI thread.  During the short interval between a GPS
        // callback and the worker publication, lookup() may legitimately return null even
        // though the worker has already matched the same nearby road.  Reuse that precise,
        // recent match so the enlarged driving sign reflects the route continuously.
        if (osm == null) osm = speedLimits.recentCachedMatch(location);
        long fixToken = fixToken(location);
        boolean newFix = fixToken != lastObservedFixToken;
        if (newFix) lastObservedFixToken = fixToken;
        if (osm == null || osm.osmId == null || osm.osmId.isEmpty()) {
            observedRoadId = null;
            observedRoadFixes = 0;
        } else if (newFix && osm.osmId.equals(observedRoadId)) {
            observedRoadFixes = Math.min(3, observedRoadFixes + 1);
        } else if (newFix) {
            observedRoadId = osm.osmId;
            observedRoadFixes = 1;
        }
        // An explicit OSM maxspeed has already passed the repository's two-fix confirmation.
        // DGT can therefore refine it immediately; a DGT point on an advisory-only road waits
        // for the same road to be seen twice before becoming a legal displayed limit.
        boolean roadConfirmed = osm != null && (osm.exact || observedRoadFixes >= 2);
        String fallbackReason = osm == null ? "SIN_COINCIDENCIA_LOCAL"
                : roadConfirmed ? "VÍA_LOCAL_CONFIRMADA_SIN_FUENTE_DE_LÍMITE"
                : "VÍA_LOCAL_AÚN_NO_CONFIRMADA";
        if (dgtSpeeds != null) {
            DgtSpeedRepository.Match dgt = roadConfirmed ? dgtSpeeds.lookup(location, osm) : null;
            if (dgt != null) return new Result(dgt.asSpeedMatch(osm), true, false,
                    "DGT_EN_VÍA_CONFIRMADA");
        }
        // Ask/use TomTom for a road where no exact local limit is known, including when
        // the offline road layer has no matching segment at all. A confident TomTom snap
        // is itself a road match; requiring an OSM id here made it unusable precisely on
        // the gaps it is meant to fill.
        SpeedLimitRepository.Match tomTom = tomTomRoadData == null
                ? null : tomTomRoadData.speedMatch(location, osm);
        if (osm != null && osm.exact) {
            if (tomTom != null && sameRoad(osm, tomTom)) {
                if (osm.limitKmh != tomTom.limitKmh) {
                    AppSessionLog.sampledEvent("tomtom-limit-conflict-" + roadKey(osm),
                            "CONFLICTO DE LÍMITE", "OSM " + osm.limitKmh + " km/h · TomTom "
                                    + tomTom.limitKmh + " km/h · " + roadKey(osm)
                                    + " · se usa TomTom con confianza alta",
                            30L * 60L * 1_000L);
                    return new Result(tomTom, false, true,
                            "CONFLICTO_OSM_TOMTOM_MISMA_VÍA_TOMTOM_ALTA_CONFIANZA");
                }
            }
            // A connected TomTom sign value may correct stale/directionally wrong OSM only
            // when its snapped road identity matches. Otherwise keep the exact local value.
            return new Result(osm, false, false, tomTom == null
                    ? "OSM_EXACTO_TOMTOM_NO_COINCIDE_EN_VÍA"
                    : "OSM_EXACTO_COINCIDE_CON_TOMTOM");
        }
        if (tomTom != null) {
            return new Result(tomTom, false, true, "TOMTOM_VÍA_Y_LÍMITE_CONFIRMADOS");
        }
        return new Result(osm, false, false, fallbackReason);
    }

    private static boolean sameRoad(SpeedLimitRepository.Match osm,
                                    SpeedLimitRepository.Match tomTom) {
        String osmRef = normalizeRoad(osm.roadRef);
        String tomTomRef = normalizeRoad(tomTom.roadRef);
        if (!osmRef.isEmpty() && !tomTomRef.isEmpty()) return osmRef.equals(tomTomRef);
        String osmName = normalizeRoad(osm.roadName);
        String tomTomName = normalizeRoad(tomTom.roadName);
        return !osmName.isEmpty() && osmName.equals(tomTomName);
    }

    private static String roadKey(SpeedLimitRepository.Match match) {
        String ref = normalizeRoad(match == null ? "" : match.roadRef);
        return ref.isEmpty() ? normalizeRoad(match == null ? "" : match.roadName) : ref;
    }

    private static String normalizeRoad(String road) {
        if (road == null) return "";
        String value = road.trim().toUpperCase(java.util.Locale.ROOT);
        return value.replaceAll("[^A-Z0-9]", "");
    }

    private static long fixToken(Location location) {
        if (location == null) return Long.MIN_VALUE;
        long elapsed = location.getElapsedRealtimeNanos();
        return elapsed > 0L ? elapsed : location.getTime();
    }

    static final class Result {
        final SpeedLimitRepository.Match match;
        final boolean dgt;
        final boolean tomTom;
        final String reason;

        Result(SpeedLimitRepository.Match match, boolean dgt) {
            this(match, dgt, false, "");
        }

        Result(SpeedLimitRepository.Match match, boolean dgt, boolean tomTom) {
            this(match, dgt, tomTom, "");
        }

        Result(SpeedLimitRepository.Match match, boolean dgt, boolean tomTom, String reason) {
            this.match = match;
            this.dgt = dgt;
            this.tomTom = tomTom;
            this.reason = reason == null ? "" : reason;
        }
    }
}
