package pl.plener.launcher;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/** Plener launcher: lists installed modpacks and runs a test site for the selected one. UI at http://127.0.0.1:25579/. */
public final class Main {
    private static final int PORT = Integer.getInteger("plener.launcher.port", 25579);
    private static final Gson GSON = new Gson();

    private final String token = newToken();
    private final Site site;
    private volatile List<Pack> packs = List.of();

    private Main(Path root) {
        site = new Site(root);
    }

    public static void main(String[] args) throws IOException {
        if (System.getProperty("os.name").startsWith("Windows"))
            System.setProperty("javax.net.ssl.trustStoreType", "Windows-ROOT");
        String base = System.getenv("LOCALAPPDATA");
        Path root = base != null ? Path.of(base, "Plener") : Path.of(System.getProperty("user.home"), ".plener");
        new Main(root).serve();
    }

    private static String newToken() {
        try {
            // The default generator seeds itself from thread timing on Windows, which stalls startup for seconds.
            return new BigInteger(130, SecureRandom.getInstanceStrong()).toString(32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void serve() throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), PORT), 0);
        http.createContext("/", this::handle);
        // A thread per connection: browsers pre-open idle connections that would block a single handler thread.
        http.setExecutor(Executors.newCachedThreadPool());
        http.start();
        String url = "http://127.0.0.1:" + PORT + "/";
        System.out.println("Plener launcher at " + url);
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
            Desktop.getDesktop().browse(URI.create(url));
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String host = ex.getRequestHeaders().getFirst("Host");
            if (!("127.0.0.1:" + PORT).equals(host) && !("localhost:" + PORT).equals(host)) {
                send(ex, 403, "text/plain; charset=utf-8", "invalid Host header");
                return;
            }
            String path = ex.getRequestURI().getPath();
            if (path.equals("/")) {
                try (var in = Main.class.getResourceAsStream("/launcher.html")) {
                    send(ex, 200, "text/html; charset=utf-8",
                            new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("%TOKEN%", token));
                }
                return;
            }
            if (!path.startsWith("/api/") || !"POST".equals(ex.getRequestMethod())
                    || !token.equals(ex.getRequestHeaders().getFirst("X-Plener-Token"))) {
                send(ex, 403, "text/plain; charset=utf-8", "forbidden");
                return;
            }
            var body = JsonParser.parseString(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            JsonObject a = body.isJsonObject() ? body.getAsJsonObject() : new JsonObject();
            try {
                send(ex, 200, "application/json; charset=utf-8", GSON.toJson(api(path, a)));
            } catch (IllegalArgumentException | IllegalStateException e) {
                send(ex, 400, "application/json; charset=utf-8", GSON.toJson(Map.of("error", String.valueOf(e.getMessage()))));
            }
        } catch (Exception e) {
            e.printStackTrace();
            send(ex, 500, "application/json; charset=utf-8", GSON.toJson(Map.of("error", String.valueOf(e))));
        } finally {
            ex.close();
        }
    }

    private Object api(String path, JsonObject a) throws IOException {
        return switch (path) {
            case "/api/packs" -> {
                packs = Packs.scan();
                var list = new ArrayList<Map<String, Object>>();
                for (int i = 0; i < packs.size(); i++) {
                    Pack p = packs.get(i);
                    var m = new LinkedHashMap<String, Object>();
                    m.put("index", i);
                    m.put("name", p.name());
                    m.put("launcher", p.launcher());
                    m.put("mc", p.mc());
                    m.put("loader", p.loader() + (p.loaderVersion() != null ? " " + p.loaderVersion() : ""));
                    m.put("supported", Site.bridgeAvailable(p));
                    list.add(m);
                }
                yield list;
            }
            case "/api/start" -> {
                if (!a.has("eula") || !a.get("eula").getAsBoolean())
                    throw new IllegalArgumentException("you must accept the Minecraft EULA");
                int memory = a.has("memory") ? a.get("memory").getAsInt() : 6;
                if (memory < 2 || memory > 64) throw new IllegalArgumentException("memory must be 2-64 GB");
                site.start(pack(a), memory);
                yield status();
            }
            case "/api/exclude" -> {
                String file = a.has("file") ? a.get("file").getAsString().strip() : "";
                if (!file.endsWith(".jar") || file.contains("/") || file.contains("\\"))
                    throw new IllegalArgumentException("give a mod file name, e.g. somemod-1.0.jar");
                Pack p = a.has("index") ? pack(a) : site.pack();
                if (p == null) throw new IllegalArgumentException("start a site first, or select a pack");
                site.exclude(p, file);
                yield Map.of("excluded", file);
            }
            case "/api/stop" -> {
                site.stop();
                yield status();
            }
            case "/api/command" -> {
                String line = a.has("command") ? a.get("command").getAsString().strip() : "";
                if (line.isEmpty() || line.contains("\n") || line.contains("\r"))
                    throw new IllegalArgumentException("give one console command, e.g. tick rate 40");
                site.command(line.startsWith("/") ? line.substring(1) : line);
                yield status();
            }
            case "/api/status" -> status();
            default -> throw new IllegalArgumentException("unknown command: " + path);
        };
    }

    private Pack pack(JsonObject a) {
        int i = a.has("index") ? a.get("index").getAsInt() : -1;
        if (i < 0 || i >= packs.size()) throw new IllegalArgumentException("unknown pack, refresh the list");
        return packs.get(i);
    }

    private Map<String, Object> status() {
        var m = new LinkedHashMap<String, Object>();
        m.put("state", site.state().name());
        Pack p = site.pack();
        m.put("pack", p == null ? null : p.name());
        m.put("dir", p == null ? null : site.dir(p).toString());
        m.put("panel", site.panelUrl());
        m.put("log", site.log());
        return m;
    }

    private static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, data.length);
        ex.getResponseBody().write(data);
    }
}
