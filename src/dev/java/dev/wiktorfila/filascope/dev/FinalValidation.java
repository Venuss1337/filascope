package dev.wiktorfila.filascope.dev;

import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.FutureTask;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.loader.api.FabricLoader;

final class FinalValidation {
    private static final Path REPORT = Path.of("final-validation.txt");
    private static final String SODIUM = "sodium";
    private static final String SAMPLER_THREAD = "FilaScope sampler";
    private static final int ROUNDS = 16;
    private static final int CAPACITY = 256;

    private FinalValidation() {}

    static void run(ClientGameTestContext context) throws Exception {
        var profiler = Profiler.client().orElseThrow();
        long start = System.nanoTime();
        Files.writeString(REPORT, "");
        context.runOnClient(client -> {
            client.options.framerateLimit().set(260);
            client.options.enableVsync().set(false);
            client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
            client.options.pauseOnLostFocus = false;
        });
        TestWorldSave save;
        var levels = new ArrayList<WeakReference<?>>();
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            world.getConnection().waitForChunksRender();
            attribution(context, profiler);
            levels.add(context.computeOnClient(client -> new WeakReference<>(client.level)));
        }
        context.waitFor(client -> !profiler.snapshot().inWorld());
        for (int round = 1; round <= ROUNDS; round++) {
            int retained;
            try (var world = save.open()) {
                world.getConnection().waitForChunksRender();
                levels.add(context.computeOnClient(client -> new WeakReference<>(client.level)));
                configure(context, profiler, true);
                for (int capture = 0; capture < 12; capture++) {
                    context.runOnClient(client -> profiler.startCapture());
                    context.waitTicks(4);
                    context.runOnClient(client -> {
                        if (profiler.recordedFrames(1).isEmpty()) throw new AssertionError("Empty capture");
                        profiler.stopCapture();
                    });
                }
                context.runOnClient(client -> profiler.startCapture());
                context.waitFor(client -> !profiler.recordedFrames(1).isEmpty());
                boolean fillRing = round == 1;
                long first = context.computeOnClient(client -> profiler.recordedFrames(1).getFirst().id());
                if (fillRing) {
                    for (int attempt = 0; attempt < 10; attempt++) {
                        context.waitTicks(40);
                        if (context.computeOnClient(client -> profiler.recordedFrames(1).getFirst().id()) >= first + CAPACITY) break;
                    }
                } else {
                    context.waitTicks(26);
                }
                retained = context.computeOnClient(client -> profiler.recordedFrames(CAPACITY + 1).size());
                context.runOnClient(client -> {
                    if (retained < 1 || retained > CAPACITY
                        || fillRing && (retained != CAPACITY || profiler.recordedFrame(first).isPresent())) {
                        throw new AssertionError("Capture storage bound or eviction violated");
                    }
                });
                context.waitFor(client -> profiler.attribution().samples() > 0);
            }

            context.waitFor(client -> !profiler.snapshot().inWorld());
            context.runOnClient(client -> {
                int afterDisconnect = profiler.recordedFrames(CAPACITY + 1).size();
                if (profiler.captureState() != Profiler.CaptureState.PAUSED
                    || afterDisconnect < retained || afterDisconnect > CAPACITY) {
                    throw new AssertionError("Disconnect must pause and retain the bounded capture");
                }
                profiler.resetCapture();
            });
            configure(context, profiler, false);
            context.waitFor(client -> samplerThreads() == 0);
            long heap = checkpoint();
            long alive = levels.stream().filter(ref -> ref.get() != null).count();
            append("round=%d retained=%d heap=%d liveClosedLevels=%d samplerThreads=%d elapsedSeconds=%.2f"
                .formatted(round, retained, heap, alive, samplerThreads(), (System.nanoTime() - start) / 1e9));
        }
    }

    private static void attribution(ClientGameTestContext context, Profiler profiler) throws Exception {
        if (!FabricLoader.getInstance().isModLoaded(SODIUM)) throw new AssertionError("Install Sodium in the validation run directory");
        Thread client = context.computeOnClient(ignored -> Thread.currentThread());
        var ordinary = new FutureTask<>(() -> {
            var leaves = new HashMap<String, Integer>();
            for (int i = 0; i < 25; i++) {
                var stack = client.getStackTrace();
                if (stack.length != 0) leaves.merge(stack[0].getClassName(), 1, Integer::sum);
                Thread.sleep(100);
            }
            return leaves;
        });
        configure(context, profiler, true);
        Thread.ofPlatform().daemon().start(ordinary);
        context.waitFor(ignored -> ordinary.isDone(), 250);
        append("ordinaryLeafClasses=" + ordinary.get());
        append("ordinaryAttribution=" + profiler.attribution());
        configure(context, profiler, false);
        context.waitFor(ignored -> samplerThreads() == 0);
        configure(context, profiler, true);

        var sort = Class.forName("net.caffeinemc.mods.sodium.client.util.sorting.RadixSort")
            .getMethod("sortIndirect", int[].class, int[].class, boolean.class);
        var origin = sort.getDeclaringClass().getProtectionDomain().getCodeSource().getLocation();
        int[] order = new int[1 << 16];
        int[] keys = new java.util.Random(263).ints(order.length).toArray();
        for (int i = 0; i < order.length; i++) order[i] = i;
        Object[] arguments = {order, keys, true};
        context.runOnClient(ignored -> {
            long finish = System.nanoTime() + 5_000_000_000L;
            do {
                sort.invoke(null, arguments);
            } while (System.nanoTime() - finish < 0);
        });
        var result = profiler.attribution();
        long owned = result.byMod().getOrDefault(SODIUM, 0L);
        append("workloadOrigin=" + origin);
        append("workloadAttribution=" + result);
        if (!result.sufficient() || owned < 20 || owned * 2 < result.samples()) {
            throw new AssertionError("Sodium workload attribution failed: " + result);
        }
        configure(context, profiler, false);
    }

    private static void configure(ClientGameTestContext context, Profiler profiler, boolean sampling) throws IOException {
        context.runOnClient(client -> profiler.configure(new Profiler.Config(true, 1200, CAPACITY, sampling)));
    }

    private static long samplerThreads() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals(SAMPLER_THREAD)).count();
    }

    private static long checkpoint() throws InterruptedException {
        System.gc();
        Thread.sleep(100);
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static void append(String line) throws IOException {
        Files.writeString(REPORT, line + System.lineSeparator(), java.nio.file.StandardOpenOption.APPEND);
    }
}
