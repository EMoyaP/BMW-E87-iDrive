package com.ug.e87idrive;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Short, non-sensitive provenance summary for the exact DGT seed files packaged in this build. */
final class BundledSeedProvenance {
    private BundledSeedProvenance() { }

    static String summary(Context context) {
        try (InputStream input = context.getAssets().open("e87_seed_manifest.json")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[2_048];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > 64 * 1024) return "manifiesto demasiado grande";
                output.write(buffer, 0, count);
            }
            if (output.size() == 0) return "manifiesto vacío";
            JSONObject manifest = new JSONObject(new String(output.toByteArray(),
                    StandardCharsets.UTF_8));
            JSONArray feeds = manifest.optJSONArray("feeds");
            if (feeds == null || feeds.length() == 0) return "sin fuentes declaradas";
            StringBuilder result = new StringBuilder("paquete ")
                    .append(manifest.optString("packagedAtUtc", "sin fecha"));
            for (int i = 0; i < feeds.length(); i++) {
                JSONObject feed = feeds.optJSONObject(i);
                if (feed == null) continue;
                String hash = feed.optString("sha256", "");
                result.append(" · ").append(feed.optString("name", "DGT"))
                        .append('=').append(feed.optString("mode", "desconocido"));
                if (hash.length() >= 8) result.append('#').append(hash, 0, 8);
            }
            return result.toString();
        } catch (Exception error) {
            return "procedencia no disponible · " + error.getClass().getSimpleName();
        }
    }
}
