package pl.plener.bridge;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public class PlenerFabric implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        ServerLifecycleEvents.SERVER_STARTED.register(Plener::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Plener.stop());
    }
}
