package com.ug.e87idrive;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

/**
 * Offline alert cache for DGT fixed and average-speed cameras.
 *
 * The app deliberately never imports, displays or infers mobile controls. The official DATEX II
 * publication is downloaded only on an explicit/once-per-day refresh. The national feed is
 * retained locally; province is a lookup/presentation concern, never a download restriction.
 */
final class RadarRepository {
    interface ProvinceResolver { String resolve(); }
    private static final String TAG = "RADARES DGT";
    private static final String DGT_ENDPOINT =
            "https://nap.dgt.es/datex2/dgt/PredefinedLocationsPublication/radares/content.xml";
    private static final String SOURCE_DGT = "DGT";
    private static final String SOURCE_LUFOP = "LUFOP";
    private static final String SOURCE_OSM = "OSM";
    private static final int BUNDLED_DGT_SEED_VERSION = 2;
    private static final String[] OSM_SEED_PROVINCES={"ALICANTE","MURCIA","VALENCIA","ALBACETE","ALMERIA"};

    static void replaceOsm(Context context, String province, ArrayList<OsmRadarData.Camera> cameras, long now) {
        ArrayList<RawRecord> rows = new ArrayList<>();
        for (OsmRadarData.Camera camera : cameras) {
            RawRecord row = new RawRecord(camera.id, "FIJO", camera.road, camera.direction,
                    camera.point, province, SOURCE_OSM);
            row.osmMetadata = camera.metadata;
            rows.add(row);
        }
        try (Database db = new Database(context)) { db.replaceOsmProvince(province, rows, now); }
    }

    /** Replaces the static Git radar layers only after every province and the Lufop file parse. */
    boolean installGitRadarBundle(Map<String, java.io.File> osmFiles,
                                  java.io.File lufopFile, int expectedLufopRecords,
                                  java.io.File dgtFile, long generatedAt) {
        if (osmFiles == null || osmFiles.size() != OSM_SEED_PROVINCES.length
                || lufopFile == null || !lufopFile.isFile()
                || dgtFile == null || !dgtFile.isFile()) return false;
        try {
            Map<String, ArrayList<RawRecord>> osmRows = new HashMap<>();
            int expectedOsmRows = 0;
            for (String province : OSM_SEED_PROVINCES) {
                java.io.File file = osmFiles.get(province);
                if (file == null || !file.isFile()) throw new IOException("Falta radar OSM " + province);
                org.json.JSONObject document;
                try (InputStream raw = new java.io.FileInputStream(file);
                     InputStream gzip = new GZIPInputStream(new BufferedInputStream(raw))) {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = gzip.read(buffer)) != -1) bytes.write(buffer, 0, count);
                    document = new org.json.JSONObject(bytes.toString("UTF-8"));
                }
                ArrayList<OsmRadarData.Camera> cameras = OsmRadarData.parse(document);
                if (cameras.isEmpty()) throw new IOException("Capa OSM vacía " + province);
                ArrayList<RawRecord> records = new ArrayList<>();
                for (OsmRadarData.Camera camera : cameras) {
                    RawRecord row = new RawRecord(camera.id, "FIJO", camera.road,
                            camera.direction, camera.point, province, SOURCE_OSM);
                    row.osmMetadata = camera.metadata;
                    records.add(row);
                }
                expectedOsmRows += records.size();
                osmRows.put(province, records);
            }
            ArrayList<RawRecord> lufopRecords;
            try (InputStream raw = new java.io.FileInputStream(lufopFile);
                 InputStream gzip = new GZIPInputStream(new BufferedInputStream(raw))) {
                lufopRecords = parseLufop(gzip);
            }
            if (lufopRecords.size() < 500 || lufopRecords.size() != expectedLufopRecords) {
                throw new IOException("Recuento Lufop distinto: " + lufopRecords.size()
                        + "/" + expectedLufopRecords);
            }
            ArrayList<RawRecord> dgtRecords;
            try (InputStream input = new BufferedInputStream(new java.io.FileInputStream(dgtFile))) {
                dgtRecords = parseDgt(input, "TODAS");
            }
            if (dgtRecords.isEmpty()) throw new IOException("Semilla DGT de radares vacía");
            int count = database.replaceGitRadarSources(osmRows, lufopRecords, dgtRecords,
                    expectedOsmRows + lufopRecords.size() + dgtRecords.size(),
                    generatedAt > 0L ? generatedAt : System.currentTimeMillis());
            preferences.edit().putString("supplemental_seed_revision",
                    SUPPLEMENTAL_SEED_REVISION)
                    .putInt("bundled_seed_version", BUNDLED_DGT_SEED_VERSION).apply();
            AppSessionLog.event("DATOS GIT", "Capas OSM y Lufop sustituidas · "
                    + (count - lufopRecords.size()) + " OSM · " + lufopRecords.size() + " Lufop");
            return true;
        } catch (Exception error) {
            AppSessionLog.event("DATOS GIT", "Capas de radares rechazadas; se conserva la base previa · "
                    + error.getMessage());
            return false;
        }
    }
    /** Versioned so an upgrade replaces any legacy downloaded supplemental cache with the APK seed. */
    private static final String SUPPLEMENTAL_SEED_REVISION = "20260920-asc-fixed-1219-bb1e34bf";
    private static final long REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L;
    private static final long RETRY_INTERVAL_MS = 30L * 60L * 1_000L;
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_LOOKUP_METERS = 2_300;
    private static final float MAX_GPS_ACCURACY_METERS = 35f;
    private static final long TRAJECTORY_WINDOW_MS = 25_000L;
    private static final double HEADING_TOLERANCE_DEGREES = 55d;
    private static final double DIRECTION_REVERSE_TOLERANCE_DEGREES = 55d;
    /** First fixed/section-camera dashboard and voice warning. The reminder is owned by
     * {@link RadarSpeechAnnouncer} at 300 m. */
    private static final int FIRST_WARNING_DISTANCE_METERS = 600;
    /**
     * The DGT point is a reference position, not a surveyed vehicle-facing cabinet location.
     * Keep a small post-passage driving margin for every fixed camera: after a confirmed
     * approach, the dashboard remains visible for 100 m after crossing the published point.
     * The displayed distance remains the DGT distance; a global coordinate shift would make
     * accurately georeferenced cameras wrong. The margin is deliberately not used for section
     * cameras, whose reference geometry has a different meaning.
     */
    private static final double FIXED_CAMERA_POSITION_TOLERANCE_METERS = 100d;
    /** DGT wins over a supplemental record that likely describes the same installation. */
    private static final double DGT_SUPPLEMENTAL_SAME_CAMERA_METERS = 120d;

    private final Context context;
    private final ConnectivityManager connectivity;
    private final SharedPreferences preferences;
    private final Database database;
    private final ProvinceResolver provinceResolver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean active;
    private volatile boolean updateRunning;
    private volatile long lastAutomaticAttempt;
    private volatile Location lastLocation;
    private volatile String lastResult = "Base local de Alicante pendiente";
    private volatile String seedStatus = "Pendiente";
    private volatile String supplementalSeedStatus = "Pendiente";
    private String trackedId;
    private double trackedDistance = Double.NaN;
    private String suppressedId;
    private double suppressedDistance = Double.NaN;
    /** Keep a short observation for every nearby camera, not only the closest one. */
    private final Map<String, CandidateObservation> candidateObservations = new HashMap<>();
    /** Camera whose ±100 m passage window was entered while trajectory was confirmed. */
    private String fixedCameraPassageId;
    private boolean networkCallbackRegistered;

    private final ConnectivityManager.NetworkCallback networkCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { autoRefreshIfNeeded(); }
                @Override public void onCapabilitiesChanged(Network network,
                                                            NetworkCapabilities capabilities) {
                    if (isValidated(network)) autoRefreshIfNeeded();
                }
            };

    RadarRepository(Context context, ProvinceResolver provinceResolver) {
        this.context = context.getApplicationContext();
        this.provinceResolver = provinceResolver;
        connectivity = (ConnectivityManager) this.context.getSystemService(Context.CONNECTIVITY_SERVICE);
        preferences = this.context.getSharedPreferences("dgt_radar_updates", Context.MODE_PRIVATE);
        database = new Database(this.context);
        new Thread(this::seedOsmFromAssets,"e87-osm-radar-seed").start();
        seedFromAssetsAsync();
    }

    private void seedOsmFromAssets(){
        long bundledAt=bundledOsmTimestamp();int imported=0;
        for(String province:OSM_SEED_PROVINCES){
            String code=province.toLowerCase(Locale.ROOT);
            try{
                if(bundledAt>0L&&database.latestBySourceProvince(SOURCE_OSM,province)>bundledAt)continue;
                try(InputStream raw=context.getAssets().open("e87_osm_radars_"+code+"_seed.jsonz");
                    InputStream input=new GZIPInputStream(new BufferedInputStream(raw))){
                    java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                    byte[] buffer=new byte[8192];int n;while((n=input.read(buffer))!=-1)out.write(buffer,0,n);
                    ArrayList<OsmRadarData.Camera> cameras=OsmRadarData.parse(
                            new org.json.JSONObject(out.toString("UTF-8")));
                    replaceOsm(context,province,cameras,bundledAt>0L?bundledAt:System.currentTimeMillis());
                    imported+=cameras.size();
                }
            }catch(java.io.FileNotFoundException missing){
                if(!"ALICANTE".equals(province))continue;
                try(InputStream input=context.getAssets().open("e87_osm_radars_alicante.json")){
                    java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
                    while((n=input.read(buffer))!=-1)out.write(buffer,0,n);
                    ArrayList<OsmRadarData.Camera> cameras=OsmRadarData.parse(new org.json.JSONObject(out.toString("UTF-8")));
                    replaceOsm(context,province,cameras,System.currentTimeMillis());imported+=cameras.size();
                }catch(Exception error){AppSessionLog.event("RADARES OSM","Semilla Alicante no disponible");}
            }catch(Exception error){AppSessionLog.event("RADARES OSM","Semilla "+province+" · "+error.getClass().getSimpleName());}
        }
        if(imported>0)AppSessionLog.event("RADARES OSM",imported+" cámaras provinciales verificadas");
    }

    private long bundledOsmTimestamp(){
        try(InputStream input=context.getAssets().open("e87_data_bundle_manifest.json")){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;
            while((n=input.read(buffer))!=-1)out.write(buffer,0,n);
            String version=new org.json.JSONObject(out.toString("UTF-8")).optString("bundle_version","");
            SimpleDateFormat format=new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));Date parsed=format.parse(version);
            return parsed==null?0L:parsed.getTime();
        }catch(Exception ignored){return 0L;}
    }

    void start(Location location) {
        active = true;
        if (location != null) lastLocation = new Location(location);
        registerNetworkCallback();
        autoRefreshIfNeeded();
    }

    void stop() {
        active = false;
        unregisterNetworkCallback();
    }

    void close() {
        stop();
        database.close();
    }

    void onLocation(Location location) {
        if (location == null) return;
        lastLocation = new Location(location);
        autoRefreshIfNeeded();
    }

    /** Returns nearby locally stored cameras for the visual offline map only. Alert direction,
     * trajectory and voice rules remain in {@link #alert(Location, Double)}. */
    ArrayList<OfflineRoadMapView.Radar> nearbyMapRadars(Location location) {
        if (location == null) return new ArrayList<>();
        return database.mapRadars(location, 1_150, 32);
    }

    /**
     * Returns a local warning only when proximity is corroborated by the current heading or a
     * short sequence of GPS fixes getting closer. A DGT camera point alone does not identify a
     * carriageway, so geographic proximity without trajectory evidence is deliberately omitted.
     */
    Alert alert(Location location, Double speedKmh) {
        if (location == null || (location.hasAccuracy() && location.getAccuracy() > MAX_GPS_ACCURACY_METERS)) {
            clearTracking();
            return null;
        }
        int alertDistance = alertDistanceMeters(speedKmh);
        ArrayList<Record> candidates = database.nearby(location, alertDistance);
        if (candidates.isEmpty()) {
            clearTracking();
            return null;
        }
        double tolerance = Math.max(14d, location.hasAccuracy() ? location.getAccuracy() : 14d);
        Record record = selectApproachingCandidate(location, candidates, speedKmh, tolerance);
        DirectionEvidence evidence = directionEvidence(location, record, speedKmh, tolerance);
        // Remember all local candidates. On a parallel road the nearest camera may be behind us;
        // the next fix must still be able to confirm another, valid camera ahead.
        rememberCandidates(location, candidates);
        if (evidence.wrongDirection) {
            trackedId = null;
            trackedDistance = Double.NaN;
            AppSessionLog.sampledEvent("radar-opposite-" + record.id, TAG,
                    "Candidato descartado por sentido contrario · " + record.road + " · "
                            + evidence.detail, 5_000L);
            return null;
        }
        boolean fixedCameraPassage = isFixedCameraPassage(record, tolerance);
        if (evidence.opening) {
            if (fixedCameraPassage) {
                // A fixed camera remains visible for the symmetric post-point margin after a
                // confirmed approach. This prevents GPS/reference-point differences from
                // hiding it just before the driver has actually passed the installation.
                trackedId = record.id;
                trackedDistance = record.distanceMeters;
                return alertFor(record, false, true);
            }
            suppressedId = record.id;
            suppressedDistance = record.distanceMeters;
            trackedId = null;
            trackedDistance = Double.NaN;
            AppSessionLog.sampledEvent("radar-opening-" + record.id, TAG,
                    "Candidato descartado al alejarse · " + record.road + " · "
                            + Math.round(record.distanceMeters) + " m · " + evidence.detail, 5_000L);
            return null;
        }
        if (!evidence.confirmed && !fixedCameraPassage) {
            AppSessionLog.sampledEvent("radar-unconfirmed-" + record.id, TAG,
                    "Candidato sin alerta: proximidad sin rumbo/trayectoria confirmados · "
                            + record.road + " · " + Math.round(record.distanceMeters) + " m · "
                            + evidence.detail, 5_000L);
            return null;
        }
        if (record.id.equals(suppressedId)) {
            // Once the distance is clearly increasing, do not re-show the same alert merely
            // because a later GPS fix jitters by a few metres. It can reappear after a genuine
            // approach (for example, after turning around).
            if (record.distanceMeters >= suppressedDistance - tolerance) {
                suppressedDistance = Math.max(suppressedDistance, record.distanceMeters);
                return null;
            }
            suppressedId = null;
            suppressedDistance = Double.NaN;
        }
        boolean approaching = false;
        if (record.id.equals(trackedId) && Double.isFinite(trackedDistance)) {
            if (record.distanceMeters > trackedDistance + tolerance) {
                if (fixedCameraPassage) {
                    trackedDistance = record.distanceMeters;
                    return alertFor(record, false, true);
                }
                suppressedId = record.id;
                suppressedDistance = record.distanceMeters;
                trackedId = null;
                trackedDistance = Double.NaN;
                return null;
            }
            approaching = record.distanceMeters < trackedDistance - Math.min(12d, tolerance);
        }
        trackedId = record.id;
        trackedDistance = record.distanceMeters;
        if (isFixedCameraWithinTolerance(record) && !record.id.equals(fixedCameraPassageId)) {
            fixedCameraPassageId = record.id;
            AppSessionLog.event(TAG, "Margen global ±100 m activado · " + record.road
                    + " · punto DGT conservado");
        }
        return alertFor(record, approaching, false);
    }

    /** Prefer a candidate corroborated by heading/trajectory over a closer point on a parallel
     * road or behind the vehicle. The nearest candidate remains the observation anchor while
     * there is not yet enough movement evidence to choose safely. */
    private Record selectApproachingCandidate(Location location, ArrayList<Record> candidates,
                                               Double speedKmh, double tolerance) {
        Record selected = candidates.get(0);
        for (Record candidate : candidates) {
            DirectionEvidence evidence = directionEvidence(location, candidate, speedKmh, tolerance);
            boolean passage = isFixedCameraPassage(candidate, tolerance);
            if (evidence.wrongDirection || evidence.opening
                    || (!evidence.confirmed && !passage)) continue;
            if (candidate.id.equals(trackedId)) return candidate;
            selected = candidate;
            break;
        }
        return selected;
    }

    void refreshFromInternet(String province, UpdateCallback callback) {
        refreshFromInternet(province, callback, false);
    }

    void refreshNationalFromInternet(UpdateCallback callback) {
        refreshFromInternet("TODAS", callback, false);
    }

    private void refreshFromInternet(String province, UpdateCallback callback, boolean automatic) {
        Network network = automatic ? validatedNetwork() : availableNetwork();
        if (network == null) {
            finish(callback, false, "Android no publica una conexión a Internet utilizable");
            return;
        }
        final boolean national = "TODAS".equalsIgnoreCase(province);
        final String selected = national ? "TODAS" : normalizeProvince(province);
        long now = System.currentTimeMillis();
        if (updateRunning) {
            finish(callback, false, "Ya hay una actualización de radares en curso");
            return;
        }
        if (lastSuccessfulUpdate(selected) > 0L
                && now - lastSuccessfulUpdate(selected) < REFRESH_INTERVAL_MS) {
            finish(callback, true, label(selected) + " ya se actualizó correctamente hace menos de 24 h");
            return;
        }
        updateRunning = true;
        Thread worker = new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(DGT_ENDPOINT);
                connection = (HttpURLConnection) network.openConnection(url);
                connection.setConnectTimeout(15_000);
                connection.setReadTimeout(70_000);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/xml,text/xml;q=0.9,*/*;q=0.1");
                connection.setRequestProperty("User-Agent", "BMW-E87-iDrive/1.16 (DGT fixed-camera cache)");
                int response = connection.getResponseCode();
                if (response < 200 || response >= 300) throw new IOException("HTTP " + response);
                ArrayList<RawRecord> records;
                try (InputStream input = new BoundedInputStream(connection.getInputStream(),
                        MAX_RESPONSE_BYTES)) {
                    records = parseDgt(input, selected);
                }
                if (records.isEmpty()) throw new IOException("La DGT no publicó fijos/tramo para " + label(selected));
                int imported = national
                        ? database.replaceDgtAll(records, System.currentTimeMillis())
                        : database.replaceDgtProvince(selected, records, System.currentTimeMillis());
                preferences.edit().putLong(successKey(selected), System.currentTimeMillis()).apply();
                lastResult = imported + " radares fijos/tramo guardados · " + label(selected) + " · DGT";
                AppSessionLog.event(TAG, "Actualización correcta · " + lastResult);
                finish(callback, true, lastResult);
            } catch (Exception error) {
                lastResult = "No se pudo actualizar: " + error.getClass().getSimpleName();
                AppSessionLog.event(TAG, "Actualización fallida · " + error.getMessage());
                finish(callback, false, lastResult);
            } finally {
                if (connection != null) connection.disconnect();
                updateRunning = false;
            }
        }, "e87-dgt-radar-update");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    private void seedLufopFromAssets() {
        if (SUPPLEMENTAL_SEED_REVISION.equals(preferences.getString("supplemental_seed_revision", ""))
                && database.countBySource(SOURCE_LUFOP) > 0) {
            supplementalSeedStatus = "Base complementaria local existente";
            return;
        }
        // AAPT strips a trailing .gz extension from an asset path. Keep the internal source name
        // neutral while retaining gzip content so the checked package path is stable on Android.
        try (InputStream raw = context.getAssets().open("e87_lufop_radars_es.dat");
             GZIPInputStream gzip = new GZIPInputStream(raw)) {
            ArrayList<RawRecord> records = parseLufop(gzip);
            int imported = database.replaceSource(SOURCE_LUFOP, records, System.currentTimeMillis());
            preferences.edit()
                    .putString("supplemental_seed_revision", SUPPLEMENTAL_SEED_REVISION)
                    .remove("last_lufop_success")
                    .apply();
            supplementalSeedStatus = imported + " fijos España · semilla complementaria estática";
            AppSessionLog.event(TAG, "Semilla complementaria local lista · " + supplementalSeedStatus);
        } catch (Exception error) {
            supplementalSeedStatus = "No incluida: " + error.getClass().getSimpleName();
            AppSessionLog.event(TAG, "Semilla complementaria no disponible · " + error.getMessage());
        }
    }

    private static ArrayList<RawRecord> parseLufop(InputStream input) throws IOException {
        ArrayList<RawRecord> result = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] row = line.split("\\t", 6);
                if (row.length < 6 || !row[0].startsWith("LUFOP-") || !"FIJO".equals(row[1])) continue;
                if (!validGeometry(row[4])) continue;
                result.add(new RawRecord(row[0], row[1], row[2], row[3], row[4], "ESPANA", SOURCE_LUFOP));
            }
        }
        return result;
    }

    private static boolean validGeometry(String points) {
        if (points == null || points.isEmpty()) return false;
        for (String point : points.split(";")) {
            String[] pair = point.split(",", 2);
            if (pair.length != 2) return false;
            try {
                double latitude = Double.parseDouble(pair[0]);
                double longitude = Double.parseDouble(pair[1]);
                if (Math.abs(latitude) > 90d || Math.abs(longitude) > 180d) return false;
            } catch (Exception ignored) { return false; }
        }
        return true;
    }

    boolean isInternetAvailable() { return availableNetwork() != null; }

    long lastSuccessfulUpdate(String province) {
        return preferences.getLong(successKey("TODAS".equalsIgnoreCase(province)
                ? "TODAS" : normalizeProvince(province)), 0L);
    }

    long lastNationalSuccessfulUpdate() {
        return preferences.getLong(successKey("TODAS"), 0L);
    }

    UpdateStamp lastSuccessfulUpdateStamp() {
        String[] provinces = {"TODAS", "ALICANTE", "MURCIA", "VALENCIA", "ALBACETE"};
        String newestProvince = null;
        long newest = 0L;
        for (String province : provinces) {
            long timestamp = lastSuccessfulUpdate(province);
            if (timestamp > newest) {
                newest = timestamp;
                newestProvince = province;
            }
        }
        return newestProvince == null ? null : new UpdateStamp(newestProvince, newest);
    }

    String diagnostic() {
        return "RADARES LOCALES\n"
                + "DGT=" + database.countBySource(SOURCE_DGT) + " · semilla=" + seedStatus + "\n"
                + "Complemento estático=" + database.countBySource(SOURCE_LUFOP)
                + " · semilla=" + supplementalSeedStatus + "\n"
                + "OSM=" + database.countBySource(SOURCE_OSM) + " · aviso solo con corredor y rumbo compatibles\n"
                + "última actualización=" + lastResult + "\n"
                + "fuente=" + DGT_ENDPOINT + "\n"
                + "complemento=Lufop ASC ESFixeES · local, sin descarga\n"
                + "solo=fijos y tramo; móviles excluidos\n"
                + "lectura=en local durante la marcha; feed nacional; actualización máx. una vez/24 h\n";
    }

    String inventorySummary() {
        return "Radares: DGT " + database.countBySource(SOURCE_DGT)
                + " · local " + database.countBySource(SOURCE_LUFOP)
                + " · OSM " + database.countBySource(SOURCE_OSM);
    }

    static String[] supportedProvinceLabels() {
        return new String[]{"España · inventario nacional", "Alicante · provincia completa", "Murcia · provincia completa",
                "Valencia · provincia completa", "Albacete · provincia completa"};
    }

    static String[] supportedProvinceCodes() {
        return new String[]{"TODAS", "ALICANTE", "MURCIA", "VALENCIA", "ALBACETE"};
    }

    static String label(String province) {
        if ("TODAS".equalsIgnoreCase(province)) return "España · nacional";
        switch (normalizeProvince(province)) {
            case "MURCIA": return "Murcia";
            case "VALENCIA": return "Valencia";
            case "ALBACETE": return "Albacete";
            default: return "Alicante";
        }
    }

    private void autoRefreshIfNeeded() {
        if (!active || updateRunning || validatedNetwork() == null) return;
        long now = System.currentTimeMillis();
        if (now - lastAutomaticAttempt < RETRY_INTERVAL_MS) return;
        if (lastNationalSuccessfulUpdate() > 0L
                && now - lastNationalSuccessfulUpdate() < REFRESH_INTERVAL_MS) {
            return;
        }
        lastAutomaticAttempt = now;
        AppSessionLog.event(TAG, "Comprobación automática al iniciar · inventario nacional");
        refreshFromInternet("TODAS", result -> {
            AppSessionLog.event(TAG, "Actualización automática "
                    + (result.success ? "correcta" : "omitida/fallida") + " · " + result.message);
        }, true);
    }

    private void seedFromAssetsAsync() {
        Thread worker = new Thread(() -> {
            int installedVersion = preferences.getInt("bundled_seed_version", 0);
            if (database.countBySource(SOURCE_DGT) > 0
                    && installedVersion >= BUNDLED_DGT_SEED_VERSION) {
                seedStatus = "Base local existente";
            }
            else {
                try (InputStream allSpain = context.getAssets().open("e87_dgt_radars_spain.xml")) {
                    ArrayList<RawRecord> records = parseDgt(allSpain, "TODAS");
                    if (records.isEmpty()) throw new IOException("Semilla nacional de radares vacía");
                    int imported = database.replaceDgtAll(records, System.currentTimeMillis());
                    seedStatus = imported + " fijos/tramo DGT nacionales";
                    lastResult = "Base nacional inicial: " + seedStatus;
                    preferences.edit().putInt("bundled_seed_version",
                            BUNDLED_DGT_SEED_VERSION).apply();
                    AppSessionLog.event(TAG, "Semilla nacional local lista · " + lastResult);
                } catch (Exception allSpainUnavailable) {
                    seedAlicanteFallback(allSpainUnavailable);
                }
            }
            seedLufopFromAssets();
        }, "e87-dgt-radar-seed");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    /** Keeps an Alicante-only starter base if a developer builds without the generated DGT asset. */
    private void seedAlicanteFallback(Exception allSpainUnavailable) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("e87_dgt_radars_alicante.tsv"), StandardCharsets.UTF_8))) {
                ArrayList<RawRecord> records = new ArrayList<>();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty() || line.charAt(0) == '#') continue;
                    // Older compact seeds wrote the separator as the two literal
                    // characters "\\t" while generated TSV uses a real tab.
                    // Accept both forms so the offline Alicante fallback remains
                    // usable when the national DATEX seed is not packaged.
                    String[] row = line.contains("\\t")
                            ? line.split("\\\\t", 5)
                            : line.split("\\t", 5);
                    if (row.length < 5) continue;
                    records.add(new RawRecord(row[0], row[1], row[2], row[3], row[4], "ALICANTE"));
                }
                int imported = database.replaceDgtProvince("ALICANTE", records, System.currentTimeMillis());
                seedStatus = imported + " fijos DGT de Alicante";
                lastResult = "Base inicial: " + seedStatus;
                AppSessionLog.event(TAG, "Semilla local lista · " + lastResult);
        } catch (Exception error) {
            seedStatus = "Error: " + error.getClass().getSimpleName();
            AppSessionLog.event(TAG, "Semilla local fallida · nacional="
                    + allSpainUnavailable.getClass().getSimpleName() + " · " + error.getMessage());
        }
    }

    private ArrayList<RawRecord> parseDgt(InputStream input, String desiredProvince) throws Exception {
        ArrayList<RawRecord> result = new ArrayList<>();
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(input, "UTF-8");
        String setType = null;
        RawBuilder current = null;
        int outerDepth = -1;
        String field = null;
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            int event = parser.getEventType();
            String name = parser.getName();
            if (event == XmlPullParser.START_TAG) {
                if ("predefinedLocationSet".equals(name)) {
                    String id = parser.getAttributeValue(null, "id");
                    setType = id != null && id.contains("VelocidadMedia") ? "TRAMO"
                            : id != null && id.contains("CabinasCinemometro") ? "FIJO" : null;
                } else if ("predefinedLocation".equals(name) && setType != null && current == null) {
                    String id = parser.getAttributeValue(null, "id");
                    if (id != null && !id.isEmpty()) {
                        current = new RawBuilder(id, setType, parser.getDepth());
                        outerDepth = parser.getDepth();
                    }
                } else if (current != null) {
                    if ("administrativeArea".equals(name)) field = "province";
                    else if ("roadNumber".equals(name)) field = "road";
                    else if ("directionNamed".equals(name)) field = "direction";
                    else if ("latitude".equals(name)) field = "latitude";
                    else if ("longitude".equals(name)) field = "longitude";
                }
            } else if (event == XmlPullParser.TEXT && current != null && field != null) {
                String value = parser.getText() == null ? "" : parser.getText().trim();
                if (!value.isEmpty()) current.accept(field, value);
            } else if (event == XmlPullParser.END_TAG) {
                if (current != null && "predefinedLocation".equals(name)
                        && parser.getDepth() == outerDepth) {
                    RawRecord record = current.build(desiredProvince);
                    if (record != null) result.add(record);
                    current = null;
                    outerDepth = -1;
                    field = null;
                } else if ("predefinedLocationSet".equals(name)) {
                    setType = null;
                } else if (current != null && ("administrativeArea".equals(name)
                        || "roadNumber".equals(name) || "directionNamed".equals(name)
                        || "latitude".equals(name) || "longitude".equals(name))) {
                    field = null;
                }
            }
        }
        return result;
    }

    private void clearTracking() {
        trackedId = null;
        trackedDistance = Double.NaN;
        suppressedId = null;
        suppressedDistance = Double.NaN;
        candidateObservations.clear();
        fixedCameraPassageId = null;
    }

    private static int alertDistanceMeters(Double speedKmh) {
        // A fixed 600 m opening is predictable to the driver and avoids the former one-minute
        // rule becoming excessive at road speed. The local ±100 m passage margin remains active
        // around the DGT reference point; it does not alter the distance shown on screen.
        return FIRST_WARNING_DISTANCE_METERS;
    }

    static int alertDistanceForSpeed(Double speedKmh) { return alertDistanceMeters(speedKmh); }

    static double displayedDistanceFor(String type, double rawDistanceMeters) {
        // The ±100 m tolerance controls lookup and post-pass visibility, never the actual
        // distance reported to the driver. DGT points can be accurate to a few metres.
        return rawDistanceMeters;
    }

    static boolean fixedCameraPassageWithinTolerance(String type, boolean passageEntered,
                                                      double rawDistanceMeters, double gpsToleranceMeters) {
        return "FIJO".equalsIgnoreCase(type)
                && passageEntered
                && Double.isFinite(rawDistanceMeters)
                && rawDistanceMeters <= FIXED_CAMERA_POSITION_TOLERANCE_METERS
                + Math.max(0d, gpsToleranceMeters);
    }

    private boolean isFixedCameraWithinTolerance(Record record) {
        return record != null && "FIJO".equalsIgnoreCase(record.type)
                && record.distanceMeters <= FIXED_CAMERA_POSITION_TOLERANCE_METERS;
    }

    private boolean isFixedCameraPassage(Record record, double gpsToleranceMeters) {
        return record != null && record.id.equals(fixedCameraPassageId)
                && fixedCameraPassageWithinTolerance(record.type, true, record.distanceMeters,
                gpsToleranceMeters);
    }

    private static Alert alertFor(Record record, boolean approaching, boolean passageMarginActive) {
        Alert alert = new Alert(record.id, record.type, record.road, record.direction,
                displayedDistanceFor(record.type, record.distanceMeters), record.distanceMeters,
                record.province, record.source, approaching, true, passageMarginActive, record.updatedAt);
        alert.cameraLimitKmh = record.cameraLimitKmh;
        return alert;
    }

    private DirectionEvidence directionEvidence(Location location, Record record, Double speedKmh,
                                                 double tolerance) {
        double effectiveSpeed = speedKmh == null || !Double.isFinite(speedKmh) ? 0d
                : Math.max(0d, speedKmh);
        if (location.hasSpeed()) effectiveSpeed = Math.max(effectiveSpeed, location.getSpeed() * 3.6d);
        boolean moving = effectiveSpeed >= 9d;
        if (moving && location.hasBearing() && record.directionBearings.length > 0
                && !record.bidirectional) {
            double closest = 180d;
            float closestBearing = record.directionBearings[0];
            for (float enforcementBearing : record.directionBearings) {
                double difference = angularDifference(location.getBearing(), enforcementBearing);
                if (difference < closest) { closest = difference; closestBearing = enforcementBearing; }
            }
            // Compare circular headings: same direction is near 0°, opposite is near 180°.
            // The middle band is ambiguous (turns, crossings, noisy GPS): keep a proximity
            // warning if trajectory supports it, but the map renderer omits its cone.
            if (closest >= 180d - DIRECTION_REVERSE_TOLERANCE_DEGREES) {
                return new DirectionEvidence(false, false, true,
                        "sentido opuesto confirmado · rumbo GPS="
                                + Math.round(location.getBearing()) + "° · radar="
                                + Math.round(closestBearing) + "° · Δ="
                                + Math.round(closest) + "°");
            }
        }
        boolean heading = false;
        double headingDifference = Double.NaN;
        Location target = nearestPoint(location, record.points);
        if (moving && location.hasBearing() && target != null) {
            headingDifference = angularDifference(location.getBearing(), location.bearingTo(target));
            heading = headingDifference <= HEADING_TOLERANCE_DEGREES;
        }
        boolean closing = false;
        boolean opening = false;
        long now = System.currentTimeMillis();
        CandidateObservation previous = candidateObservations.get(record.id);
        if (moving && previous != null && Double.isFinite(previous.distance)
                && previous.location != null && now - previous.at <= TRAJECTORY_WINDOW_MS) {
            float travelled = previous.location.distanceTo(location);
            if (travelled >= 5f) {
                double change = record.distanceMeters - previous.distance;
                double threshold = Math.max(7d, tolerance * .45d);
                closing = change <= -threshold;
                opening = change >= threshold;
            }
        }
        String detail;
        if (heading) detail = "rumbo=" + Math.round(headingDifference) + "°";
        else if (closing) detail = "trayectoria=acercándose";
        else if (opening) detail = "trayectoria=alejándose";
        else if (!moving) detail = "vehículo sin movimiento suficiente";
        else if (Double.isFinite(headingDifference)) detail = "rumbo no coincide ("
                + Math.round(headingDifference) + "°)";
        else detail = "sin rumbo GPS";
        return new DirectionEvidence(heading || closing, opening, false, detail);
    }

    static boolean wrongExplicitDirection(float vehicleBearing, String direction) {
        Float enforcement = explicitDirectionBearing(direction);
        return enforcement != null && angularDifference(vehicleBearing, enforcement)
                >= 180d - DIRECTION_REVERSE_TOLERANCE_DEGREES;
    }

    private static Float explicitDirectionBearing(String direction) {
        String normalized = direction == null ? "" : direction.trim().toUpperCase(Locale.ROOT);
        try {
            float numeric = Float.parseFloat(normalized.replace("°", "").trim());
            return numeric >= 0f && numeric < 360f ? numeric : null;
        } catch (NumberFormatException ignored) { }
        switch (normalized) {
            case "N": return 0f; case "NE": return 45f; case "E": return 90f;
            case "SE": return 135f; case "S": return 180f; case "SW": case "SO": return 225f;
            case "W": case "O": return 270f; case "NW": case "NO": return 315f;
            default: return null;
        }
    }

    private void rememberCandidates(Location location, ArrayList<Record> candidates) {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, CandidateObservation>> iterator =
                candidateObservations.entrySet().iterator();
        while (iterator.hasNext()) {
            CandidateObservation observation = iterator.next().getValue();
            if (now - observation.at > TRAJECTORY_WINDOW_MS) iterator.remove();
        }
        for (Record candidate : candidates) {
            if (candidate == null || candidate.id == null || candidate.id.isEmpty()) continue;
            candidateObservations.put(candidate.id,
                    new CandidateObservation(candidate.distanceMeters, location, now));
        }
        // `nearby` is bounded, so this is normally much smaller than the cap. It protects the
        // repository if a malformed local import happens to return a dense cluster of points.
        while (candidateObservations.size() > 32) {
            String oldest = null;
            long oldestAt = Long.MAX_VALUE;
            for (Map.Entry<String, CandidateObservation> entry : candidateObservations.entrySet()) {
                if (entry.getValue().at < oldestAt) {
                    oldestAt = entry.getValue().at;
                    oldest = entry.getKey();
                }
            }
            if (oldest == null) break;
            candidateObservations.remove(oldest);
        }
    }

    private static final class CandidateObservation {
        final double distance;
        final Location location;
        final long at;

        CandidateObservation(double distance, Location location, long at) {
            this.distance = distance;
            this.location = location == null ? null : new Location(location);
            this.at = at;
        }
    }

    private static Location nearestPoint(Location location, String points) {
        if (location == null || points == null) return null;
        Location nearest = null;
        float best = Float.MAX_VALUE;
        for (String point : points.split(";")) {
            String[] pair = point.split(",");
            if (pair.length != 2) continue;
            try {
                Location candidate = new Location("dgt-radar");
                candidate.setLatitude(Double.parseDouble(pair[0]));
                candidate.setLongitude(Double.parseDouble(pair[1]));
                float distance = location.distanceTo(candidate);
                if (distance < best) {
                    best = distance;
                    nearest = candidate;
                }
            } catch (Exception ignored) { }
        }
        return nearest;
    }

    private static double angularDifference(double first, double second) {
        double difference = Math.abs(first - second) % 360d;
        return difference > 180d ? 360d - difference : difference;
    }

    private static String normalizeProvince(String province) {
        String canonical = canonicalProvince(province);
        return canonical == null ? "ALICANTE" : canonical;
    }

    private static String canonicalProvince(String province) {
        if (province == null) return null;
        String normalized = province.trim().toUpperCase(Locale.ROOT);
        if (normalized.contains("ALICANTE") || normalized.contains("ALACANT")) return "ALICANTE";
        if (normalized.contains("MURCIA")) return "MURCIA";
        if (normalized.contains("VALENCIA") || normalized.contains("VALÈNCIA")) return "VALENCIA";
        if (normalized.contains("ALBACETE")) return "ALBACETE";
        return null;
    }

    private static boolean provinceMatches(String dgtProvince, String desired) {
        if ("TODAS".equals(desired)) return true;
        String actual = canonicalProvince(dgtProvince);
        String expected = canonicalProvince(desired);
        return actual != null && actual.equals(expected);
    }

    private static String storageProvince(String dgtProvince) {
        String canonical = canonicalProvince(dgtProvince);
        if (canonical != null) return canonical;
        String upper = dgtProvince == null ? "" : dgtProvince.trim().toUpperCase(Locale.ROOT);
        return upper.isEmpty() ? "DGT" : upper;
    }

    private static String successKey(String province) {
        return "last_success_" + ("TODAS".equalsIgnoreCase(province)
                ? "TODAS" : normalizeProvince(province));
    }

    private Network availableNetwork() {
        if (connectivity == null) return null;
        try {
            Network activeNetwork = connectivity.getActiveNetwork();
            if (hasInternetCapability(activeNetwork)) return activeNetwork;
            for (Network candidate : connectivity.getAllNetworks()) {
                if (hasInternetCapability(candidate)) return candidate;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Background updates run only after Android confirms real Internet access. */
    private Network validatedNetwork() {
        if (connectivity == null) return null;
        try {
            Network activeNetwork = connectivity.getActiveNetwork();
            if (isValidated(activeNetwork)) return activeNetwork;
            for (Network candidate : connectivity.getAllNetworks()) {
                if (isValidated(candidate)) return candidate;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private boolean hasInternetCapability(Network network) {
        if (network == null || connectivity == null) return false;
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private boolean isValidated(Network network) {
        if (!hasInternetCapability(network)) return false;
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void registerNetworkCallback() {
        if (networkCallbackRegistered || connectivity == null) return;
        try {
            connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback);
            networkCallbackRegistered = true;
        } catch (Exception ignored) { }
    }

    private void unregisterNetworkCallback() {
        if (!networkCallbackRegistered || connectivity == null) return;
        try { connectivity.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) { }
        networkCallbackRegistered = false;
    }

    private void finish(UpdateCallback callback, boolean success, String message) {
        if (callback != null) main.post(() -> callback.onFinished(new UpdateResult(success, message)));
    }

    interface UpdateCallback { void onFinished(UpdateResult result); }

    static final class UpdateResult {
        final boolean success;
        final String message;
        UpdateResult(boolean success, String message) { this.success = success; this.message = message; }
    }

    static final class UpdateStamp {
        final String province;
        final long timestamp;
        UpdateStamp(String province, long timestamp) { this.province = province; this.timestamp = timestamp; }
    }

    static final class Alert {
        Integer cameraLimitKmh;
        final String id, type, road, direction, province, source;
        final double distanceMeters;
        /** Raw DGT-reference distance retained for diagnostics; UI uses distanceMeters. */
        final double rawDistanceMeters;
        final boolean approaching, trajectoryConfirmed;
        final boolean passageMarginActive;
        final long updatedAt;
        Alert(String id, String type, String road, String direction, double distanceMeters,
              String province, boolean approaching, long updatedAt) {
            this(id, type, road, direction, distanceMeters, distanceMeters, province, SOURCE_DGT, approaching, true,
                    false, updatedAt);
        }
        Alert(String id, String type, String road, String direction, double distanceMeters,
              String province, boolean approaching, boolean trajectoryConfirmed, long updatedAt) {
            this(id, type, road, direction, distanceMeters, distanceMeters, province, SOURCE_DGT, approaching,
                    trajectoryConfirmed, false, updatedAt);
        }
        /** Compatibility constructor retained for offline alert/voice regression tests. */
        Alert(String id, String type, String road, String direction, double distanceMeters,
              double rawDistanceMeters, String province, boolean approaching,
              boolean trajectoryConfirmed, boolean passageMarginActive, long updatedAt) {
            this(id, type, road, direction, distanceMeters, rawDistanceMeters, province, SOURCE_DGT,
                    approaching, trajectoryConfirmed, passageMarginActive, updatedAt);
        }
        Alert(String id, String type, String road, String direction, double distanceMeters,
              double rawDistanceMeters, String province, String source, boolean approaching,
              boolean trajectoryConfirmed, boolean passageMarginActive, long updatedAt) {
            this.id = id; this.type = type; this.road = road; this.direction = direction;
            this.distanceMeters = distanceMeters; this.rawDistanceMeters = rawDistanceMeters;
            this.province = province; this.source = source;
            this.approaching = approaching; this.trajectoryConfirmed = trajectoryConfirmed;
            this.passageMarginActive = passageMarginActive;
            this.updatedAt = updatedAt;
        }
    }

    private static final class DirectionEvidence {
        final boolean confirmed;
        final boolean opening;
        final boolean wrongDirection;
        final String detail;
        DirectionEvidence(boolean confirmed, boolean opening, boolean wrongDirection,
                          String detail) {
            this.confirmed = confirmed;
            this.opening = opening;
            this.wrongDirection = wrongDirection;
            this.detail = detail;
        }
    }

    static final class RadarDirection {
        final float[] bearings;
        final boolean bidirectional;
        RadarDirection(float[] bearings, boolean bidirectional) {
            this.bearings = bearings == null ? new float[0] : bearings;
            this.bidirectional = bidirectional;
        }
    }

    static RadarDirection radarDirection(String direction, String metadata) {
        java.util.ArrayList<Float> bearings = new java.util.ArrayList<>();
        String declaredDirection = direction == null ? "" : direction.trim();
        if (metadata != null && !metadata.isEmpty()) {
            try {
                org.json.JSONObject tags = new org.json.JSONObject(metadata).optJSONObject("tags");
                if (tags != null) {
                    String taggedDirection = tags.optString("direction", "").trim();
                    if (!taggedDirection.isEmpty()) declaredDirection = taggedDirection;
                }
            } catch (Exception ignored) { }
        }
        // OSM corridors describe nearby road geometry, not the camera enforcement direction.
        // At junctions they can include both carriageways and falsely create a two-way cone.
        boolean bidirectional = isBidirectionalDirection(declaredDirection);
        Float explicit = explicitDirectionBearing(declaredDirection);
        if (explicit != null) bearings.add(explicit);
        if (bidirectional && bearings.size() == 1) {
            bearings.add(normalizeBearingValue(bearings.get(0) + 180f));
        }
        float[] values = new float[bearings.size()];
        for (int i = 0; i < values.length; i++) values[i] = bearings.get(i);
        return new RadarDirection(values, bidirectional || values.length == 2
                && angularDifference(values[0], values[1]) >= 165d);
    }

    /** Lufop encodes an unspecified direction as 0; OSM numeric 0 remains a valid north bearing. */
    static RadarDirection radarDirection(String source, String direction, String metadata) {
        if (SOURCE_LUFOP.equals(source) && direction != null
                && "0".equals(direction.trim())) {
            return new RadarDirection(new float[0], false);
        }
        return radarDirection(direction, metadata);
    }

    private static boolean isBidirectionalDirection(String direction) {
        String value = direction == null ? "" : direction.trim().toUpperCase(Locale.ROOT);
        return value.contains("BOTH") || value.contains("AMBOS")
                || value.contains("BIDIRECC") || value.contains("TWO-WAY")
                || value.contains("TWO WAY") || value.contains("2 SENTIDOS");
    }

    private static float normalizeBearingValue(float bearing) {
        float normalized = bearing % 360f;
        return normalized < 0f ? normalized + 360f : normalized;
    }

    private static final class RawRecord {
        String osmMetadata = "";
        final String id, type, road, direction, points, province, source;
        RawRecord(String id, String type, String road, String direction, String points, String province) {
            this(id, type, road, direction, points, province, SOURCE_DGT);
        }
        RawRecord(String id, String type, String road, String direction, String points, String province,
                  String source) {
            this.id = id; this.type = type; this.road = road; this.direction = direction;
            this.points = points; this.province = province; this.source = source;
        }
    }

    private static final class RawBuilder {
        final String id, type;
        String province = "", road = "", direction = "", pendingLatitude;
        final ArrayList<String> points = new ArrayList<>();
        RawBuilder(String id, String type, int ignoredDepth) { this.id = id; this.type = type; }
        void accept(String field, String value) {
            if ("province".equals(field) && province.isEmpty()) province = value;
            else if ("road".equals(field) && road.isEmpty()) road = value;
            else if ("direction".equals(field) && direction.isEmpty()) direction = value;
            else if ("latitude".equals(field)) pendingLatitude = value;
            else if ("longitude".equals(field) && pendingLatitude != null) {
                try {
                    double lat = Double.parseDouble(pendingLatitude);
                    double lon = Double.parseDouble(value);
                    if (Math.abs(lat) <= 90d && Math.abs(lon) <= 180d) {
                        points.add(String.format(Locale.ROOT, "%.6f,%.6f", lat, lon));
                    }
                } catch (Exception ignored) { }
                pendingLatitude = null;
            }
        }
        RawRecord build(String desiredProvince) {
            if (!provinceMatches(province, desiredProvince) || points.isEmpty()) return null;
            StringBuilder geometry = new StringBuilder();
            for (String point : points) {
                if (geometry.indexOf(point) >= 0) continue;
                if (geometry.length() > 0) geometry.append(';');
                geometry.append(point);
            }
            String storage = "TODAS".equals(desiredProvince)
                    ? storageProvince(province) : normalizeProvince(desiredProvince);
            return geometry.length() == 0 ? null : new RawRecord(id, type, road, direction,
                    geometry.toString(), storage);
        }
    }

    private static final class Record {
        Integer cameraLimitKmh;
        float[] directionBearings = new float[0];
        boolean bidirectional;
        final String id, type, road, direction, province, points, source;
        final double distanceMeters;
        final long updatedAt;
        Record(String id, String type, String road, String direction, String province, String points,
               String source, double distanceMeters, long updatedAt) {
            this.id = id; this.type = type; this.road = road; this.direction = direction;
            this.province = province; this.points = points; this.source = source; this.distanceMeters = distanceMeters;
            this.updatedAt = updatedAt;
        }
    }

    private static final class Database extends SQLiteOpenHelper {
        private static final String NAME = "e87_dgt_radars.db";
        Database(Context context) {
            super(context, NAME, null, 3);
            setWriteAheadLoggingEnabled(true);
        }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE radars (id TEXT PRIMARY KEY, type TEXT NOT NULL, road TEXT NOT NULL, "
                    + "direction TEXT NOT NULL, points TEXT NOT NULL, province TEXT NOT NULL, source TEXT NOT NULL, updated_at INTEGER NOT NULL, "
                    + "min_lat REAL NOT NULL, max_lat REAL NOT NULL, min_lon REAL NOT NULL, max_lon REAL NOT NULL, osm_metadata TEXT NOT NULL DEFAULT '')");
            db.execSQL("CREATE INDEX radar_bounds ON radars(min_lat, max_lat, min_lon, max_lon)");
            db.execSQL("CREATE INDEX radar_province ON radars(province)");
            db.execSQL("CREATE INDEX radar_source ON radars(source)");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 3) db.execSQL("ALTER TABLE radars ADD COLUMN osm_metadata TEXT NOT NULL DEFAULT ''");
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE radars ADD COLUMN source TEXT NOT NULL DEFAULT 'DGT'");
                db.execSQL("CREATE INDEX IF NOT EXISTS radar_source ON radars(source)");
            }
        }

        synchronized int replaceDgtProvince(String province, ArrayList<RawRecord> records, long now) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            int imported = 0;
            try {
                db.delete("radars", "source = ? AND province = ?", new String[]{SOURCE_DGT, province});
                imported = insertRecords(db, records, now);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            return imported;
        }

        synchronized void replaceOsmProvince(String province, ArrayList<RawRecord> records, long now) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("radars", "source = ? AND province = ?", new String[]{SOURCE_OSM, province});
                insertRecords(db, records, now);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }

        synchronized int replaceDgtAll(ArrayList<RawRecord> records, long now) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("radars", "source = ?", new String[]{SOURCE_DGT});
                int imported = insertRecords(db, records, now);
                db.setTransactionSuccessful();
                return imported;
            } finally { db.endTransaction(); }
        }

        synchronized int replaceSource(String source, ArrayList<RawRecord> records, long now) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("radars", "source = ?", new String[]{source});
                int imported = insertRecords(db, records, now);
                db.setTransactionSuccessful();
                return imported;
            } finally { db.endTransaction(); }
        }

        synchronized int replaceGitRadarSources(Map<String, ArrayList<RawRecord>> osmByProvince,
                                                 ArrayList<RawRecord> lufop,
                                                 ArrayList<RawRecord> dgt, int expectedCount, long now) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("radars", "source = ? OR source = ? OR source = ?",
                        new String[]{SOURCE_OSM, SOURCE_LUFOP, SOURCE_DGT});
                int imported = 0;
                for (ArrayList<RawRecord> records : osmByProvince.values()) {
                    imported += insertRecords(db, records, now);
                }
                imported += insertRecords(db, lufop, now);
                imported += insertRecords(db, dgt, now);
                if (imported != expectedCount) {
                    throw new IllegalStateException("Recuento de radares importados distinto: "
                            + imported + "/" + expectedCount);
                }
                db.setTransactionSuccessful();
                return imported;
            } finally { db.endTransaction(); }
        }

        private static int insertRecords(SQLiteDatabase db, ArrayList<RawRecord> records, long now) {
            int imported = 0;
            for (RawRecord record : records) {
                double[] bounds = bounds(record.points);
                if (bounds == null) continue;
                ContentValues values = new ContentValues();
                values.put("id", record.id);
                values.put("type", record.type);
                values.put("road", record.road == null ? "" : record.road);
                values.put("direction", record.direction == null ? "" : record.direction);
                values.put("points", record.points);
                values.put("province", record.province);
                values.put("source", record.source);
                values.put("osm_metadata", record.osmMetadata);
                values.put("updated_at", now);
                values.put("min_lat", bounds[0]); values.put("max_lat", bounds[1]);
                values.put("min_lon", bounds[2]); values.put("max_lon", bounds[3]);
                if (db.insertWithOnConflict("radars", null, values, SQLiteDatabase.CONFLICT_REPLACE) == -1)
                    throw new IllegalStateException("No se pudo guardar el radar " + record.id);
                imported++;
            }
            return imported;
        }

        synchronized ArrayList<Record> nearby(Location location, int maxDistanceMeters) {
            double latitude = location.getLatitude(), longitude = location.getLongitude();
            double latDelta = maxDistanceMeters / 111_320d;
            double lonDelta = maxDistanceMeters / Math.max(1d, 111_320d * Math.cos(Math.toRadians(latitude)));
            String selection = "min_lat <= ? AND max_lat >= ? AND min_lon <= ? AND max_lon >= ?";
            String[] args = {String.valueOf(latitude + latDelta), String.valueOf(latitude - latDelta),
                    String.valueOf(longitude + lonDelta), String.valueOf(longitude - lonDelta)};
            ArrayList<Record> result = new ArrayList<>();
            try (Cursor cursor = getReadableDatabase().query("radars",
                    new String[]{"id", "type", "road", "direction", "province", "points", "source", "updated_at", "osm_metadata"},
                    selection, args, null, null, null)) {
                while (cursor.moveToNext()) {
                    String points = cursor.getString(5);
                    double distance = nearestDistance(latitude, longitude, points);
                    if (distance > maxDistanceMeters) continue;
                    Record candidate = new Record(cursor.getString(0), cursor.getString(1), cursor.getString(2),
                            cursor.getString(3), cursor.getString(4), points, cursor.getString(6), distance,
                            cursor.getLong(7));
                    RadarDirection direction = radarDirection(candidate.source,
                            candidate.direction, cursor.getString(8));
                    if (SOURCE_DGT.equals(candidate.source) && direction.bearings.length == 0
                            && !direction.bidirectional && candidate.direction.trim().isEmpty()) {
                        // DGT often gives the fixed installation but omits its enforcement
                        // direction. Reuse a tightly coincident explicit OSM/Lufop heading so
                        // the DGT alert is filtered by carriageway instead of warning both ways.
                        direction = supplementalDirectionNear(points, 120);
                    }
                    if (candidate.cameraLimitKmh == null) {
                        candidate.cameraLimitKmh = supplementalCameraLimitNear(points, 120);
                    }
                    candidate.directionBearings = direction.bearings;
                    candidate.bidirectional = direction.bidirectional;
                    if (SOURCE_OSM.equals(candidate.source)) {
                        int limit = OsmRadarMatch.limit(location, cursor.getString(8));
                        if (limit < 0) continue;
                        candidate.cameraLimitKmh = limit == 0 ? null : limit;
                        if (candidate.cameraLimitKmh == null) {
                            candidate.cameraLimitKmh = mapCameraLimit(cursor.getString(8));
                        }
                        // Keep the DGT record as the single alert source for this installation;
                        // its missing bearing was enriched only from an explicit nearby source.
                        if (hasLegacyNear(points, 120)) continue;
                    }
                    result.add(candidate);
                }
            }
            java.util.Collections.sort(result, (left, right) -> {
                int distance = Double.compare(left.distanceMeters, right.distanceMeters);
                if (Math.abs(left.distanceMeters - right.distanceMeters)
                        <= DGT_SUPPLEMENTAL_SAME_CAMERA_METERS) {
                    boolean leftDgt = SOURCE_DGT.equals(left.source);
                    boolean rightDgt = SOURCE_DGT.equals(right.source);
                    if (leftDgt != rightDgt) return leftDgt ? -1 : 1;
                }
                return distance;
            });
            return result;
        }

        private RadarDirection supplementalDirectionNear(String cameraPoints, int maxMeters) {
            String[] first = cameraPoints == null ? new String[0]
                    : cameraPoints.split(";")[0].split(",");
            if (first.length != 2) return new RadarDirection(new float[0], false);
            final double latitude, longitude;
            try {
                latitude = Double.parseDouble(first[0]);
                longitude = Double.parseDouble(first[1]);
            } catch (NumberFormatException ignored) {
                return new RadarDirection(new float[0], false);
            }
            double latDelta = maxMeters / 111_320d;
            double lonDelta = maxMeters / Math.max(1d,
                    111_320d * Math.cos(Math.toRadians(latitude)));
            String selection = "source != ? AND min_lat <= ? AND max_lat >= ? "
                    + "AND min_lon <= ? AND max_lon >= ?";
            String[] args = {SOURCE_DGT, String.valueOf(latitude + latDelta),
                    String.valueOf(latitude - latDelta), String.valueOf(longitude + lonDelta),
                    String.valueOf(longitude - lonDelta)};
            float selected = Float.NaN;
            float selectedDistance = Float.MAX_VALUE;
            try (Cursor cursor = getReadableDatabase().query("radars",
                    new String[]{"direction", "points", "osm_metadata", "source"}, selection, args,
                    null, null, null)) {
                while (cursor.moveToNext()) {
                    String points = cursor.getString(1);
                    double distance = nearestDistance(latitude, longitude, points);
                    if (distance > maxMeters) continue;
                    RadarDirection supplemental = radarDirection(cursor.getString(3),
                            cursor.getString(0), cursor.getString(2));
                    if (supplemental.bidirectional) return supplemental;
                    if (supplemental.bearings.length == 0) continue;
                    float bearing = supplemental.bearings[0];
                    if (!Float.isNaN(selected)
                            && angularDifference(selected, bearing) > 55d) {
                        // Conflicting nearby sources do not prove a two-way camera. Keep the
                        // warning available but suppress directional filtering and map cones.
                        return new RadarDirection(new float[0], false);
                    }
                    if (distance < selectedDistance) {
                        selected = bearing;
                        selectedDistance = (float) distance;
                    }
                }
            }
            return Float.isNaN(selected) ? new RadarDirection(new float[0], false)
                    : new RadarDirection(new float[]{selected}, false);
        }

        private Integer supplementalCameraLimitNear(String cameraPoints, int maxMeters) {
            String[] first = cameraPoints == null ? new String[0]
                    : cameraPoints.split(";")[0].split(",");
            if (first.length != 2) return null;
            final double latitude, longitude;
            try {
                latitude = Double.parseDouble(first[0]);
                longitude = Double.parseDouble(first[1]);
            } catch (NumberFormatException ignored) {
                return null;
            }
            double latDelta = maxMeters / 111_320d;
            double lonDelta = maxMeters / Math.max(1d,
                    111_320d * Math.cos(Math.toRadians(latitude)));
            String selection = "source != ? AND min_lat <= ? AND max_lat >= ? "
                    + "AND min_lon <= ? AND max_lon >= ?";
            String[] args = {SOURCE_DGT, String.valueOf(latitude + latDelta),
                    String.valueOf(latitude - latDelta), String.valueOf(longitude + lonDelta),
                    String.valueOf(longitude - lonDelta)};
            Integer selected = null;
            float selectedDistance = Float.MAX_VALUE;
            try (Cursor cursor = getReadableDatabase().query("radars",
                    new String[]{"points", "osm_metadata"}, selection, args,
                    null, null, null)) {
                while (cursor.moveToNext()) {
                    String points = cursor.getString(0);
                    double distance = nearestDistance(latitude, longitude, points);
                    if (distance > maxMeters) continue;
                    Integer limit = mapCameraLimit(cursor.getString(1));
                    if (limit == null) continue;
                    if (selected != null && selected.intValue() != limit.intValue()) return null;
                    if (distance < selectedDistance) {
                        selected = limit;
                        selectedDistance = (float) distance;
                    }
                }
            }
            return selected;
        }

        synchronized ArrayList<OfflineRoadMapView.Radar> mapRadars(Location location,
                                                                     int radiusMeters,
                                                                     int maxRadars) {
            ArrayList<OfflineRoadMapView.Radar> result = new ArrayList<>();
            if (location == null) return result;
            double latitude = location.getLatitude(), longitude = location.getLongitude();
            double latDelta = radiusMeters / 111_320d;
            double lonDelta = radiusMeters / Math.max(1d,
                    111_320d * Math.cos(Math.toRadians(latitude)));
            String selection = "min_lat <= ? AND max_lat >= ? AND min_lon <= ? AND max_lon >= ?";
            String[] args = {String.valueOf(latitude + latDelta), String.valueOf(latitude - latDelta),
                    String.valueOf(longitude + lonDelta), String.valueOf(longitude - lonDelta)};
            try (Cursor cursor = getReadableDatabase().query("radars",
                    new String[]{"id", "type", "road", "direction", "points", "source",
                            "osm_metadata"}, selection, args,
                    null, null, "CASE source WHEN 'DGT' THEN 0 ELSE 1 END, updated_at DESC",
                    String.valueOf(Math.max(1, maxRadars * 3)))) {
                while (cursor.moveToNext() && result.size() < maxRadars) {
                    String points = cursor.getString(4);
                    double[] point = nearestPoint(latitude, longitude, points);
                    if (point == null) continue;
                    float[] distance = new float[1];
                    Location.distanceBetween(latitude, longitude, point[0], point[1], distance);
                    if (distance[0] > radiusMeters) continue;
                    String source = cursor.getString(5);
                    RadarDirection cameraDirection = radarDirection(source,
                            cursor.getString(3), cursor.getString(6));
                    Integer cameraLimit = mapCameraLimit(cursor.getString(6));
                    boolean duplicate = false;
                    for (int i = 0; i < result.size(); i++) {
                        OfflineRoadMapView.Radar existing = result.get(i);
                        float[] overlap = new float[1];
                        Location.distanceBetween(existing.latitude, existing.longitude,
                                point[0], point[1], overlap);
                        if (overlap[0] <= DGT_SUPPLEMENTAL_SAME_CAMERA_METERS) {
                            duplicate = true;
                            if (SOURCE_DGT.equals(source) && !SOURCE_DGT.equals(existing.source)) {
                                float[] mergedDirection = cameraDirection.bearings.length > 0
                                        ? cameraDirection.bearings : existing.directionBearings;
                                Integer mergedLimit = cameraLimit != null
                                        ? cameraLimit : existing.limitKmh;
                                result.set(i, new OfflineRoadMapView.Radar(cursor.getString(0),
                                        cursor.getString(1), cursor.getString(2), source,
                                        point[0], point[1], mergedLimit, mergedDirection,
                                        cameraDirection.bidirectional || existing.bidirectional));
                            } else if (SOURCE_DGT.equals(existing.source) && overlap[0] <= 100f
                                    && (existing.directionBearings.length == 0
                                    && cameraDirection.bearings.length > 0
                                    || cameraDirection.bidirectional && !existing.bidirectional
                                    || existing.limitKmh == null && cameraLimit != null)) {
                                // DGT is authoritative for the installation but may omit heading
                                // and limit. A tightly coincident OSM/Lufop record can enrich only
                                // those missing visual fields without changing the DGT coordinate.
                                result.set(i, new OfflineRoadMapView.Radar(existing.id,
                                        existing.type, existing.road, existing.source,
                                        existing.latitude, existing.longitude,
                                        existing.limitKmh != null ? existing.limitKmh : cameraLimit,
                                        existing.directionBearings.length > 0
                                                ? existing.directionBearings : cameraDirection.bearings,
                                        existing.bidirectional || cameraDirection.bidirectional));
                            }
                            break;
                        }
                    }
                    if (!duplicate) {
                        result.add(new OfflineRoadMapView.Radar(cursor.getString(0),
                                cursor.getString(1), cursor.getString(2), source,
                                point[0], point[1], cameraLimit, cameraDirection.bearings,
                                cameraDirection.bidirectional));
                    }
                }
            }
            return result;
        }

        private static Integer mapCameraLimit(String metadata) {
            if (metadata == null || metadata.isEmpty()) return null;
            try {
                org.json.JSONArray corridors = new org.json.JSONObject(metadata)
                        .optJSONArray("corridors");
                if (corridors == null) return null;
                Integer found = null;
                for (int i = 0; i < corridors.length(); i++) {
                    int value = corridors.getJSONObject(i).optInt("limit", 0);
                    if (value <= 0) continue;
                    if (found != null && found != value) return null;
                    found = value;
                }
                return found;
            } catch (Exception ignored) { return null; }
        }

        /** Uses only explicit OSM from/to corridors or an unambiguous numeric/cardinal tag. */
        private static Float mapDirectionBearing(String direction, String metadata) {
            if (metadata != null && !metadata.isEmpty()) {
                try {
                    org.json.JSONArray corridors = new org.json.JSONObject(metadata)
                            .optJSONArray("corridors");
                    Float found = null;
                    if (corridors != null) for (int i = 0; i < corridors.length(); i++) {
                        org.json.JSONObject corridor = corridors.getJSONObject(i);
                        float[] result = new float[2];
                        Location.distanceBetween(corridor.getDouble("fromLat"),
                                corridor.getDouble("fromLon"), corridor.getDouble("toLat"),
                                corridor.getDouble("toLon"), result);
                        float bearing = normalizeBearing(result[1]);
                        if (found != null && angularDifference(found, bearing) > 15f) return null;
                        found = bearing;
                    }
                    if (found != null) return found;
                } catch (Exception ignored) { }
            }
            return explicitDirectionBearing(direction);
        }

        private static float normalizeBearing(float value) {
            float normalized = value % 360f;
            return normalized < 0f ? normalized + 360f : normalized;
        }

        private static float angularDifference(float first, float second) {
            float difference = Math.abs(normalizeBearing(first) - normalizeBearing(second));
            return difference > 180f ? 360f - difference : difference;
        }

        private static double[] nearestPoint(double latitude, double longitude, String points) {
            if (points == null || points.isEmpty()) return null;
            double[] nearest = null;
            float best = Float.MAX_VALUE;
            for (String point : points.split(";")) {
                String[] pair = point.split(",");
                if (pair.length != 2) continue;
                try {
                    double pointLat = Double.parseDouble(pair[0]);
                    double pointLon = Double.parseDouble(pair[1]);
                    float[] distance = new float[1];
                    Location.distanceBetween(latitude, longitude, pointLat, pointLon, distance);
                    if (distance[0] < best) {
                        best = distance[0];
                        nearest = new double[]{pointLat, pointLon};
                    }
                } catch (NumberFormatException ignored) { }
            }
            return nearest;
        }

        private boolean hasLegacyNear(String points, int meters) {
            String[] pair = points.split(",");
            if (pair.length != 2) return true;
            double lat = Double.parseDouble(pair[0]), lon = Double.parseDouble(pair[1]);
            double dy = meters / 111320d, dx = dy / Math.cos(Math.toRadians(lat));
            try (Cursor c = getReadableDatabase().query("radars", new String[]{"points"},
                    "source != ? AND min_lat <= ? AND max_lat >= ? AND min_lon <= ? AND max_lon >= ?",
                    new String[]{SOURCE_OSM, ""+(lat+dy), ""+(lat-dy), ""+(lon+dx), ""+(lon-dx)}, null,null,null)) {
                while(c.moveToNext()) if(nearestDistance(lat,lon,c.getString(0))<=meters)return true;
            }
            return false;
        }

        synchronized int countBySource(String source) {
            try (Cursor cursor = getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM radars WHERE source = ?", new String[]{source})) {
                return cursor.moveToFirst() ? cursor.getInt(0) : 0;
            }
        }

        synchronized long latestBySourceProvince(String source,String province){
            try(Cursor cursor=getReadableDatabase().rawQuery(
                    "SELECT MAX(updated_at) FROM radars WHERE source = ? AND province = ?",
                    new String[]{source,province})){
                return cursor.moveToFirst()&&!cursor.isNull(0)?cursor.getLong(0):0L;
            }
        }

        private static double[] bounds(String points) {
            double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
            double minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
            int valid = 0;
            for (String point : points.split(";")) {
                String[] pair = point.split(",");
                if (pair.length != 2) continue;
                try {
                    double lat = Double.parseDouble(pair[0]), lon = Double.parseDouble(pair[1]);
                    minLat = Math.min(minLat, lat); maxLat = Math.max(maxLat, lat);
                    minLon = Math.min(minLon, lon); maxLon = Math.max(maxLon, lon); valid++;
                } catch (Exception ignored) { }
            }
            return valid == 0 ? null : new double[]{minLat, maxLat, minLon, maxLon};
        }

        private static double nearestDistance(double latitude, double longitude, String points) {
            double nearest = Double.MAX_VALUE;
            for (String point : points.split(";")) {
                String[] pair = point.split(",");
                if (pair.length != 2) continue;
                try {
                    float[] result = new float[1];
                    Location.distanceBetween(latitude, longitude, Double.parseDouble(pair[0]),
                            Double.parseDouble(pair[1]), result);
                    nearest = Math.min(nearest, result[0]);
                } catch (Exception ignored) { }
            }
            return nearest;
        }
    }

    /** Limits the official XML response before it can consume the head unit memory. */
    private static final class BoundedInputStream extends InputStream {
        private final InputStream input;
        private final int maxBytes;
        private int read;
        BoundedInputStream(InputStream input, int maxBytes) { this.input = new BufferedInputStream(input); this.maxBytes = maxBytes; }
        @Override public int read() throws IOException {
            int value = input.read();
            if (value >= 0 && ++read > maxBytes) throw new IOException("Respuesta DGT demasiado grande");
            return value;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = input.read(buffer, offset, length);
            if (value > 0 && (read += value) > maxBytes) throw new IOException("Respuesta DGT demasiado grande");
            return value;
        }
        @Override public void close() throws IOException { input.close(); }
    }
}
