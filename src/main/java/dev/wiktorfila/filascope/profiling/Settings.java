package dev.wiktorfila.filascope.profiling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

final class Settings {
    private Settings() {}

    static Profiler.Config load(Path path) throws IOException {
        if (!Files.exists(path)) return Profiler.Config.DEFAULT;
        var props = new Properties();
        try (var reader = Files.newBufferedReader(path)) { props.load(reader); }
        var defaults = Profiler.Config.DEFAULT;
        return new Profiler.Config(bool(props, "enabled", defaults.enabled()),
            Integer.parseInt(props.getProperty("historyLimit", Integer.toString(defaults.historyLimit()))),
            Integer.parseInt(props.getProperty("captureLimit", Integer.toString(defaults.captureLimit()))),
            bool(props, "modSampling", defaults.modSampling()));
    }

    static void save(Path path, Profiler.Config config) throws IOException {
        Files.createDirectories(path.getParent());
        var file = Files.createTempFile(path.getParent(), "filascope-", ".tmp");
        try {
            var props = new Properties();
            props.setProperty("enabled", Boolean.toString(config.enabled()));
            props.setProperty("historyLimit", Integer.toString(config.historyLimit()));
            props.setProperty("captureLimit", Integer.toString(config.captureLimit()));
            props.setProperty("modSampling", Boolean.toString(config.modSampling()));
            try (var writer = Files.newBufferedWriter(file)) { props.store(writer, "FilaScope"); }
            try {
                Files.move(file, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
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
