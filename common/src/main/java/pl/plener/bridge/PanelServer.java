package pl.plener.bridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Local HTTP server: the panel page at "/" and the JSON API at "/api/...". */
class PanelServer {
    private final MinecraftServer mc;
    private final int port;
    private final String token;
    private HttpServer http;

    PanelServer(MinecraftServer mc, int port) throws NoSuchAlgorithmException {
        this.mc = mc;
        this.port = port;
        // The default generator seeds itself from thread timing on Windows, which stalls for seconds.
        this.token = new BigInteger(130, SecureRandom.getInstanceStrong()).toString(32);
    }

    void start() throws IOException {
        // IPv4 loopback only: the API must not be reachable from the network.
        http = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port), 0);
        http.createContext("/", this::handle);
        // A thread per connection: browsers pre-open idle connections that would block a single handler thread.
        http.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "plener-http");
            t.setDaemon(true);
            return t;
        }));
        http.start();
        Plener.LOG.info("Plener: panel at http://127.0.0.1:{}/", port);
    }

    void stop() {
        http.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            // The Host check stops DNS rebinding; the token header stops requests from foreign pages (CSRF).
            String host = ex.getRequestHeaders().getFirst("Host");
            if (!("127.0.0.1:" + port).equals(host) && !("localhost:" + port).equals(host)) {
                text(ex, 403, "invalid Host header");
                return;
            }
            String path = ex.getRequestURI().getPath();
            if (path.equals("/")) {
                send(ex, 200, "text/html; charset=utf-8", panel());
                return;
            }
            if (!path.startsWith("/api/") || !"POST".equals(ex.getRequestMethod())) {
                text(ex, 404, "not found");
                return;
            }
            if (!token.equals(ex.getRequestHeaders().getFirst("X-Plener-Token"))) {
                text(ex, 403, "invalid token");
                return;
            }
            JsonElement body;
            try (var in = new InputStreamReader(ex.getRequestBody(), StandardCharsets.UTF_8)) {
                body = JsonParser.parseReader(in);
            }
            JsonObject args = body.isJsonObject() ? body.getAsJsonObject() : new JsonObject();
            try {
                // The world may only be modified on the server thread.
                JsonElement out = mc.submit(() -> Api.call(mc, path, args)).get(30, TimeUnit.SECONDS);
                json(ex, 200, out);
            } catch (ExecutionException e) {
                Throwable c = e.getCause();
                boolean user = c instanceof IllegalArgumentException;
                if (!user) Plener.LOG.error("Plener: {} failed", path, c);
                json(ex, user ? 400 : 500, error(String.valueOf(c.getMessage())));
            }
        } catch (Exception e) {
            Plener.LOG.error("Plener: request handling failed", e);
        } finally {
            ex.close();
        }
    }

    private byte[] panel() throws IOException {
        try (var in = getClass().getResourceAsStream("/plener/panel.html")) {
            if (in == null) throw new IOException("panel.html missing from the jar");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("%TOKEN%", token)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    private static JsonObject error(String msg) {
        var o = new JsonObject();
        o.addProperty("error", msg);
        return o;
    }

    private static void json(HttpExchange ex, int code, JsonElement body) throws IOException {
        send(ex, code, "application/json; charset=utf-8", body.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void text(HttpExchange ex, int code, String msg) throws IOException {
        send(ex, code, "text/plain; charset=utf-8", msg.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int code, String type, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, data.length);
        ex.getResponseBody().write(data);
    }
}
