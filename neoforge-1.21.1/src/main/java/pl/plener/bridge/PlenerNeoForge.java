package pl.plener.bridge;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(Plener.MODID)
public class PlenerNeoForge {
    public PlenerNeoForge() {
        Plener.energy = new NeoForgeEnergy();
        Plener.applyItemData = (be, stack) -> be.applyComponentsFromItemStack(stack);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> Plener.start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> Plener.tick(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> Plener.stop());
    }
}
