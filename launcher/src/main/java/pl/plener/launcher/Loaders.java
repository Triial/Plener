package pl.plener.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Downloads and installs loader servers. Mojang and loader files are never bundled, only fetched from official sources. */
final class Loaders {
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    private Loaders() {}

    /** Server loader family: Quilt packs run on a Fabric server. */
    static String serverLoader(Pack p) {
        // shortcut: Quilt-only mods will not load; add the Quilt server installer when someone needs it.
        return p.bridgeLoader();
    }

    /** The pack's loader version, or the newest one for its game version when the launcher does not record it. */
    static String version(Pack p) throws IOException, InterruptedException {
        if (p.loaderVersion() != null && !p.loader().equals("quilt")) return p.loaderVersion();
        return switch (serverLoader(p)) {
            case "neoforge" -> latestNeoForge(p.mc());
            case "forge" -> latestForge(p.mc());
            default -> latestFabric();
        };
    }

    /** Installs the server into dir unless that exact version is already there. Returns the command that starts it. */
    static List<String> install(Pack p, String version, Path dir, String java, Consumer<String> log)
            throws IOException, InterruptedException {
        String loader = serverLoader(p);
        Path marker = dir.resolve(".plener-server");
        String id = loader + " " + p.mc() + " " + version;
        boolean installed = Files.exists(marker) && Files.readString(marker).equals(id);
        var cmd = new ArrayList<String>();
        switch (loader) {
            case "fabric" -> {
                if (!installed) {
                    String url = "https://meta.fabricmc.net/v2/versions/loader/" + p.mc() + "/" + version + "/"
                            + latestFabricInstaller() + "/server/jar";
                    download(url, dir.resolve("fabric-server-launch.jar"), log);
                }
                cmd.addAll(List.of("-jar", "fabric-server-launch.jar"));
            }
            case "neoforge", "forge" -> {
                String group = loader.equals("neoforge") ? "net/neoforged/neoforge" : "net/minecraftforge/forge";
                String full = loader.equals("neoforge") ? version : p.mc() + "-" + version;
                String repo = loader.equals("neoforge") ? "https://maven.neoforged.net/releases/"
                        : "https://maven.minecraftforge.net/";
                if (!installed) {
                    Path installer = dir.resolve("installer.jar");
                    download(repo + group + "/" + full + "/" + group.substring(group.lastIndexOf('/') + 1) + "-" + full
                            + "-installer.jar", installer, log);
                    log.accept("Installing " + loader + " " + full + " server...");
                    var install = new ArrayList<String>();
                    install.add(java);
                    install.addAll(javaOptions());
                    install.addAll(List.of("-jar", "installer.jar", "--installServer"));
                    run(install, dir, log);
                    Files.delete(installer);
                }
                cmd.add("@libraries/" + group + "/" + full + "/" + (WINDOWS ? "win" : "unix") + "_args.txt");
            }
            default -> throw new IllegalArgumentException("unsupported loader " + loader);
        }
        Files.writeString(marker, id);
        cmd.add("nogui");
        return cmd;
    }

    /** On Windows, Java must trust the system certificate store (antivirus software often intercepts HTTPS). */
    static List<String> javaOptions() {
        return WINDOWS ? List.of("-Djavax.net.ssl.trustStoreType=Windows-ROOT") : List.of();
    }

    private static String latestNeoForge(String mc) throws IOException, InterruptedException {
        // NeoForge numbers versions after the game: 1.21.1 -> 21.1.x, 1.21 -> 21.0.x, 26.1.2 -> 26.1.2.x.
        String[] v = mc.split("\\.");
        String prefix = v[0].equals("1") ? v[1] + "." + (v.length > 2 ? v[2] : "0") + "." : mc + ".";
        String xml = get("https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml");
        String best = null;
        for (var m = Pattern.compile("<version>([^<]+)</version>").matcher(xml); m.find(); ) {
            String ver = m.group(1);
            if (ver.startsWith(prefix) && (best == null || !ver.contains("beta") || best.contains("beta"))) best = ver;
        }
        if (best == null) throw new IOException("no NeoForge release for Minecraft " + mc);
        return best;
    }

    private static String latestForge(String mc) throws IOException, InterruptedException {
        var promos = JsonParser.parseString(get("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"))
                .getAsJsonObject().getAsJsonObject("promos");
        var v = promos.has(mc + "-recommended") ? promos.get(mc + "-recommended") : promos.get(mc + "-latest");
        if (v == null) throw new IOException("no Forge release for Minecraft " + mc);
        return v.getAsString();
    }

    private static String latestFabric() throws IOException, InterruptedException {
        return firstStable("https://meta.fabricmc.net/v2/versions/loader");
    }

    private static String latestFabricInstaller() throws IOException, InterruptedException {
        return firstStable("https://meta.fabricmc.net/v2/versions/installer");
    }

    private static String firstStable(String url) throws IOException, InterruptedException {
        JsonArray arr = JsonParser.parseString(get(url)).getAsJsonArray();
        for (var e : arr) if (e.getAsJsonObject().get("stable").getAsBoolean()) return e.getAsJsonObject().get("version").getAsString();
        throw new IOException("no stable version at " + url);
    }

    private static String get(String url) throws IOException, InterruptedException {
        var r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode() + " for " + url);
        return r.body();
    }

    private static void download(String url, Path to, Consumer<String> log) throws IOException, InterruptedException {
        log.accept("Downloading " + url);
        Path tmp = to.resolveSibling(to.getFileName() + ".part");
        var r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofFile(tmp));
        if (r.statusCode() != 200) {
            Files.deleteIfExists(tmp);
            throw new IOException("HTTP " + r.statusCode() + " for " + url);
        }
        Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void run(List<String> cmd, Path dir, Consumer<String> log) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        var last = new String[]{""};
        // Reading blocks and ignores interrupts, so it runs aside while this thread waits interruptibly.
        var reader = new Thread(() -> {
            try (var out = p.inputReader()) {
                String line;
                while ((line = out.readLine()) != null) last[0] = line;
            } catch (IOException ignored) {
                // The process was killed.
            }
        }, "plener-installer-output");
        reader.setDaemon(true);
        reader.start();
        try {
            int code = p.waitFor();
            reader.join(5000);
            if (code != 0) throw new IOException("installer failed: " + last[0]);
        } finally {
            p.destroyForcibly(); // a cancelled site must not leave the installer running
        }
    }
}
