package pl.plener.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Map;

/** API commands. Called on the server thread only. */
final class Api {
    private static final int MAX_CLEAR_R = 64, MAX_CLEAR_H = 64;
    private static JsonArray blocksCache;

    private Api() {}

    static JsonElement call(MinecraftServer mc, String path, JsonObject a) {
        ServerLevel lvl = mc.overworld();
        return switch (path) {
            case "/api/blocks" -> blocks();
            case "/api/block" -> describe(lvl.getBlockState(pos(a)));
            case "/api/place" -> place(lvl, a);
            case "/api/rotate" -> rotate(lvl, pos(a));
            case "/api/remove" -> {
                lvl.setBlock(pos(a), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                yield describe(Blocks.AIR.defaultBlockState());
            }
            case "/api/look" -> look(mc);
            case "/api/clear" -> clear(lvl, a);
            case "/api/template/save" -> Templates.save(lvl, a);
            case "/api/template/place" -> Templates.place(lvl, a);
            case "/api/template/list" -> Templates.list(lvl);
            case "/api/probe/add" -> Probes.add(lvl, a);
            case "/api/probe/list" -> Probes.list();
            case "/api/probe/remove" -> Probes.remove(a);
            case "/api/probe/reset" -> Probes.reset(a);
            default -> throw new IllegalArgumentException("unknown command: " + path);
        };
    }

    /** Every registered block (all mods) with the possible values of its state properties. */
    private static JsonArray blocks() {
        if (blocksCache != null) return blocksCache;
        var arr = new JsonArray();
        for (Block b : BuiltInRegistries.BLOCK) {
            var o = new JsonObject();
            o.addProperty("id", BuiltInRegistries.BLOCK.getKey(b).toString());
            var props = new JsonObject();
            for (Property<?> p : b.getStateDefinition().getProperties()) props.add(p.getName(), values(p));
            o.add("props", props);
            arr.add(o);
        }
        return blocksCache = arr;
    }

    private static <T extends Comparable<T>> JsonArray values(Property<T> p) {
        var arr = new JsonArray();
        for (T v : p.getPossibleValues()) arr.add(p.getName(v));
        return arr;
    }

    private static JsonObject describe(BlockState s) {
        var o = new JsonObject();
        o.addProperty("id", BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString());
        var props = new JsonObject();
        for (Map.Entry<Property<?>, Comparable<?>> e : s.getValues().entrySet())
            props.addProperty(e.getKey().getName(), valueName(e.getKey(), e.getValue()));
        o.add("props", props);
        return o;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> String valueName(Property<T> p, Comparable<?> v) {
        return p.getName((T) v);
    }

    private static JsonObject place(ServerLevel lvl, JsonObject a) {
        BlockPos pos = pos(a);
        String id = str(a, "id");
        Block block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(id))
                .orElseThrow(() -> new IllegalArgumentException("unknown block: " + id));
        BlockState s = block.defaultBlockState();
        if (a.has("props")) {
            for (var e : a.getAsJsonObject("props").entrySet()) {
                Property<?> p = block.getStateDefinition().getProperty(e.getKey());
                if (p == null) throw new IllegalArgumentException(id + " has no property " + e.getKey());
                s = with(s, p, e.getValue().getAsString());
            }
        }
        if (!lvl.isLoaded(pos)) throw new IllegalArgumentException("position is not loaded");
        lvl.setBlock(pos, s, Block.UPDATE_ALL);
        placedBy(lvl, pos);
        return describe(lvl.getBlockState(pos));
    }

    private static <T extends Comparable<T>> BlockState with(BlockState s, Property<T> p, String v) {
        T val = p.getValue(v).orElseThrow(
                () -> new IllegalArgumentException("invalid value " + p.getName() + "=" + v));
        return s.setValue(p, val);
    }

    /** Rotates the block 90 degrees clockwise around the vertical axis, like a wrench does. */
    private static JsonObject rotate(ServerLevel lvl, BlockPos pos) {
        BlockState s = lvl.getBlockState(pos);
        BlockState r = s.rotate(Rotation.CLOCKWISE_90);
        if (r != s) lvl.setBlock(pos, r, Block.UPDATE_ALL);
        return describe(lvl.getBlockState(pos));
    }

    /** The block the first player is looking at, and the position next to the hit face. */
    private static JsonObject look(MinecraftServer mc) {
        var players = mc.getPlayerList().getPlayers();
        if (players.isEmpty()) throw new IllegalArgumentException("no player on the server");
        HitResult hit = players.get(0).pick(20, 1f, false);
        if (hit.getType() != HitResult.Type.BLOCK) throw new IllegalArgumentException("player is not looking at a block");
        var bh = (BlockHitResult) hit;
        var o = new JsonObject();
        o.add("pos", posJson(bh.getBlockPos()));
        o.add("adjacent", posJson(bh.getBlockPos().relative(bh.getDirection())));
        o.addProperty("face", bh.getDirection().getName());
        return o;
    }

    /** Clears the box x+-r, z+-r, from y to y+h-1 without dropping items. */
    private static JsonObject clear(ServerLevel lvl, JsonObject a) {
        BlockPos c = pos(a);
        int r = a.has("r") ? a.get("r").getAsInt() : 32, h = a.has("h") ? a.get("h").getAsInt() : 32;
        if (r < 0 || r > MAX_CLEAR_R || h < 1 || h > MAX_CLEAR_H)
            throw new IllegalArgumentException("r must be 0.." + MAX_CLEAR_R + ", h 1.." + MAX_CLEAR_H);
        int n = 0;
        var air = Blocks.AIR.defaultBlockState();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, 0, -r), c.offset(r, h - 1, r))) {
            if (lvl.getBlockState(p).isAir()) continue;
            // No neighbour updates: they would trigger cascades (falling sand, redstone) while clearing.
            lvl.setBlock(p, air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            n++;
        }
        var o = new JsonObject();
        o.addProperty("removed", n);
        return o;
    }

    /**
     * Finishes a placement the way placing the block item does: applies the item's default data to the block entity
     * (Mekanism keeps its default side configuration there) and runs the placement hook (Mekanism multiblocks form from it).
     */
    static void placedBy(ServerLevel lvl, BlockPos pos) {
        BlockState s = lvl.getBlockState(pos);
        if (s.isAir()) return;
        ItemStack stack = new ItemStack(s.getBlock());
        try {
            BlockEntity be = lvl.getBlockEntity(pos);
            if (be != null) Plener.applyItemData.accept(be, stack);
            s.getBlock().setPlacedBy(lvl, pos, s, null, stack);
        } catch (RuntimeException e) {
            // Some mods expect a real player as the placer; the block stays placed without the hook.
            Plener.LOG.debug("Plener: placement hook failed at {}", pos, e);
        }
    }

    static BlockPos pos(JsonObject a) {
        if (!a.has("x") || !a.has("y") || !a.has("z")) throw new IllegalArgumentException("missing x, y, z");
        return new BlockPos(a.get("x").getAsInt(), a.get("y").getAsInt(), a.get("z").getAsInt());
    }

    static JsonObject posJson(BlockPos p) {
        var o = new JsonObject();
        o.addProperty("x", p.getX());
        o.addProperty("y", p.getY());
        o.addProperty("z", p.getZ());
        return o;
    }

    private static String str(JsonObject a, String k) {
        if (!a.has(k)) throw new IllegalArgumentException("missing " + k);
        return a.get(k).getAsString();
    }
}
