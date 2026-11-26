package dev.wiktorfila.filascope.profiling;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class ModSampler implements AutoCloseable {
    private static final int CACHE_LIMIT = 512;
    static final String AMBIGUOUS = "";
    private final ScheduledThreadPoolExecutor executor;
    private final AtomicReference<Profiler.Attribution> latest = new AtomicReference<>(Profiler.Attribution.EMPTY);

    ModSampler(Thread client, Map<String, java.util.List<Path>> roots) {
        executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            var thread = new Thread(runnable, "FilaScope sampler");
            thread.setDaemon(true);
            return thread;
        });
        var cache = new LinkedHashMap<String, String>(64, 0.75f, true);
        var counts = new LinkedHashMap<String, Long>();
        long[] totals = new long[3];
        executor.scheduleWithFixedDelay(() -> {
            StackTraceElement[] trace = client.getStackTrace();
            if (trace.length == 0) return;
            String name = trace[0].getClassName();
            String owner;
            try {
                if (!cache.containsKey(name)) {
                    if (cache.size() >= CACHE_LIMIT) cache.pollFirstEntry();
                    cache.put(name, owner(name, roots));
                }
                owner = cache.get(name);
            } catch (RuntimeException unavailable) {
                owner = null;
            }
            totals[0]++;
            if (owner == null) totals[1]++;
            else if (owner.equals(AMBIGUOUS)) totals[2]++;
            else counts.merge(owner, 1L, Long::sum);
            if (totals[0] == 1 || totals[0] % 5 == 0) {
                latest.set(new Profiler.Attribution(true, totals[0], totals[1], totals[2], Map.copyOf(counts)));
            }
        }, 100, 100, TimeUnit.MILLISECONDS);
    }

    static String owner(String binaryName, Map<String, java.util.List<Path>> roots) {
        if (binaryName.startsWith("net.minecraft.") || binaryName.startsWith("com.mojang.")
            || binaryName.startsWith("java.") || binaryName.startsWith("jdk.")
            || binaryName.startsWith("org.lwjgl.") || binaryName.contains("/")) return null;
        String resource = binaryName.replace('.', '/') + ".class";
        String owner = null;
        for (var entry : roots.entrySet()) {
            for (Path root : entry.getValue()) {
                if (Files.isRegularFile(root.resolve(resource))) {
                    if (owner != null) return AMBIGUOUS;
                    owner = entry.getKey();
                    break;
                }
            }
        }
        return owner;
    }

    Profiler.Attribution snapshot() {
        var value = latest.get();
        return value.enabled() ? value : new Profiler.Attribution(true, 0, 0, 0, Map.of());
    }

    @Override
    public void close() { executor.shutdownNow(); }

    boolean awaitTermination() throws InterruptedException { return executor.awaitTermination(2, TimeUnit.SECONDS); }
}
