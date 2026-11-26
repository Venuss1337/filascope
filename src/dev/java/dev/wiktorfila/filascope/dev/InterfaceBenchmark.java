package dev.wiktorfila.filascope.dev;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.wiktorfila.filamcui.internal.Backdrop;
import dev.wiktorfila.filamcui.internal.GlyphAtlas;
import dev.wiktorfila.filascope.profiling.Profiler;
import dev.wiktorfila.filascope.ui.ScopeScreen;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;

/**
 * Cost of FilaScope's own interface during stationary local-world play. Every mode records a capture, so the
 * per-frame GUI section times come from identical instrumentation. Modes rotate through four balanced blocks
 * after a warm-up. Reflection that toggles the HUD preference is confined to this development harness.
 */
public final class InterfaceBenchmark implements ClientModInitializer {
    private static final long SECOND = 1_000_000_000L;
    private static final List<String> MODES = List.of("hud-off", "hud", "screen-live", "screen-capture");
    private final StringBuilder report = new StringBuilder();
    private List<String> schedule;
    private int phase;
    private long phaseStart;
    private long firstId;
    private boolean measuring;
    private boolean done;

    @Override
    public void onInitializeClient() {
        if (Boolean.getBoolean("filascope.interfaceBenchmark")) ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        if (done || client.level == null || client.player == null || client.gui.overlay() != null) return;
        var profiler = Profiler.client().orElseThrow();
        try {
            if (schedule == null) {
                var modes = new ArrayList<>(MODES);
                Collections.shuffle(modes, new Random(263));
                schedule = new ArrayList<>(modes);
                int[] order = {0, 1, 3, 2};
                for (int round = 0; round < 4; round++) for (int index : order) schedule.add(modes.get((index + round) % 4));
                client.options.pauseOnLostFocus = false;
                client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
                client.options.enableVsync().set(false);
                client.options.framerateLimit().set(260);
                profiler.configure(new Profiler.Config(true, 1200, 20000, false));
                profiler.startCapture();
                var device = RenderSystem.getDevice().getDeviceInfo();
                report.append(device.name()).append(" | ").append(device.backendName()).append(" | ").append(device.driverInfo())
                    .append(" | ").append(client.getWindow().getWidth()).append('x').append(client.getWindow().getHeight())
                    .append(" | guiScale=").append(client.getWindow().getGuiScale()).append('\n');
                prepare(client);
                return;
            }
            long elapsed = System.nanoTime() - phaseStart;
            int warmup = phase == 0 ? 20 : phase < 4 ? 4 : 2;
            if (!measuring && elapsed >= warmup * SECOND) {
                if (phase >= 4) {
                    Benchmark.start();
                    firstId = profiler.recordedFrames(1).getFirst().id() + 1;
                    phaseStart = System.nanoTime();
                    measuring = true;
                    return;
                }
                advance(client, profiler);
            } else if (measuring && elapsed >= 3 * SECOND) {
                String mode = schedule.get(phase);
                String frames = Benchmark.stop(mode);
                report.append("round=").append((phase - 4) / 4 + 1).append(' ').append(frames).append(' ')
                    .append(sections(profiler)).append(String.format(Locale.ROOT, " backdrop_B=%d glyph_pages=%d%n",
                        Backdrop.estimatedBytes(), GlyphAtlas.pages()));
                advance(client, profiler);
            }
        } catch (IOException | ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** Median and p95 of GUI extraction plus GUI draw per frame in the window, from recorded frames. */
    private String sections(Profiler profiler) {
        long lastId = profiler.recordedFrames(1).getFirst().id();
        var extract = new ArrayList<Long>();
        var draw = new ArrayList<Long>();
        for (long id = Math.max(firstId, lastId - 19_999); id <= lastId; id++) {
            profiler.recordedFrame(id).ifPresent(frame -> {
                long e = 0, d = 0;
                for (var section : frame.sections()) {
                    if (section.section() == Profiler.Section.GUI_EXTRACT) e = section.totalNs();
                    if (section.section() == Profiler.Section.GUI_DRAW) d = section.totalNs();
                }
                extract.add(e);
                draw.add(d);
            });
        }
        return String.format(Locale.ROOT, "gui_extract_us_p50_p95=%.1f/%.1f gui_draw_us_p50_p95=%.1f/%.1f",
            rank(extract, 50) / 1e3, rank(extract, 95) / 1e3, rank(draw, 50) / 1e3, rank(draw, 95) / 1e3);
    }

    private static long rank(List<Long> values, int p) {
        if (values.isEmpty()) return 0;
        long[] sorted = values.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);
        return sorted[(sorted.length * p + 99) / 100 - 1];
    }

    private void advance(Minecraft client, Profiler profiler) throws IOException, ReflectiveOperationException {
        if (++phase == schedule.size()) {
            client.gui.setScreen(null);
            Files.writeString(Path.of("filascope-interface-benchmark.txt"), report);
            done = true;
            client.stop();
        } else {
            prepare(client);
        }
    }

    private void prepare(Minecraft client) throws ReflectiveOperationException {
        String mode = schedule.get(phase);
        setHud(!mode.equals("hud-off"));
        if (mode.startsWith("screen")) {
            var screen = new ScopeScreen(null);
            client.gui.setScreen(screen);
            if (mode.equals("screen-capture")) screen.keyPressed(new KeyEvent(InputConstants.KEY_TAB, 0, 0));
        } else {
            client.gui.setScreen(null);
        }
        measuring = false;
        phaseStart = System.nanoTime();
    }

    private static void setHud(boolean visible) throws ReflectiveOperationException {
        Class<?> owner = Class.forName("dev.wiktorfila.filascope.ui.Interface");
        Method settings = owner.getDeclaredMethod("settings");
        settings.setAccessible(true);
        Object current = settings.invoke(null);
        Method with = current.getClass().getDeclaredMethod("withHudVisible", boolean.class);
        with.setAccessible(true);
        Object next = with.invoke(current, visible);
        Method update = owner.getDeclaredMethod("update", current.getClass());
        update.setAccessible(true);
        update.invoke(null, next);
    }
}
