package pl.plener.bridge;

import com.mojang.logging.LogUtils;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

@Mod(PlenerBridge.MODID)
public class PlenerBridge {
    public static final String MODID = "plener";
    static final Logger LOG = LogUtils.getLogger();
    static final int PORT = Integer.getInteger("plener.port", 25580);

    private PanelServer http;

    public PlenerBridge(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(this::onStarted);
        NeoForge.EVENT_BUS.addListener(this::onStopping);
    }

    private void onStarted(ServerStartedEvent e) {
        var mc = e.getServer();
        // The test site must stay static: no mobs, weather or day cycle interfering with measurements.
        var rules = mc.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, mc);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, mc);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, mc);
        try {
            http = new PanelServer(mc, PORT);
            http.start();
        } catch (Exception ex) {
            LOG.error("Plener: failed to start the panel on port {}", PORT, ex);
        }
    }

    private void onStopping(ServerStoppingEvent e) {
        if (http != null) http.stop();
    }
}
