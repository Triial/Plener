package pl.plener.bridge;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;

@Mod(Plener.MODID)
public class PlenerForge {
    public PlenerForge() {
        Plener.energy = new ForgeEnergy();
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> Plener.start(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) Plener.tick(e.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> Plener.stop());
    }
}
