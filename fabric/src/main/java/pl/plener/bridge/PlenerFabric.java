package pl.plener.bridge;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public class PlenerFabric implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        // shortcut: item data components (1.20.5+) are not applied on placement; give Fabric 1.21 its own entry point when a pack needs it.
        ServerLifecycleEvents.SERVER_STARTED.register(Plener::start);
        ServerTickEvents.END_SERVER_TICK.register(Plener::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Plener.stop());
    }
}
