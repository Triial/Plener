package pl.plener.bridge;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.slf4j.Logger;

import java.util.function.BiConsumer;

/** Loader-independent entry point. Each loader module calls start and stop from its server lifecycle events. */
public final class Plener {
    public static final String MODID = "plener";
    static final Logger LOG = LogUtils.getLogger();
    private static final int PORT = Integer.getInteger("plener.port", 25580);
    private static final int SITE_CHUNK_RADIUS = 2;

    /** Set by loader entry points that support energy probes. */
    public static Energy energy;

    /** Applies an item's data to a freshly placed block entity. Only game versions with item data components set it. */
    public static BiConsumer<BlockEntity, ItemStack> applyItemData = (be, stack) -> { };

    private static PanelServer http;

    private Plener() {}

    public static void start(MinecraftServer mc) {
        // Never touch a singleplayer world if the mod ends up in a regular game.
        if (!mc.isDedicatedServer()) return;
        PanelServer panel;
        try {
            panel = new PanelServer(mc, PORT);
            panel.start();
        } catch (Exception e) {
            // Leave the world untouched when the panel cannot start (for example the port is busy).
            LOG.error("Plener: failed to start the panel on port {}", PORT, e);
            return;
        }
        http = panel;
        // The test site must stay static: no mobs, weather or day cycle interfering with measurements.
        var rules = mc.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, mc);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, mc);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, mc);
        // Keep the site area running without a player nearby, so machines work while they are measured.
        for (int x = -SITE_CHUNK_RADIUS; x <= SITE_CHUNK_RADIUS; x++)
            for (int z = -SITE_CHUNK_RADIUS; z <= SITE_CHUNK_RADIUS; z++) mc.overworld().setChunkForced(x, z, true);
    }

    /** Called by loader entry points at the end of every server tick. */
    public static void tick(MinecraftServer mc) {
        if (http != null) Probes.tick(mc.overworld());
    }

    public static void stop() {
        if (http != null) http.stop();
        http = null;
    }
}
