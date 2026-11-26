package dev.wiktorfila.filascope.profiling;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ProfilerTest {
    @Test
    void nearestRankAndWorstTailFpsUseDefinedSampleCounts() {
        var history = new RollingTimes(1200);
        assertEquals(0, history.stats().count());
        assertTrue(history.stats().currentFps().isEmpty());
        for (int i = 1; i <= 999; i++) history.add(i * 1_000_000L);
        assertTrue(history.stats().pointOnePercentLowFps().isEmpty());
        history.add(1_000_000_000L);
        var stats = history.stats();
        assertEquals(950_000_000, stats.p95Ns().orElseThrow());
        assertEquals(990_000_000, stats.p99Ns().orElseThrow());
        assertEquals(1e9 / 995_500_000, stats.onePercentLowFps().orElseThrow(), 1e-10);
        assertEquals(1, stats.pointOnePercentLowFps().orElseThrow());
        assertEquals(1e9 / 500_500_000, stats.averageFps().orElseThrow(), 1e-10);
    }

    @Test
    void rollingHistoryIsBoundedChronologicalAndDetached() {
        var times = new RollingTimes(3);
        for (int i = 1; i <= 10; i++) times.add(i);
        assertArrayEquals(new long[]{8, 9, 10}, times.copy(100));
        assertEquals(9, times.stats().averageNs());
        assertTrue(times.stats().p95Ns().isEmpty());
        long[] detached = times.copy(2);
        assertArrayEquals(new long[]{9, 10}, detached);
        detached[1] = 999;
        assertEquals(10, times.stats().currentNs());
    }

    @Test
    void sectionsRecordInclusiveDurationsWithoutDoubleCountingRecursion() {
        var frame = new FrameSections();
        frame.reset(100);
        frame.enter(1, 120);
        frame.enter(1, 150);
        frame.enter(2, 151);
        frame.exit(2, 151, 153, true);
        frame.exit(1, 150, 155, true);
        frame.exit(1, 120, 200, true);
        frame.enter(1, 210);
        frame.exit(1, 210, 250, false);
        frame.enter(1, 260);
        frame.exit(1, 260, 270, true);
        assertEquals(20, frame.offsets[1]);
        assertEquals(90, frame.durations[1]);
        assertEquals(2, frame.calls[1]);
        assertEquals(2, frame.durations[2]);
    }

    @Test
    void captureStaysBoundedAndIdsSurviveResetWithoutAliasing() throws Exception {
        var profiler = Profiler.isolated(new Profiler.Config(true, 20, 2, false));
        profiler.startCapture();
        frame(profiler, 10);
        var old = profiler.recordedFrames(1).getFirst().id();
        profiler.pauseCapture();
        frame(profiler, 11);
        assertEquals(old, profiler.recordedFrames(1).getFirst().id());
        profiler.resumeCapture();
        frame(profiler, 12);
        frame(profiler, 13);
        assertTrue(profiler.recordedFrame(old).isEmpty());
        var newest = profiler.recordedFrames(1).getFirst();
        assertEquals(13, profiler.recordedFrame(newest.id()).orElseThrow().summary().durationNs());
        profiler.session(true);
        assertEquals(Profiler.CaptureState.PAUSED, profiler.captureState());
        assertTrue(profiler.recordedFrame(newest.id()).isPresent());
        profiler.configure(new Profiler.Config(true, 30, 4, false));
        profiler.startCapture();
        frame(profiler, 14);
        assertTrue(profiler.recordedFrames(1).getFirst().id() > newest.id());
        assertTrue(profiler.recordedFrame(newest.id()).isEmpty());
        profiler.shutdown();
    }

    @Test
    void defaultCaptureEvictsExactOldestIdsAcrossRepeatedWraps() {
        var capture = new Capture(Profiler.Config.DEFAULT.captureLimit());
        int width = Profiler.Section.values().length;
        long[] offsets = new long[width];
        long[] durations = new long[width];
        int[] calls = new int[width];
        capture.start();
        for (int i = 1; i <= 10_000; i++) capture.add(i, (byte) 0, offsets, durations, calls, -1, -1, -1);
        assertEquals(2400, capture.list(3000).size());
        assertTrue(capture.frame(7600).isEmpty());
        assertEquals(7601, capture.list(3000).getFirst().id());
        assertEquals(10000, capture.frame(10000).orElseThrow().summary().durationNs());
    }

    @Test
    void recordingStartsAtTheNextCompleteFrameAndRetainsRenderingGauges() {
        var profiler = Profiler.isolated(Profiler.Config.DEFAULT);
        long now = System.nanoTime();
        profiler.beginFrame(now, false);
        profiler.startCapture();
        profiler.presented();
        profiler.endFrame(50, now + 50, true);
        assertTrue(profiler.recordedFrames(1).isEmpty());

        profiler.beginFrame(now + 50, false);
        profiler.submittedEntities(7);
        profiler.vanillaTerrain(55, 4);
        profiler.presented();
        profiler.endFrame(100, now + 150, true);
        long id = profiler.recordedFrames(1).getFirst().id();
        assertEquals(new Profiler.Rendering(7, 55, 4), profiler.recordedFrame(id).orElseThrow().rendering());
        profiler.shutdown();
    }

    @Test
    void failedUnpresentedAndTransitionFramesAreDiscardedButSpikesArePreserved() {
        var profiler = Profiler.isolated(new Profiler.Config(true, 100, 100, false));
        profiler.startCapture();
        profiler.beginFrame(0, false);
        profiler.endFrame(10, 10, true);
        profiler.beginFrame(0, false);
        profiler.presented();
        profiler.endFrame(20, 20, false);
        profiler.beginFrame(0, false);
        profiler.session(true);
        profiler.presented();
        profiler.endFrame(30, 30, true);
        assertEquals(0, profiler.frameHistory(100).length);
        profiler.resumeCapture();
        for (int i = 0; i < 25; i++) frame(profiler, 10_000_000);
        frame(profiler, 99_000_000);
        var spike = profiler.recordedFrames(1).getFirst();
        assertTrue(spike.slow());
        assertTrue(spike.stutter());
        assertEquals(99_000_000, spike.durationNs());
        profiler.shutdown();
    }

    @Test
    void snapshotsCanCrossThreadsWhileMutableAccessIsClientConfined() throws Exception {
        var profiler = Profiler.isolated(Profiler.Config.DEFAULT);
        frame(profiler, 123);
        var snapshot = new FutureTask<>(profiler::snapshot);
        Thread.ofPlatform().start(snapshot);
        assertEquals(123, snapshot.get().frames().currentNs());
        var copy = new FutureTask<>(() -> profiler.frameHistory(1));
        Thread.ofPlatform().start(copy);
        assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class, copy::get).getCause());
        profiler.shutdown();
    }

    @Test
    void repeatedSamplerInitializationHasBoundedLifetime() throws Exception {
        for (int i = 0; i < 12; i++) {
            var sampler = new ModSampler(Thread.currentThread(), Map.of());
            sampler.close();
            assertTrue(sampler.awaitTermination());
            var profiler = Profiler.isolated(Profiler.Config.DEFAULT);
            profiler.shutdown();
            assertFalse(profiler.snapshot().enabled());
        }
    }

    @Test
    void duplicateClassResourcesAreAmbiguousAndVanillaIsUnattributed(@TempDir Path temp) throws Exception {
        var a = temp.resolve("a");
        var b = temp.resolve("b");
        for (Path root : List.of(a, b)) {
            Files.createDirectories(root.resolve("sample"));
            Files.createFile(root.resolve("sample/Feature.class"));
        }
        assertEquals("a", ModSampler.owner("sample.Feature", Map.of("a", List.of(a, a))));
        assertEquals(ModSampler.AMBIGUOUS, ModSampler.owner("sample.Feature", Map.of("a", List.of(a), "b", List.of(b))));
        assertNull(ModSampler.owner("net.minecraft.Sample", Map.of("a", List.of(a))));
        assertNull(ModSampler.owner("sample.Absent", Map.of("a", List.of(a))));
    }

    @Test
    void settingsRoundTripAndRejectInvalidInput(@TempDir Path temp) throws Exception {
        var path = temp.resolve("filascope.properties");
        assertEquals(Profiler.Config.DEFAULT, Settings.load(path));
        var config = new Profiler.Config(false, 32, 44, true);
        Settings.save(path, config);
        assertEquals(config, Settings.load(path));
        Files.writeString(path, "enabled=maybe");
        assertThrows(IllegalArgumentException.class, () -> Settings.load(path));
    }

    @Test
    void bufferedReadsCarryFlagsIdsAndWindowCounts() {
        var profiler = Profiler.isolated(new Profiler.Config(true, 30, 8, false));
        var live = new Profiler.FrameBuffer(4);
        var recorded = new Profiler.FrameBuffer(16);
        assertEquals(0, profiler.readHistory(live));
        assertEquals(0, profiler.readCapture(recorded));
        profiler.startCapture();
        for (int i = 0; i < 24; i++) frame(profiler, 10_000_000);
        profiler.interfaceOpen(true);
        frame(profiler, 40_000_000);
        frame(profiler, 120_000_000);
        profiler.interfaceOpen(false);
        frame(profiler, 10_000_000);

        assertEquals(4, profiler.readHistory(live));
        assertEquals(-1, live.id(0));
        assertEquals(10_000_000, live.durationNs(0));
        assertEquals(Profiler.FLAG_SLOW | Profiler.FLAG_INTERFACE, live.flags(1));
        assertEquals(Profiler.FLAG_SLOW | Profiler.FLAG_STUTTER | Profiler.FLAG_INTERFACE, live.flags(2));
        assertEquals(0, live.flags(3));

        assertEquals(8, profiler.readCapture(recorded));
        assertEquals(8, profiler.recordedCount());
        long newest = profiler.recordedFrames(1).getFirst().id();
        assertEquals(newest, recorded.id(7));
        assertEquals(120_000_000, recorded.durationNs(6));
        assertTrue(profiler.recordedFrame(recorded.id(6)).orElseThrow().summary().interfaceOpen());
        assertFalse(profiler.recordedFrame(recorded.id(7)).orElseThrow().summary().interfaceOpen());
        assertThrows(IndexOutOfBoundsException.class, () -> recorded.durationNs(8));

        profiler.shutdown();

        var window = new RollingTimes(3);
        window.add(40_000_000, Profiler.FLAG_SLOW);
        window.add(90_000_000, (byte) (Profiler.FLAG_SLOW | Profiler.FLAG_STUTTER));
        window.add(10_000_000);
        assertEquals(2, window.stats().slowFrames());
        assertEquals(1, window.stats().stutterFrames());
        window.add(10_000_000);
        window.add(10_000_000);
        assertEquals(0, window.stats().slowFrames(), "Evicted frames leave the window counts");
        assertEquals(0, window.stats().stutterFrames());
    }

    private static void frame(Profiler profiler, long duration) {
        assertTrue(profiler.beginFrame(System.nanoTime(), false));
        profiler.presented();
        profiler.endFrame(duration, System.nanoTime(), true);
    }
}
