package dev.wiktorfila.filascope.client;

import dev.wiktorfila.filascope.profiling.Profiler;
import dev.wiktorfila.filascope.ui.Interface;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

public final class FilaScopeClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> Profiler.startClient());
        Interface.initialize();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Profiler.stopClient());
    }
}
