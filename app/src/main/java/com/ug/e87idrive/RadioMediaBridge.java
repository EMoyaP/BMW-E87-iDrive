package com.ug.e87idrive;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local Wi-Fi receiver for the user's companion phone app. No cloud service is used. */
final class RadioMediaBridge {
    static final int DISCOVERY_PORT = 38470;
    static final int HTTP_PORT = 38471;
    private static final String DISCOVERY = "BMWIDRIVE_MEDIA_DISCOVER_V1";
    interface Listener { void onTrack(JSONObject data); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService clients = Executors.newFixedThreadPool(2);
    private volatile long lastPacketAt;
    private String lastTrackSignature = "";
    private volatile boolean running;
    private ServerSocket server;
    private DatagramSocket discovery;
    private final java.util.concurrent.ConcurrentLinkedQueue<JSONObject> commands = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile String gpsSource = "";
    private volatile long gpsFixElapsedMs;
    private volatile float gpsAccuracy = -1f;
    private volatile long phonePacketAt;

    void updateLocationStatus(android.location.Location fix) {
        gpsSource = fix.getProvider();
        gpsAccuracy = fix.hasAccuracy() ? fix.getAccuracy() : -1f;
        gpsFixElapsedMs = fix.getElapsedRealtimeNanos() / 1_000_000L;
    }

    boolean enqueueMediaCommand(String action) {
        if (!running || commands.size() >= 8 || !("next".equals(action)
                || "previous".equals(action) || "toggle".equals(action))) return false;
        JSONObject command = new JSONObject();
        try {
            command.put("id", java.util.UUID.randomUUID().toString());
            command.put("action", action);
            command.put("created", android.os.SystemClock.elapsedRealtime());
            commands.add(command); return true;
        } catch (Exception ignored) { return false; }
    }

    private String responseWithCommands() throws Exception {
        org.json.JSONArray batch = new org.json.JSONArray();
        JSONObject command;
        long now = android.os.SystemClock.elapsedRealtime();
        while ((command = commands.poll()) != null) {
            long age = now - command.optLong("created");
            if (age > 8_000L) continue;
            command.remove("created"); command.put("ageMs", age); batch.put(command);
        }
        return new JSONObject().put("ok", true).put("commands", batch).toString();
    }

    void start(Context context, Listener listener) {
        if (running) return;
        running = true;
        Thread http = new Thread(() -> serveHttp(listener), "idrive-media-http");
        http.setDaemon(true);
        http.start();
        Thread udp = new Thread(this::serveDiscovery, "idrive-media-discovery");
        udp.setDaemon(true);
        udp.start();
    }

    private void serveDiscovery() {
        try (DatagramSocket socket = new DatagramSocket(DISCOVERY_PORT, InetAddress.getByName("0.0.0.0"))) {
            discovery = socket;
            socket.setBroadcast(true);
            byte[] buffer = new byte[128];
            while (running) {
                DatagramPacket request = new DatagramPacket(buffer, buffer.length);
                socket.receive(request);
                String message = new String(request.getData(), request.getOffset(), request.getLength(), StandardCharsets.UTF_8).trim();
                if (DISCOVERY.equals(message)) {
                    AppSessionLog.sampledEvent("bridge-discovery", "MULTIMEDIA",
                            "Bridge descubierto por Wi-Fi · " + request.getAddress().getHostAddress(), 15_000L);
                    byte[] reply = ("BMWIDRIVE_MEDIA_V1|" + HTTP_PORT).getBytes(StandardCharsets.UTF_8);
                    socket.send(new DatagramPacket(reply, reply.length, request.getAddress(), request.getPort()));
                }
            }
        } catch (Exception e) {
            if (running) AppSessionLog.event("MULTIMEDIA", "Descubrimiento Wi-Fi no disponible: " + e.getClass().getSimpleName());
        } finally { discovery = null; }
    }

    private void serveHttp(Listener listener) {
        try (ServerSocket socket = new ServerSocket(HTTP_PORT, 4, InetAddress.getByName("0.0.0.0"))) {
            server = socket;
            AppSessionLog.event("MULTIMEDIA", "Receptor Wi-Fi disponible · TCP " + HTTP_PORT + " · UDP " + DISCOVERY_PORT);
            while (running) {
                Socket client = socket.accept();
                clients.execute(() -> handle(client, listener));
            }
        } catch (Exception e) {
            if (running) AppSessionLog.event("MULTIMEDIA", "No se pudo abrir el receptor Wi-Fi: " + e.getMessage());
        } finally { server = null; }
    }

    private void handle(Socket socket, Listener listener) {
        try (Socket client = socket) {
            client.setSoTimeout(2500);
            InputStream input = new BufferedInputStream(client.getInputStream());
            String request = readLine(input);
            int length = 0;
            String line;
            while ((line = readLine(input)) != null && !line.isEmpty()) {
                int split = line.indexOf(':');
                if (split > 0 && "content-length".equalsIgnoreCase(line.substring(0, split).trim())) {
                    length = Integer.parseInt(line.substring(split + 1).trim());
                }
            }
            if (request == null) return;
            if (request.startsWith("GET /health")) {
                long now = android.os.SystemClock.elapsedRealtime();
                respond(client, 200, new JSONObject().put("ok", true).put("service", "bmw-idrive")
                        .put("gpsSource", gpsSource).put("gpsAccuracyM", gpsAccuracy)
                        .put("gpsAgeMs", gpsFixElapsedMs == 0L ? -1L : now - gpsFixElapsedMs)
                        .put("phonePacketAgeMs", phonePacketAt == 0L ? -1L : now - phonePacketAt).toString()); return;
            }
            if (!request.startsWith("POST /nowplaying") || length < 2 || length > 350_000) {
                respond(client, 400, "{\"ok\":false}"); return;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(Math.min(length, 32768));
            byte[] chunk = new byte[8192];
            int remaining = length;
            while (remaining > 0) {
                int read = input.read(chunk, 0, Math.min(remaining, chunk.length));
                if (read < 0) throw new java.io.EOFException("body HTTP incompleto");
                bytes.write(chunk, 0, read);
                remaining -= read;
            }
            JSONObject data = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            if ("location".equals(data.optString("type"))) {
                phonePacketAt = android.os.SystemClock.elapsedRealtime();
                main.post(() -> { if (running) listener.onTrack(data); });
                respond(client, 200, responseWithCommands());
                return;
            }
            if (!"probe".equals(data.optString("type"))) {
                long now = android.os.SystemClock.elapsedRealtime();
                synchronized (this) {
                    String signature = data.optString("title") + "|" + data.optString("artist")
                            + "|" + data.optBoolean("playing");
                    if (lastPacketAt == 0L || now - lastPacketAt > 15_000L)
                        AppSessionLog.event("MULTIMEDIA", "Bridge conectado · " + client.getInetAddress().getHostAddress());
                    if (!signature.equals(lastTrackSignature)) {
                        AppSessionLog.event("MULTIMEDIA", "Estado recibido · título="
                                + !data.optString("title").isEmpty() + " · reproducción=" + data.optBoolean("playing"));
                        lastTrackSignature = signature;
                    }
                    lastPacketAt = now;
                }
                main.post(() -> { if (running) listener.onTrack(data); });
            }
            respond(client, 200, responseWithCommands());
        } catch (Exception e) {
            AppSessionLog.event("MULTIMEDIA", "Paquete del teléfono descartado: " + e.getClass().getSimpleName());
        }
    }

    private static String readLine(InputStream input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int previous = -1, value;
        while ((value = input.read()) >= 0) {
            if (out.size() > 8192) throw new java.io.IOException("cabecera HTTP excesiva");
            if (previous == '\r' && value == '\n') break;
            if (previous >= 0) out.write(previous);
            previous = value;
        }
        if (value < 0 && out.size() == 0 && previous < 0) return null;
        if (previous >= 0 && previous != '\r') out.write(previous);
        return out.toString("UTF-8");
    }

    private static void respond(Socket socket, int status, String body) throws Exception {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        OutputStream output = socket.getOutputStream();
        output.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Bad Request")
                + "\r\nContent-Type: application/json\r\nConnection: close\r\nContent-Length: "
                + payload.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(payload);
        output.flush();
    }

    void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (discovery != null) discovery.close(); } catch (Exception ignored) { }
        clients.shutdownNow();
    }
}
