package pl.plener.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Virtual energy probes. A source pushes energy into a block every tick and counts what it accepts (a consumer's
 * draw); a sink pulls energy out of a block every tick and counts what it gives (a generator's or battery's output).
 * Called on the server thread only.
 */
final class Probes {
    private static final int WINDOW = 20;
    // Real sides first: some mods (e.g. Mekanism) expose a read-only storage for "no side".
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH,
            Direction.WEST, Direction.EAST, null};

    private static final List<Probe> probes = new ArrayList<>();
    private static int nextId = 1;

    private static final class Probe {
        final int id;
        final boolean source;
        final BlockPos pos;
        final Direction side;
        final long rate;
        final long[] window = new long[WINDOW];
        long total, ticks;
        String status = "starting";
        boolean live;

        Probe(int id, boolean source, BlockPos pos, Direction side, long rate) {
            this.id = id;
            this.source = source;
            this.pos = pos;
            this.side = side;
            this.rate = rate;
        }
    }

    private Probes() {}

    static void tick(ServerLevel lvl) {
        if (probes.isEmpty()) return;
        Energy energy = energy();
        for (Probe p : probes) {
            long moved;
            // Ticks without a loaded chunk or with a failing mod are not counted, so they do not dilute the average.
            p.live = false;
            if (!lvl.isLoaded(p.pos)) {
                p.status = "not loaded";
                continue;
            }
            try {
                moved = p.source ? energy.insert(lvl, p.pos, p.side, p.rate) : energy.extract(lvl, p.pos, p.side, p.rate);
            } catch (RuntimeException | LinkageError e) {
                String msg = "error: " + e;
                if (!msg.equals(p.status)) Plener.LOG.warn("Plener: probe {} failed", p.id, e);
                p.status = msg;
                continue;
            }
            p.live = true;
            p.status = moved < 0 ? "no energy storage" : "ok";
            moved = Math.max(moved, 0);
            p.window[(int) (p.ticks % WINDOW)] = moved;
            p.total += moved;
            p.ticks++;
        }
    }

    static JsonObject add(ServerLevel lvl, JsonObject a) {
        Energy energy = energy();
        String kind = a.has("kind") ? a.get("kind").getAsString() : "";
        if (!kind.equals("source") && !kind.equals("sink")) throw new IllegalArgumentException("kind must be source or sink");
        boolean source = kind.equals("source");
        BlockPos pos = Api.loaded(lvl, Api.pos(a));
        long rate = a.has("rate") ? a.get("rate").getAsLong() : Integer.MAX_VALUE;
        if (rate < 1) throw new IllegalArgumentException("rate must be at least 1");
        Direction side = side(a, lvl, pos, source, energy);
        Probe p = new Probe(nextId++, source, pos, side, rate);
        probes.add(p);
        return json(p, energy);
    }

    static JsonArray list() {
        var arr = new JsonArray();
        Energy energy = Plener.energy;
        for (Probe p : probes) arr.add(json(p, energy));
        return arr;
    }

    static JsonObject remove(JsonObject a) {
        Probe p = find(a);
        probes.remove(p);
        var o = new JsonObject();
        o.addProperty("removed", p.id);
        return o;
    }

    static JsonObject reset(JsonObject a) {
        Probe p = find(a);
        p.total = 0;
        p.ticks = 0;
        Arrays.fill(p.window, 0);
        return json(p, Plener.energy);
    }

    private static Direction side(JsonObject a, ServerLevel lvl, BlockPos pos, boolean source, Energy energy) {
        String name = a.has("side") ? a.get("side").getAsString() : "auto";
        if (!name.equals("auto")) {
            Direction d = Direction.byName(name);
            if (d == null) throw new IllegalArgumentException("side must be auto, down, up, north, south, west or east");
            if (!energy.supports(lvl, pos, d, source))
                throw new IllegalArgumentException("the block cannot " + (source ? "receive" : "give") + " energy on side " + name);
            return d;
        }
        for (Direction d : SIDES) if (energy.supports(lvl, pos, d, source)) return d;
        throw new IllegalArgumentException("the block has no side that can " + (source ? "receive" : "give") + " energy");
    }

    private static Probe find(JsonObject a) {
        int id = a.has("id") ? a.get("id").getAsInt() : -1;
        for (Probe p : probes) if (p.id == id) return p;
        throw new IllegalArgumentException("no probe " + id);
    }

    private static Energy energy() {
        if (Plener.energy == null) throw new IllegalArgumentException("energy probes are not supported on this loader yet");
        return Plener.energy;
    }

    private static JsonObject json(Probe p, Energy energy) {
        long sum = 0;
        for (long v : p.window) sum += v;
        long n = Math.min(p.ticks, WINDOW);
        var o = new JsonObject();
        o.addProperty("id", p.id);
        o.addProperty("kind", p.source ? "source" : "sink");
        o.add("pos", Api.posJson(p.pos));
        o.addProperty("side", p.side == null ? "none" : p.side.getName());
        o.addProperty("rate", p.rate);
        o.addProperty("unit", energy.unit());
        o.addProperty("perTick", n == 0 || !p.live ? 0 : (double) sum / n);
        o.addProperty("average", p.ticks == 0 ? 0 : (double) p.total / p.ticks);
        o.addProperty("total", p.total);
        o.addProperty("ticks", p.ticks);
        o.addProperty("status", p.status);
        return o;
    }
}
