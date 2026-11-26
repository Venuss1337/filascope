package dev.wiktorfila.filascope.ui;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Presentation preferences, kept apart from profiling configuration in {@code config/filascope-ui.properties}. */
record UiSettings(boolean hudVisible, Corner hudCorner, boolean hudGraph, boolean hudFrameTime, boolean hudTick,
                         boolean hudMemory, Theme.Quality quality, boolean reducedMotion) {
    private static final Logger LOG = LoggerFactory.getLogger("FilaScope");
    static final UiSettings DEFAULT = new UiSettings(true, Corner.TOP_LEFT, true, true, false, false,
        Theme.Quality.FROSTED, false);

    enum Corner {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;

        boolean right() { return this == TOP_RIGHT || this == BOTTOM_RIGHT; }
        boolean bottom() { return this == BOTTOM_LEFT || this == BOTTOM_RIGHT; }
    }

    UiSettings withHudVisible(boolean value) { return new UiSettings(value, hudCorner, hudGraph, hudFrameTime, hudTick, hudMemory, quality, reducedMotion); }
    UiSettings withHudCorner(Corner value) { return new UiSettings(hudVisible, value, hudGraph, hudFrameTime, hudTick, hudMemory, quality, reducedMotion); }
    UiSettings withHudGraph(boolean value) { return new UiSettings(hudVisible, hudCorner, value, hudFrameTime, hudTick, hudMemory, quality, reducedMotion); }
    UiSettings withHudFrameTime(boolean value) { return new UiSettings(hudVisible, hudCorner, hudGraph, value, hudTick, hudMemory, quality, reducedMotion); }
    UiSettings withHudTick(boolean value) { return new UiSettings(hudVisible, hudCorner, hudGraph, hudFrameTime, value, hudMemory, quality, reducedMotion); }
    UiSettings withHudMemory(boolean value) { return new UiSettings(hudVisible, hudCorner, hudGraph, hudFrameTime, hudTick, value, quality, reducedMotion); }
    UiSettings withQuality(Theme.Quality value) { return new UiSettings(hudVisible, hudCorner, hudGraph, hudFrameTime, hudTick, hudMemory, value, reducedMotion); }
    UiSettings withReducedMotion(boolean value) { return new UiSettings(hudVisible, hudCorner, hudGraph, hudFrameTime, hudTick, hudMemory, quality, value); }

    static UiSettings load(Path path) {
        if (!Files.exists(path)) return DEFAULT;
        var props = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            props.load(reader);
            var d = DEFAULT;
            return new UiSettings(bool(props, "hudVisible", d.hudVisible), Corner.valueOf(props.getProperty("hudCorner", d.hudCorner.name())),
                bool(props, "hudGraph", d.hudGraph), bool(props, "hudFrameTime", d.hudFrameTime), bool(props, "hudTick", d.hudTick),
                bool(props, "hudMemory", d.hudMemory), Theme.Quality.valueOf(props.getProperty("quality", d.quality.name())),
                bool(props, "reducedMotion", d.reducedMotion));
        } catch (IOException | IllegalArgumentException failure) {
            LOG.warn("Could not read {}, using default interface settings", path, failure);
            return DEFAULT;
        }
    }

    void save(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        var file = Files.createTempFile(path.getParent(), "filascope-ui-", ".tmp");
        try {
            var props = new Properties();
            props.setProperty("hudVisible", Boolean.toString(hudVisible));
            props.setProperty("hudCorner", hudCorner.name());
            props.setProperty("hudGraph", Boolean.toString(hudGraph));
            props.setProperty("hudFrameTime", Boolean.toString(hudFrameTime));
            props.setProperty("hudTick", Boolean.toString(hudTick));
            props.setProperty("hudMemory", Boolean.toString(hudMemory));
            props.setProperty("quality", quality.name());
            props.setProperty("reducedMotion", Boolean.toString(reducedMotion));
            try (var writer = Files.newBufferedWriter(file)) { props.store(writer, "FilaScope interface"); }
            try {
                Files.move(file, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(file, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static boolean bool(Properties props, String key, boolean fallback) {
        return switch (props.getProperty(key, Boolean.toString(fallback))) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Expected true or false for " + key);
        };
    }
}
