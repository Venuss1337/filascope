package dev.wiktorfila.filascope.dev;

import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.PauseScreen;
import com.mojang.blaze3d.systems.RenderSystem;

public final class ProfilingTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (Boolean.getBoolean("filascope.interfaceTest")) {
            try {
                InterfaceTest.run(context);
                return;
            } catch (java.io.IOException | ReflectiveOperationException failure) {
                throw new IllegalStateException("Interface test failed", failure);
            }
        }
        if (Boolean.getBoolean("filascope.finalValidation")) {
            try {
                FinalValidation.run(context);
                return;
            } catch (Exception failure) {
                throw new IllegalStateException("Final validation failed", failure);
            }
        }
        var report = new StringBuilder();
        var profiler = Profiler.client().orElseThrow();

        TestWorldSave save;
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            world.getConnection().waitForChunksRender();
            context.runOnClient(client -> {
                var device = RenderSystem.getDevice().getDeviceInfo();
                report.append(device.name()).append(" | ").append(device.backendName()).append('\n');
            });
            context.runOnClient(client -> {
                try {
                    profiler.configure(new Profiler.Config(true, 1200, 2400, false));
                } catch (IOException failure) {
                    throw new IllegalStateException(failure);
                }
            });
            verifyWorld(context, profiler, report);
            context.setScreen(() -> new PauseScreen(true));
            context.waitFor(client -> profiler.snapshot().paused());
            context.setScreen(() -> null);
            context.waitFor(client -> !profiler.snapshot().paused());
            report.append("pause-screen lifecycle passed").append('\n');
            context.runOnClient(client -> profiler.startCapture());
        }

        context.waitFor(client -> !profiler.snapshot().inWorld());
        context.runOnClient(client -> {
            if (profiler.captureState() != Profiler.CaptureState.PAUSED)
                throw new AssertionError("Disconnect must pause capture");
        });
        try (var world = save.open()) {
            world.getConnection().waitForChunksRender();
            verifyWorld(context, profiler, report);
        }
        context.runOnClient(client -> {
            try {
                Files.writeString(Path.of("filascope-results.txt"), report);
            } catch (IOException failure) {
                throw new IllegalStateException(failure);
            }
        });
    }

    private static void verifyWorld(ClientGameTestContext context, Profiler profiler, StringBuilder report) {
        context.waitFor(client -> profiler.snapshot().inWorld() && profiler.snapshot().frames().count() >= 3
            && profiler.snapshot().tickSamples() > 0);
        context.runOnClient(client -> {
            profiler.resetCapture();
            for (int i = 0; i < 40; i++) {
                profiler.startCapture();
                profiler.stopCapture();
            }
            profiler.startCapture();
        });
        context.waitFor(client -> !profiler.recordedFrames(1).isEmpty());
        context.runOnClient(client -> profiler.pauseCapture());
        var sample = context.computeOnClient(client -> profiler.recordedFrames(1).getFirst());
        context.waitTicks(3);
        context.runOnClient(client -> {
            if (!sample.equals(profiler.recordedFrames(1).getFirst())) throw new AssertionError("Capture advanced while paused");
            var frame = profiler.recordedFrame(sample.id()).orElseThrow();
            var observed = frame.sections().stream().map(Profiler.SectionTiming::section).toList();
            for (var section : new Profiler.Section[]{Profiler.Section.WORLD, Profiler.Section.ENTITY_SUBMIT,
                Profiler.Section.PARTICLE_SUBMIT, Profiler.Section.GUI_EXTRACT, Profiler.Section.GUI_DRAW}) {
                if (!observed.contains(section)) throw new AssertionError("Missing " + section + " in " + observed);
            }
            if (!FabricLoader.getInstance().isModLoaded("sodium") &&
                (!observed.contains(Profiler.Section.CHUNK_PREPARE) || !observed.contains(Profiler.Section.TERRAIN_UPLOAD)))
                throw new AssertionError("Missing vanilla terrain sections in " + observed);
            report.append("frame=").append(frame).append('\n');
            report.append("rendering=").append(profiler.snapshot().rendering()).append('\n');
            profiler.resumeCapture();
        });
        context.waitFor(client -> profiler.recordedFrames(1).getFirst().id() > sample.id());
        context.runOnClient(client -> profiler.stopCapture());
    }
}
