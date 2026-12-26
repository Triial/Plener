package pl.plener.bridge;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@Mod(Plener.MODID)
public class PlenerNeoForge {
    public PlenerNeoForge() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> Plener.start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> Plener.stop());
    }
}
