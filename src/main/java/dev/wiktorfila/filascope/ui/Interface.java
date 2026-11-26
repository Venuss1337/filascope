package dev.wiktorfila.filascope.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-lifetime interface state: preferences, key mappings and the HUD. Screens are created per opening. */
public final class Interface {
    private static final Logger LOG = LoggerFactory.getLogger("FilaScope");
    private static Path path;
    private static UiSettings settings = UiSettings.DEFAULT;
    static KeyMapping openKey;
    static KeyMapping hudKey;
    static KeyMapping captureKey;

    private Interface() {}

    public static void initialize() {
        path = FabricLoader.getInstance().getConfigDir().resolve("filascope-ui.properties");
        settings = UiSettings.load(path);
        Anim.reduced = settings.reducedMotion();
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("filascope", "filascope"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.filascope.open", InputConstants.KEY_F6, category));
        hudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.filascope.hud", InputConstants.KEY_F7, category));
        captureKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.filascope.capture", InputConstants.UNKNOWN.getValue(), category));
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("filascope", "hud"), new Hud());
        ClientTickEvents.END_CLIENT_TICK.register(Interface::tick);
    }

    private static void tick(Minecraft client) {
        while (openKey.consumeClick()) {
            if (!(client.gui.screen() instanceof ScopeScreen)) client.gui.setScreen(new ScopeScreen(client.gui.screen()));
        }
        while (hudKey.consumeClick()) update(settings.withHudVisible(!settings.hudVisible()));
        while (captureKey.consumeClick()) toggleCapture();
    }

    /** Starts a new capture, or stops the current one. Returns false when profiling is off. */
    static boolean toggleCapture() {
        var profiler = Profiler.client().orElse(null);
        if (profiler == null || !profiler.config().enabled()) return false;
        if (profiler.captureState() == Profiler.CaptureState.RECORDING) profiler.stopCapture();
        else profiler.startCapture();
        return true;
    }

    static UiSettings settings() {
        return settings;
    }

    /** Applies immediately and persists. Returns false if the file could not be written. */
    static boolean update(UiSettings next) {
        settings = next;
        Anim.reduced = next.reducedMotion();
        try {
            if (path != null) next.save(path);
            return true;
        } catch (IOException failure) {
            LOG.warn("Could not save {}", path, failure);
            return false;
        }
    }
}
