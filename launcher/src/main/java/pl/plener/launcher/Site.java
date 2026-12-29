package pl.plener.launcher;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/** One test site: a server folder built from a pack's mods plus the bridge, and the running server process. */
final class Site {
    enum State { IDLE, PREPARING, STARTING, RUNNING, STOPPING, STOPPED, FAILED }

    private static final Pattern PANEL = Pattern.compile("Plener: panel at (http://\\S+)");
    private static final Pattern MOD_ID = Pattern.compile("modId\\s*=\\s*\"([^\"]+)\"");
    private static final int LOG_LINES = 300;
    private static final Set<String> CLIENT_ONLY = clientOnlyList();

    private final Path root;
    private final Deque<String> log = new ArrayDeque<>();
    private volatile State state = State.IDLE;
    private volatile String panelUrl;
    private volatile Pack pack;
    private Process process;
    private Writer console;
    private Thread worker;
    private boolean cancelled;

    Site(Path root) {
        this.root = root;
    }

    static boolean bridgeAvailable(Pack p) {
        return Pack.atLeast120(p.mc()) && Site.class.getResource(bridgeResource(p)) != null;
    }

    private static String bridgeResource(Pack p) {
        return "/bridges/plener-" + p.bridgeLoader() + "-" + p.mc() + ".jar";
    }

    synchronized void start(Pack p, int memoryGb) {
        if (state == State.PREPARING || state == State.STARTING || state == State.RUNNING || state == State.STOPPING)
            throw new IllegalStateException("a site is already running");
        if (!bridgeAvailable(p)) throw new IllegalArgumentException("no bridge for " + p.loader() + " " + p.mc());
        pack = p;
        panelUrl = null;
        synchronized (log) {
            log.clear();
        }
        state = State.PREPARING;
        cancelled = false;
        Thread t = new Thread(() -> run(p, memoryGb), "plener-site");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    synchronized void stop() throws IOException {
        if (state == State.PREPARING || state == State.STARTING && (process == null || !process.isAlive())) {
            // No server process yet (downloads, installer): cancel the preparation instead.
            cancelled = true;
            state = State.STOPPING;
            worker.interrupt();
            return;
        }
        if (process == null || !process.isAlive()) return;
        state = State.STOPPING;
        command("stop");
    }

    /** Sends a line to the server console, as if typed there. */
    synchronized void command(String line) throws IOException {
        if (process == null || !process.isAlive()) throw new IllegalStateException("the server is not running");
        console.write(line + "\n");
        console.flush();
    }

    Path dir(Pack p) {
        String name = (p.launcher() + "-" + p.name()).replaceAll("[^A-Za-z0-9._-]+", "_");
        return root.resolve("sites").resolve(name);
    }

    /** Mod files the user excluded for this site, one file name per line. */
    Path exclusions(Pack p) {
        return dir(p).resolve("excluded-mods.txt");
    }

    void exclude(Pack p, String file) throws IOException {
        Files.createDirectories(dir(p));
        Files.writeString(exclusions(p), file + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    State state() {
        return state;
    }

    String panelUrl() {
        return panelUrl;
    }

    Pack pack() {
        return pack;
    }

    List<String> log() {
        synchronized (log) {
            return new ArrayList<>(log);
        }
    }

    private void run(Pack p, int memoryGb) {
        try {
            Path dir = dir(p);
            Files.createDirectories(dir);
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            requireFabricApi(p);
            String version = Loaders.version(p);
            List<String> serverArgs = Loaders.install(p, version, dir, java, this::print);
            linkMods(p, dir);
            writeConfig(dir);

            var cmd = new ArrayList<String>();
            cmd.add(java);
            cmd.add("-Xmx" + memoryGb + "G");
            cmd.addAll(Loaders.javaOptions());
            cmd.addAll(serverArgs);
            print("Starting " + p.loader() + " " + p.mc() + " server with " + memoryGb + " GB");
            synchronized (this) {
                if (cancelled) throw new InterruptedException("stopped");
                state = State.STARTING;
                process = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
                console = process.outputWriter(StandardCharsets.UTF_8);
            }
            try (var out = process.inputReader(StandardCharsets.UTF_8)) {
                String line;
                while ((line = out.readLine()) != null) {
                    print(line);
                    Matcher m = PANEL.matcher(line);
                    if (m.find()) {
                        panelUrl = m.group(1);
                        synchronized (this) {
                            if (state == State.STARTING) state = State.RUNNING;
                        }
                    }
                }
            }
            int code = process.waitFor();
            state = state == State.STOPPING ? State.STOPPED : State.FAILED;
            print("Server exited with code " + code);
        } catch (Exception e) {
            boolean stopped;
            synchronized (this) {
                stopped = cancelled;
                state = stopped ? State.STOPPED : State.FAILED;
            }
            print(stopped ? "Stopped before the server started" : "Error: " + e.getMessage());
        }
    }

    private void requireFabricApi(Pack p) throws IOException {
        if (p.bridgeLoader().equals("fabric") && !hasFabricApi(p.gameDir().resolve("mods"), excluded(p)))
            throw new IllegalStateException("This pack has no Fabric API in its mods folder. The Plener bridge needs it"
                    + " (and it must not be excluded): add Fabric API to the pack and start the site again.");
    }

    /** True when the mods contain Fabric API, or both modules the bridge and its energy library need. */
    static boolean hasFabricApi(Path mods, Set<String> excluded) throws IOException {
        if (!Files.isDirectory(mods)) return false;
        boolean lifecycle = false, transfer = false;
        try (Stream<Path> jars = Files.list(mods)) {
            for (Path jar : jars.filter(f -> f.toString().endsWith(".jar")).toList()) {
                if (excluded.contains(jar.getFileName().toString())) continue;
                try (var z = new ZipFile(jar.toFile())) {
                    var e = z.getEntry("fabric.mod.json");
                    if (e == null) continue;
                    var j = JsonParser.parseString(new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject();
                    String id = j.has("id") ? j.get("id").getAsString() : "";
                    if (id.equals("fabric-api")) return true;
                    lifecycle |= id.equals("fabric-lifecycle-events-v1");
                    transfer |= id.equals("fabric-transfer-api-v1");
                } catch (Exception ignored) {
                    // Unreadable jar: keep looking.
                }
            }
        }
        return lifecycle && transfer;
    }

    private Set<String> excluded(Pack p) throws IOException {
        if (!Files.exists(exclusions(p))) return Set.of();
        return new HashSet<>(Files.readAllLines(exclusions(p)).stream().map(String::trim).toList());
    }

    /** Hard-links the pack's mods into the site (no copying, the pack stays untouched) and adds the bridge. */
    private void linkMods(Pack p, Path dir) throws IOException {
        Path mods = dir.resolve("mods");
        Files.createDirectories(mods);
        // The site's mods folder only ever holds links and copies made here, so it is safe to empty.
        try (Stream<Path> old = Files.list(mods)) {
            for (Path f : old.toList()) if (Files.isRegularFile(f)) Files.delete(f);
        }
        Set<String> excluded = excluded(p);
        int linked = 0, skipped = 0;
        try (Stream<Path> jars = Files.list(p.gameDir().resolve("mods"))) {
            for (Path jar : jars.filter(f -> f.toString().endsWith(".jar")).toList()) {
                String name = jar.getFileName().toString();
                if (excluded.contains(name) || clientOnly(jar)) {
                    print("Skipping client-only or excluded mod " + name);
                    skipped++;
                    continue;
                }
                Path target = mods.resolve(name);
                try {
                    Files.createLink(target, jar);
                } catch (IOException | UnsupportedOperationException e) {
                    // Hard links need the same drive; fall back to a copy.
                    Files.copy(jar, target);
                }
                linked++;
            }
        }
        try (InputStream bridge = Site.class.getResourceAsStream(bridgeResource(p))) {
            Files.copy(bridge, mods.resolve("plener-bridge.jar"), StandardCopyOption.REPLACE_EXISTING);
        }
        print("Linked " + linked + " mods, skipped " + skipped + ", added the bridge");
    }

    private static boolean clientOnly(Path jar) {
        try (var z = new ZipFile(jar.toFile())) {
            var fabric = z.getEntry("fabric.mod.json");
            if (fabric != null) {
                var j = JsonParser.parseString(new String(z.getInputStream(fabric).readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                if (j.has("environment") && j.get("environment").getAsString().equals("client")) return true;
                return j.has("id") && CLIENT_ONLY.contains(j.get("id").getAsString());
            }
            for (String toml : List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
                var e = z.getEntry(toml);
                if (e == null) continue;
                Matcher m = MOD_ID.matcher(new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
                // The first modId belongs to [[mods]]; dependency ids follow later in the file.
                return m.find() && CLIENT_ONLY.contains(m.group(1));
            }
        } catch (Exception e) {
            // Unreadable metadata: let the server decide.
        }
        return false;
    }

    private static Set<String> clientOnlyList() {
        try (InputStream in = Site.class.getResourceAsStream("/client-only.txt")) {
            var set = new HashSet<String>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                line = line.strip();
                if (!line.isEmpty() && !line.startsWith("#")) set.add(line);
            }
            return set;
        } catch (IOException e) {
            throw new IllegalStateException("client-only.txt missing from the launcher", e);
        }
    }

    private static void writeConfig(Path dir) throws IOException {
        // The server runs without authentication, so it must only accept connections from this computer.
        Files.writeString(dir.resolve("server.properties"), String.join(System.lineSeparator(),
                "server-ip=127.0.0.1",
                "online-mode=false",
                "level-type=minecraft\\:flat",
                "generate-structures=false",
                "gamemode=creative",
                "difficulty=peaceful",
                "spawn-protection=0",
                "motd=Plener") + System.lineSeparator());
        Files.writeString(dir.resolve("eula.txt"), "eula=true" + System.lineSeparator());
    }

    private void print(String line) {
        synchronized (log) {
            log.addLast(line);
            while (log.size() > LOG_LINES) log.removeFirst();
        }
    }
}
