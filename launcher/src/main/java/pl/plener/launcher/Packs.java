package pl.plener.launcher;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Finds modpacks installed by CurseForge, FTB App, Prism Launcher and Modrinth App. */
final class Packs {
    private static final Pattern LOADER = Pattern.compile("(neoforge|forge|fabric|quilt)(?:-loader)?-([0-9]+(?:\\.[0-9]+)+(?:-beta)?)");
    private static final Pattern LOADER_IN_NAME = Pattern.compile("(?i)(?<![a-z])(neoforge|fabric|quilt|forge)(?![a-z])");
    private static final Pattern MC_IN_NAME = Pattern.compile("(?<![0-9.])(1\\.2[0-9](?:\\.[0-9]+)?|2[6-9]\\.[0-9]+(?:\\.[0-9]+)?)(?!\\.?[0-9])");

    private Packs() {}

    static List<Pack> scan() {
        String home = System.getProperty("user.home");
        Path appData = Path.of(System.getenv().getOrDefault("APPDATA", home));
        Path localAppData = Path.of(System.getenv().getOrDefault("LOCALAPPDATA", home));
        var out = new ArrayList<Pack>();
        // shortcut: default install locations only; read each launcher's settings when someone uses a custom path.
        each(Path.of(home, "curseforge", "minecraft", "Instances"), out, Packs::curseForge);
        each(localAppData.resolve(".ftba").resolve("instances"), out, Packs::ftb);
        each(appData.resolve("PrismLauncher").resolve("instances"), out, Packs::prism);
        each(appData.resolve("ModrinthApp").resolve("profiles"), out, Packs::modrinth);
        out.sort(Comparator.comparing(Pack::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private interface Reader {
        Pack read(Path dir) throws Exception;
    }

    private static void each(Path root, List<Pack> out, Reader reader) {
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> dirs = Files.list(root)) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                try {
                    Pack p = reader.read(dir);
                    if (p != null) out.add(p);
                } catch (Exception e) {
                    // One broken instance must not hide the others.
                    System.err.println("Skipping " + dir + ": " + e);
                }
            }
        } catch (IOException e) {
            System.err.println("Cannot list " + root + ": " + e);
        }
    }

    private static Pack curseForge(Path dir) throws IOException {
        Path f = dir.resolve("minecraftinstance.json");
        if (!Files.exists(f)) return null;
        JsonObject j = json(f);
        String loader = j.has("baseModLoader") && j.get("baseModLoader").isJsonObject()
                ? j.getAsJsonObject("baseModLoader").get("name").getAsString() : "";
        return withLoader(j.get("name").getAsString(), "CurseForge", dir, j.get("gameVersion").getAsString(), loader);
    }

    private static Pack ftb(Path dir) throws IOException {
        Path f = dir.resolve("instance.json");
        if (!Files.exists(f)) return null;
        JsonObject j = json(f);
        if (j.has("installComplete") && !j.get("installComplete").getAsBoolean()) return null;
        String loader = j.has("modLoader") ? j.get("modLoader").getAsString() : "";
        return withLoader(j.get("name").getAsString(), "FTB App", dir, j.get("mcVersion").getAsString(), loader);
    }

    private static Pack prism(Path dir) throws IOException {
        Path f = dir.resolve("mmc-pack.json");
        if (!Files.exists(f)) return null;
        String mc = null, loader = null, version = null;
        for (var c : json(f).getAsJsonArray("components")) {
            JsonObject o = c.getAsJsonObject();
            String uid = o.get("uid").getAsString(), v = o.has("version") ? o.get("version").getAsString() : null;
            switch (uid) {
                case "net.minecraft" -> mc = v;
                case "net.neoforged" -> { loader = "neoforge"; version = v; }
                case "net.minecraftforge" -> { loader = "forge"; version = v; }
                case "net.fabricmc.fabric-loader" -> { loader = "fabric"; version = v; }
                case "org.quiltmc.quilt-loader" -> { loader = "quilt"; version = v; }
                default -> { }
            }
        }
        if (mc == null || loader == null) return null;
        String name = dir.getFileName().toString();
        Path cfg = dir.resolve("instance.cfg");
        if (Files.exists(cfg)) {
            for (String line : Files.readAllLines(cfg)) if (line.startsWith("name=")) name = line.substring(5);
        }
        Path game = Files.isDirectory(dir.resolve("minecraft")) ? dir.resolve("minecraft") : dir.resolve(".minecraft");
        return new Pack(name, "Prism", game, mc, loader, version);
    }

    private static Pack modrinth(Path dir) {
        // Modrinth App keeps profile settings in SQLite, so the loader and version are inferred from the mods.
        String[] lm = inferFromMods(dir.resolve("mods"));
        return lm == null ? null : new Pack(dir.getFileName().toString(), "Modrinth", dir, lm[1], lm[0], null);
    }

    private static Pack withLoader(String name, String launcher, Path dir, String mc, String loaderString) {
        Matcher m = LOADER.matcher(loaderString);
        if (m.find()) return new Pack(name, launcher, dir, mc, m.group(1), m.group(2));
        if (!Pack.atLeast120(mc)) return new Pack(name, launcher, dir, mc, "unknown", null);
        String[] lm = inferFromMods(dir.resolve("mods"));
        return lm == null ? null : new Pack(name, launcher, dir, mc, lm[0], null);
    }

    /**
     * Returns {loader, mc} by majority vote over the mod file names, or null without mods.
     * Jars are not opened: antivirus scanning makes that take seconds per pack.
     */
    static String[] inferFromMods(Path mods) {
        if (!Files.isDirectory(mods)) return null;
        Map<String, Integer> loaders = new HashMap<>(), versions = new HashMap<>();
        try (Stream<Path> jars = Files.list(mods)) {
            for (Path jar : jars.filter(p -> p.toString().endsWith(".jar")).toList()) {
                // shortcut: guesses from file names; read each jar's metadata if packs with unlabelled mods misfire.
                String name = jar.getFileName().toString();
                Matcher l = LOADER_IN_NAME.matcher(name);
                if (l.find()) loaders.merge(l.group(1).toLowerCase(Locale.ROOT), 1, Integer::sum);
                Matcher m = MC_IN_NAME.matcher(name);
                if (m.find()) versions.merge(m.group(1), 1, Integer::sum);
            }
        } catch (IOException e) {
            return null;
        }
        if (loaders.isEmpty() || versions.isEmpty()) return null;
        return new String[]{top(loaders), top(versions)};
    }

    private static String top(Map<String, Integer> votes) {
        return votes.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private static JsonObject json(Path f) throws IOException {
        return JsonParser.parseString(Files.readString(f)).getAsJsonObject();
    }
}
