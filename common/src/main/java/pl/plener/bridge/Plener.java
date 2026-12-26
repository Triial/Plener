package pl.plener.bridge;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.slf4j.Logger;

/** Loader-independent entry point. Each loader module calls start and stop from its server lifecycle events. */
public final class Plener {
    public static final String MODID = "plener";
    static final Logger LOG = LogUtils.getLogger();
    private static final int PORT = Integer.getInteger("plener.port", 25580);

    private static PanelServer http;

    private Plener() {}

    public static void start(MinecraftServer mc) {
        // Never touch a singleplayer world if the mod ends up in a regular game.
        if (!mc.isDedicatedServer()) return;
        // The test site must stay static: no mobs, weather or day cycle interfering with measurements.
        var rules = mc.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, mc);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, mc);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, mc);
        try {
            http = new PanelServer(mc, PORT);
            http.start();
        } catch (Exception e) {
            LOG.error("Plener: failed to start the panel on port {}", PORT, e);
        }
    }

    public static void stop() {
        if (http != null) http.stop();
        http = null;
    }
}
