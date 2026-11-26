package dev.wiktorfila.filascope.dev;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;

public final class GameplayBenchmark implements ClientModInitializer {
    private static final long SECOND = 1_000_000_000L;
    private final StringBuilder report = new StringBuilder();
    private List<String> modes;
    private boolean baseline;
    private int phase;
    private long phaseStart;
    private boolean measuring;
    private boolean done;

    @Override
    public void onInitializeClient() {
        if (Boolean.getBoolean("filascope.gameplayBenchmark")) ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        if (done || client.level == null || client.player == null || client.gui.screen() != null || client.gui.overlay() != null) return;
        try {
            if (modes == null) {
                baseline = Boolean.getBoolean("filascope.baseline");
                if (baseline == Profiler.client().isPresent()) throw new IllegalStateException("Incorrect mod set");
                modes = schedule(baseline);
                client.options.pauseOnLostFocus = false;
                client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
                client.options.enableVsync().set(false);
                client.options.framerateLimit().set(260);
                var device = RenderSystem.getDevice().getDeviceInfo();
                report.append(device.name()).append(" | ").append(device.backendName()).append(" | ")
                    .append(device.driverInfo()).append(" | ").append(client.getWindow().getWidth()).append('x')
                    .append(client.getWindow().getHeight()).append('\n');
                prepare();
                return;
            }
            long elapsed = System.nanoTime() - phaseStart;
            int warmup = phase == 0 ? 20 : phase < (baseline ? 1 : 4) ? 4 : 2;
            if (!measuring && elapsed >= warmup * SECOND) {
                if (phase >= (baseline ? 1 : 4)) {
                    Benchmark.start();
                    phaseStart = System.nanoTime();
                    measuring = true;
                    return;
                }
                advance(client);
            } else if (measuring && elapsed >= 3 * SECOND) {
                int round = baseline ? phase : (phase - 4) / 4 + 1;
                report.append("round=").append(round).append(' ')
                    .append(Benchmark.stop(modes.get(phase))).append('\n');
                advance(client);
            }
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static List<String> schedule(boolean baseline) {
        if (baseline) return List.of("without-filascope", "without-filascope", "without-filascope");
        var modes = new ArrayList<>(List.of("disabled", "live", "capture", "sampling"));
        Collections.shuffle(modes, new Random(263));
        var schedule = new ArrayList<>(modes); // unmeasured exposure to every mode
        // Balanced crossover. Each mode occupies every position and precedes every other mode once.
        int[] order = {0, 1, 3, 2};
        for (int round = 0; round < 4; round++) {
            for (int index : order) schedule.add(modes.get((index + round) % 4));
        }
        return schedule;
    }

    private void advance(Minecraft client) throws IOException {
        if (++phase == modes.size()) {
            Files.writeString(Path.of("filascope-gameplay.txt"), report);
            done = true;
            client.stop();
        } else {
            prepare();
        }
    }

    private void prepare() throws IOException {
        String mode = modes.get(phase);
        var profiler = Profiler.client().orElse(null);
        if (profiler != null) {
            profiler.stopCapture();
            profiler.configure(new Profiler.Config(!mode.equals("disabled"), 1200, 2400, mode.equals("sampling")));
            if (mode.equals("capture")) profiler.startCapture();
        }
        measuring = false;
        phaseStart = System.nanoTime();
    }
}
