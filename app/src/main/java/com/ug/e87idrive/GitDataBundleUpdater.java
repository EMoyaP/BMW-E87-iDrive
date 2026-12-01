package com.ug.e87idrive;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Downloads and transactionally activates a desktop-built, hash-verified GitHub data bundle. */
final class GitDataBundleUpdater {
    interface Progress {
        void update(int percent, String message);
    }
    static final class Result {
        final boolean success;
        final boolean changed;
        final String message;
        Result(boolean success, boolean changed, String message) {
            this.success = success; this.changed = changed; this.message = message;
        }
    }

    private static final String RELEASES = "https://api.github.com/repos/EMoyaP/"
            + "BMW-E87-iDrive/releases?per_page=12";
    private static final int MAX_MANIFEST_BYTES = 1_000_000;
    private static final int MAX_ROAD_FILE_BYTES = 64 * 1024 * 1024;
    private static final int INSTALLER_REVISION = 3;
    /** The immediate and periodic Android jobs may become eligible at the same time. Keep their
     * shared staging directory and the transactional SQLite activation strictly single-writer. */
    private static final Object INSTALL_LOCK = new Object();
    private static volatile boolean activationInProgress;
    private final Context context;
    private final SharedPreferences preferences;

    GitDataBundleUpdater(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("e87_git_data_bundle", Context.MODE_PRIVATE);
    }

    static boolean isActivationInProgress() { return activationInProgress; }

    Result checkAndInstall(SpeedLimitRepository speedLimits, RadarRepository radars,
                           DgtSpeedRepository dgtSpeeds, InviveRepository invive,
                           Progress progress) {
        synchronized (INSTALL_LOCK) {
            return checkAndInstallLocked(speedLimits, radars, dgtSpeeds, invive, progress);
        }
    }

    private Result checkAndInstallLocked(SpeedLimitRepository speedLimits, RadarRepository radars,
                                         DgtSpeedRepository dgtSpeeds, InviveRepository invive,
                                         Progress progress) {
        File staging = new File(context.getCacheDir(), "e87-data-bundle-staging");
        String version = "";
        String phase = "consultando el paquete";
        try {
            String pendingVersion = preferences.getString("pending_version", "");
            if (!pendingVersion.isEmpty()) {
                AppSessionLog.event("DATOS GIT", "Se reanudará paquete parcial "
                        + pendingVersion + " desde cero");
            }
            progress.update(5, "Consultando publicaciones de datos…");
            JSONArray releases = new JSONArray(readText(RELEASES, MAX_MANIFEST_BYTES));
            JSONObject release = latestDataRelease(releases);
            if (release == null) {
                AppSessionLog.event("DATOS GIT", "Comprobación correcta · no hay paquete data-v publicado");
                return new Result(true, false, "Sin paquete Git publicado");
            }
            version = release.optString("tag_name", "");
            if (version.equals(preferences.getString("installed_version", ""))
                    && preferences.getInt("installer_revision", 0) >= INSTALLER_REVISION) {
                AppSessionLog.event("DATOS GIT", version + " · ya instalada; no requiere descarga");
                return new Result(true, false, "Cartografía Git ya actualizada");
            }
            Map<String, String> assets = releaseAssets(release.optJSONArray("assets"));
            String manifestUrl = assets.get("manifest.json");
            if (manifestUrl == null) throw new IOException("Release sin manifest.json");
            JSONObject manifest = new JSONObject(readText(manifestUrl, MAX_MANIFEST_BYTES));
            if (!"e87-data-bundle-v1".equals(manifest.optString("schema"))) {
                throw new IOException("Esquema de paquete incompatible");
            }
            deleteTree(staging);
            if (!staging.mkdirs() && !staging.isDirectory()) throw new IOException("Sin carpeta temporal");
            JSONArray files = manifest.getJSONArray("files");
            Map<String, File> provincial = new HashMap<>();
            Map<String, File> osmRadars = new HashMap<>();
            Map<String, Integer> expectedRows = new HashMap<>();
            int expectedProvinceFiles = 0;
            File lufopFile = null;
            File dgtRadarFile = null, inviveFile = null, dgtSpeedFile = null;
            int expectedLufopRecords = 0;
            for (int i = 0; i < files.length(); i++) {
                JSONObject entry = files.getJSONObject(i);
                String name = entry.getString("name");
                String code = provinceCode(name);
                String osmCode = osmRadarProvinceCode(name);
                boolean lufop = "e87_lufop_radars_es.dat".equals(name);
                boolean dgtRadar = "e87_dgt_radars_spain.xml".equals(name);
                boolean dgtInvive = "e87_dgt_invive_spain.xml".equals(name);
                boolean dgtSpeed = "e87_dgt_speed_limits_spain.xml".equals(name);
                if (code == null && osmCode == null && !lufop
                        && !dgtRadar && !dgtInvive && !dgtSpeed) continue;
                if (code != null) expectedProvinceFiles++;
                String url = assets.get(name);
                if (url == null) throw new IOException("Asset ausente: " + name);
                progress.update(12 + i * 63 / Math.max(1, files.length()),
                        "Descargando " + (code != null ? code : osmCode != null
                                ? "radares " + osmCode : lufop ? "Lufop"
                                : dgtRadar ? "radares DGT" : dgtInvive ? "INVIVE" : "límites DGT") + "…");
                File target = new File(staging, name);
                download(url, target, entry.getLong("bytes"), entry.getString("sha256"));
                if (code != null) {
                    provincial.put(code, target);
                    expectedRows.put(code, entry.getInt("records"));
                } else if (osmCode != null) {
                    osmRadars.put(osmCode, target);
                } else {
                    if (lufop) {
                        lufopFile = target;
                        expectedLufopRecords = entry.getInt("records");
                    } else if (dgtRadar) dgtRadarFile = target;
                    else if (dgtInvive) inviveFile = target;
                    else if (dgtSpeed) dgtSpeedFile = target;
                }
            }
            if (expectedProvinceFiles != 5 || provincial.size() != 5) {
                throw new IOException("Cobertura incompleta; se requieren cinco provincias");
            }
            if (osmRadars.size() != 5 || lufopFile == null || radars == null
                    || dgtRadarFile == null || inviveFile == null || dgtSpeedFile == null
                    || dgtSpeeds == null || invive == null) {
                throw new IOException("El paquete no incluye todas las capas OSM/DGT/Lufop");
            }
            phase = "validado; preparando capas";
            pending(version, phase);
            activationInProgress = true;
            AppSessionLog.event("DATOS GIT", "Activación por capas · cada SQLite conserva su transacción "
                    + "y el mapa sigue leyendo el último snapshot confirmado");
            progress.update(78, "Validando e instalando carreteras…");
            SpeedLimitRepository.UpdateResult installed = speedLimits.installBundleRoadSeeds(
                    provincial, expectedRows, System.currentTimeMillis());
            if (!installed.success) throw new IOException(installed.message);
            phase = "carreteras OSM instaladas";
            pending(version, phase);
            progress.update(86, "Sustituyendo radares OSM, DGT y Lufop…");
            if (!radars.installGitRadarBundle(osmRadars, lufopFile, expectedLufopRecords,
                    dgtRadarFile, System.currentTimeMillis())) {
                throw new IOException("No se pudo activar la base de radares del paquete");
            }
            phase = "radares instalados";
            pending(version, phase);
            progress.update(90, "Fusionando límites DGT…");
            DgtSpeedRepository.UpdateResult dgtResult = dgtSpeeds.installGitBundle(dgtSpeedFile);
            if (!dgtResult.success) throw new IOException(dgtResult.message);
            phase = "límites DGT instalados";
            pending(version, phase);
            progress.update(94, "Sustituyendo zonas INVIVE…");
            if (!invive.installGitBundle(inviveFile)) {
                throw new IOException("No se pudo activar la base INVIVE del paquete");
            }
            phase = "paquete completo";
            preferences.edit().putString("installed_version", version)
                    .putInt("installer_revision", INSTALLER_REVISION)
                    .putLong("installed_at", System.currentTimeMillis())
                    .remove("pending_version").remove("pending_phase").commit();
            AppSessionLog.event("DATOS GIT", version + " · paquete completo");
            progress.update(100, installed.message);
            deleteTree(staging);
            return new Result(true, true, installed.message);
        } catch (Exception error) {
            deleteTree(staging);
            if (!version.isEmpty()) pending(version, phase);
            AppSessionLog.event("DATOS GIT", "Actualización conservadora fallida · "
                    + phase + " · " + error.getMessage());
            return new Result(false, false, "Pendiente de reintento: "
                    + error.getClass().getSimpleName());
        } finally {
            activationInProgress = false;
        }
    }

    private void pending(String version, String phase) {
        preferences.edit().putString("pending_version", version)
                .putString("pending_phase", phase).commit();
        AppSessionLog.event("DATOS GIT", version + " · " + phase);
    }

    private static JSONObject latestDataRelease(JSONArray releases) {
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.optJSONObject(i);
            if (release == null || release.optBoolean("draft") || release.optBoolean("prerelease")) continue;
            if (release.optString("tag_name", "").startsWith("data-v")) return release;
        }
        return null;
    }

    private static Map<String, String> releaseAssets(JSONArray entries) {
        Map<String, String> result = new HashMap<>();
        if (entries == null) return result;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject asset = entries.optJSONObject(i);
            if (asset != null) result.put(asset.optString("name"),
                    asset.optString("browser_download_url"));
        }
        return result;
    }

    private static String provinceCode(String name) {
        if (name == null || !name.startsWith("e87_speed_limits_") || !name.endsWith(".tsv.gz")) return null;
        String value = name.substring("e87_speed_limits_".length(), name.length() - ".tsv.gz".length());
        switch (value) {
            case "alicante": return "ALICANTE"; case "murcia": return "MURCIA";
            case "valencia": return "VALENCIA"; case "albacete": return "ALBACETE";
            case "almeria": return "ALMERIA"; default: return null;
        }
    }

    private static String osmRadarProvinceCode(String name) {
        if (name == null || !name.startsWith("e87_osm_radars_") || !name.endsWith(".json.gz")) return null;
        String value = name.substring("e87_osm_radars_".length(), name.length() - ".json.gz".length());
        switch (value) {
            case "alicante": return "ALICANTE"; case "murcia": return "MURCIA";
            case "valencia": return "VALENCIA"; case "albacete": return "ALBACETE";
            case "almeria": return "ALMERIA"; default: return null;
        }
    }

    private static String readText(String url, int maximum) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        HttpURLConnection connection = open(url);
        try (BufferedInputStream input = new BufferedInputStream(connection.getInputStream())) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > maximum) throw new IOException("Respuesta demasiado grande");
                output.write(buffer, 0, count);
            }
        } finally { connection.disconnect(); }
        return output.toString("UTF-8");
    }

    private static void download(String url, File target, long expectedBytes, String expectedHash)
            throws Exception {
        if (expectedBytes <= 0L || expectedBytes > MAX_ROAD_FILE_BYTES
                || expectedHash == null || !expectedHash.matches("[0-9a-fA-F]{64}")) {
            throw new IOException("Metadatos de archivo inválidos: " + target.getName());
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0L;
        HttpURLConnection connection = open(url);
        try (BufferedInputStream input = new BufferedInputStream(connection.getInputStream());
             FileOutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[16_384]; int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > expectedBytes || total > MAX_ROAD_FILE_BYTES) {
                    throw new IOException("Tamaño excedido: " + target.getName());
                }
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        } finally { connection.disconnect(); }
        if (total != expectedBytes || !hex(digest.digest()).equalsIgnoreCase(expectedHash)) {
            throw new IOException("Integridad incorrecta: " + target.getName());
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15_000); connection.setReadTimeout(120_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        connection.setRequestProperty("User-Agent", "BMW-E87-iDrive/1.28 (verified data updater)");
        int response = connection.getResponseCode();
        if (response < 200 || response >= 300) {
            connection.disconnect(); throw new IOException("GitHub HTTP " + response);
        }
        return connection;
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        if (!file.delete()) AppSessionLog.event("DATOS GIT", "No se pudo limpiar " + file.getName());
    }
}
