package pl.plener.bridge;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Create stress readings. Read by reflection, so the bridge does not depend on Create; its class and field
 * names are not obfuscated and are the same on 1.20.1 and 1.21.1.
 */
final class Kinetics {
    private static final String KINETIC = "com.simibubi.create.content.kinetics.base.KineticBlockEntity";

    private Kinetics() {}

    /** Speed of the block and the totals of the kinetic network it belongs to, in SU. */
    static JsonObject read(ServerLevel lvl, BlockPos pos) {
        Object be = lvl.getBlockEntity(pos);
        Class<?> c = be == null ? null : be.getClass();
        while (c != null && !c.getName().equals(KINETIC)) c = c.getSuperclass();
        if (c == null) throw new IllegalArgumentException("not a Create kinetic block");
        try {
            var o = new JsonObject();
            o.addProperty("speed", (Float) field(c, be, "speed"));
            o.addProperty("stress", (Float) field(c, be, "stress"));
            o.addProperty("capacity", (Float) field(c, be, "capacity"));
            o.addProperty("overStressed", (Boolean) field(c, be, "overStressed"));
            return o;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("this Create version is not supported: " + e.getMessage());
        }
    }

    private static Object field(Class<?> c, Object be, String name) throws ReflectiveOperationException {
        var f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(be);
    }
}
