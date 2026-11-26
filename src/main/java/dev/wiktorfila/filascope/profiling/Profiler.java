package dev.wiktorfila.filascope.profiling;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-thread controls and bounded history. Snapshot and attribution can be read from any thread. */
public final class Profiler {
    private static final Logger LOG = LoggerFactory.getLogger("FilaScope");
    private static final long REFRESH_NS = 250_000_000;
    /** A frame at least this long is slow. */
    public static final long SLOW_NS = 33_333_334;
    /** A stutter is at least this long and at least twice the preceding rolling mean, after 20 frames. */
    public static final long STUTTER_NS = 50_000_000;
    public static final byte FLAG_SLOW = 1;
    public static final byte FLAG_STUTTER = 2;
    /** FilaScope's own interface was open at the start or end of the frame. */
    public static final byte FLAG_INTERFACE = 4;
    private static volatile Profiler instance;

    public enum Section { CLIENT_TICK, WORLD, ENTITY_SUBMIT, PARTICLE_SUBMIT, CHUNK_PREPARE, TERRAIN_UPLOAD, GUI_EXTRACT, GUI_DRAW }
    public enum CaptureState { STOPPED, RECORDING, PAUSED }

    public record Config(boolean enabled, int historyLimit, int captureLimit, boolean modSampling) {
        public static final Config DEFAULT = new Config(true, 1200, 2400, false);

        public Config {
            if (historyLimit < 20 || historyLimit > 4096 || captureLimit < 1 || captureLimit > 20000) {
                throw new IllegalArgumentException("History limit 20–4096, capture limit 1–20000");
            }
        }
    }

    /** Window statistics. Slow and stutter counts cover frames currently in the window. */
    public record FrameStats(int count, long currentNs, double averageNs, long minNs, long maxNs,
                             OptionalDouble p95Ns, OptionalDouble p99Ns, OptionalDouble onePercentLowFps,
                             OptionalDouble pointOnePercentLowFps, int slowFrames, int stutterFrames) {
        static final FrameStats EMPTY = new FrameStats(0, 0, 0, 0, 0, OptionalDouble.empty(), OptionalDouble.empty(),
            OptionalDouble.empty(), OptionalDouble.empty(), 0, 0);

        public OptionalDouble currentFps() { return count == 0 ? OptionalDouble.empty() : OptionalDouble.of(1e9 / currentNs); }
        public OptionalDouble averageFps() { return count == 0 ? OptionalDouble.empty() : OptionalDouble.of(1e9 / averageNs); }
    }

    public record SectionTiming(Section section, long firstOffsetNs, long totalNs, int calls) {}
    public record FrameSummary(long id, long durationNs, boolean slow, boolean stutter, boolean interfaceOpen) {}

    /**
     * Reusable, client-thread destination for history and capture reads. Entries are oldest first.
     * Flags combine {@link #FLAG_SLOW}, {@link #FLAG_STUTTER} and {@link #FLAG_INTERFACE}.
     */
    public static final class FrameBuffer {
        private final long[] durations;
        private final byte[] flags;
        private final int[] count = new int[1];
        private int size;
        private long firstId = -1;

        public FrameBuffer(int capacity) {
            if (capacity < 1) throw new IllegalArgumentException("Capacity must be positive");
            durations = new long[capacity];
            flags = new byte[capacity];
        }

        public int capacity() { return durations.length; }
        public int size() { return size; }
        public long durationNs(int index) { return durations[Objects.checkIndex(index, size)]; }
        public byte flags(int index) { return flags[Objects.checkIndex(index, size)]; }
        /** Capture IDs are consecutive. Live history has no IDs and reports -1. */
        public long id(int index) { Objects.checkIndex(index, size); return firstId < 0 ? -1 : firstId + index; }
        public long firstId() { return firstId; }
    }
    public record RecordedFrame(FrameSummary summary, List<SectionTiming> sections, Rendering rendering) {
        public RecordedFrame { sections = List.copyOf(sections); }
    }
    public record Rendering(int submittedEntities, int vanillaVisibleSections, int vanillaChunkQueue) {
        static final Rendering UNKNOWN = new Rendering(-1, -1, -1);
    }
    public record Memory(long heapUsedBytes, long heapMaxBytes, long gcCollections, long gcElapsedMillis) {
        static final Memory UNKNOWN = new Memory(-1, -1, -1, -1);
    }
    public record Snapshot(boolean enabled, boolean inWorld, boolean paused, long sampledAtNs, FrameStats frames, int tickSamples,
                           long latestTickNs, double averageTickNs, boolean latestSlow, boolean latestStutter,
                           List<SectionTiming> latestSections, Rendering rendering, Memory memory) {
        public Snapshot { latestSections = List.copyOf(latestSections); }
    }
    /** A Fabric mod. The parent names the containing mod for nested modules, such as those in Fabric API. */
    public record InstalledMod(String id, String name, String version, String description, Optional<String> parent) {}
    public record Attribution(boolean enabled, long samples, long unattributed, long ambiguous, Map<String, Long> byMod) {
        static final Attribution EMPTY = new Attribution(false, 0, 0, 0, Map.of());
        public Attribution { byMod = Map.copyOf(byMod); }
        public boolean sufficient() { return samples >= 30; }
    }

    private final Thread owner;
    private final boolean vanillaTerrainAvailable;
    private final Path path;
    private final java.lang.management.MemoryMXBean heap = ManagementFactory.getMemoryMXBean();
    private final List<java.lang.management.GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
    private final List<InstalledMod> mods;
    private final Map<String, List<Path>> roots;
    private final FrameSections sections = new FrameSections();
    private volatile Config config;
    private volatile Snapshot snapshot;
    private volatile ModSampler sampler;
    private RollingTimes frames;
    private RollingTimes ticks;
    private Capture capture;
    private boolean inWorld;
    private boolean paused;
    private boolean openFrame;
    private boolean discard;
    private boolean presented;
    private boolean closed;
    private boolean interfaceOpen;
    private boolean frameInterface;
    private long latestTick;
    private long captureEpoch;
    private long frameCaptureEpoch;
    private long nextRefresh;
    private int entities, visible, chunkQueue;

    private Profiler(Thread owner, Path path, Config config, List<InstalledMod> mods, Map<String, List<Path>> roots, boolean vanillaTerrainAvailable) {
        this.owner = owner;
        this.vanillaTerrainAvailable = vanillaTerrainAvailable;
        this.path = path;
        this.mods = mods;
        this.roots = roots;
        this.config = config;
        frames = new RollingTimes(config.historyLimit());
        ticks = new RollingTimes(config.historyLimit());
        capture = new Capture(config.captureLimit());
        snapshot = emptySnapshot();
        restartSampler();
    }

    public static Optional<Profiler> client() { return Optional.ofNullable(instance); }

    public static void startClient() {
        if (instance != null) return;
        var loader = FabricLoader.getInstance();
        var path = loader.getConfigDir().resolve("filascope.properties");
        Config config;
        try {
            config = Settings.load(path);
        } catch (IOException | IllegalArgumentException failure) {
            LOG.warn("Could not read {}, using defaults", path, failure);
            config = Config.DEFAULT;
        }
        var mods = new ArrayList<InstalledMod>();
        var roots = new LinkedHashMap<String, List<Path>>();
        for (var mod : loader.getAllMods()) {
            var metadata = mod.getMetadata();
            mods.add(new InstalledMod(metadata.getId(), metadata.getName(), metadata.getVersion().getFriendlyString(), metadata.getDescription(),
                mod.getContainingMod().map(parent -> parent.getMetadata().getId())));
            if (!metadata.getType().equals("builtin")) roots.put(metadata.getId(), List.copyOf(mod.getRootPaths()));
        }
        mods.sort(Comparator.comparing(InstalledMod::id));
        instance = new Profiler(Thread.currentThread(), path, config, List.copyOf(mods), Map.copyOf(roots), !loader.isModLoaded("sodium"));
    }

    static Profiler isolated(Config config) {
        return new Profiler(Thread.currentThread(), null, config, List.of(), Map.of(), true);
    }

    public static void stopClient() {
        var profiler = instance;
        instance = null;
        if (profiler != null) profiler.shutdown();
    }

    void shutdown() {
        owned();
        closed = true;
        stopSampler();
        capture = new Capture(config.captureLimit());
        clearLive();
    }

    public Config config() { return config; }
    public Snapshot snapshot() { return snapshot; }
    public Attribution attribution() {
        ModSampler current = sampler;
        return current == null ? Attribution.EMPTY : current.snapshot();
    }
    public List<InstalledMod> installedMods() { return mods; }
    public long[] frameHistory(int limit) { owned(); return frames.copy(limit); }
    public long[] tickHistory(int limit) { owned(); return ticks.copy(limit); }
    public CaptureState captureState() { owned(); return capture.state(); }
    public List<FrameSummary> recordedFrames(int limit) { owned(); return capture.list(limit); }
    public Optional<RecordedFrame> recordedFrame(long id) { owned(); return capture.frame(id); }
    public int recordedCount() { owned(); return capture.size(); }

    /** Fills the buffer with the newest live frames. Returns the number copied. */
    public int readHistory(FrameBuffer buffer) {
        owned();
        buffer.size = frames.copy(buffer.durations, buffer.flags);
        buffer.firstId = -1;
        return buffer.size;
    }

    /** Fills the buffer with the newest captured frames and their IDs. Returns the number copied. */
    public int readCapture(FrameBuffer buffer) {
        owned();
        buffer.firstId = capture.copy(buffer.durations, buffer.flags, buffer.count);
        buffer.size = buffer.count[0];
        return buffer.size;
    }

    /** Marks subsequent frames as measured with FilaScope's own interface open. */
    public void interfaceOpen(boolean open) { owned(); interfaceOpen = open; }

    public void startCapture() {
        owned();
        if (!config.enabled()) throw new IllegalStateException("Enable profiling before capturing");
        captureEpoch++;
        capture.start();
    }
    public void pauseCapture() { owned(); if (capture.state() == CaptureState.RECORDING) captureEpoch++; capture.pause(); }
    public void resumeCapture() { owned(); if (config.enabled()) capture.resume(); }
    public void stopCapture() { owned(); captureEpoch++; capture.stop(); }
    public void resetCapture() { owned(); captureEpoch++; capture.reset(); }

    /** Persists first. A failed settings write leaves the current configuration intact. */
    public void configure(Config next) throws IOException {
        owned();
        java.util.Objects.requireNonNull(next);
        if (path != null) Settings.save(path, next);
        var previous = config;
        if (next.historyLimit() != previous.historyLimit()) {
            frames = new RollingTimes(next.historyLimit());
            ticks = new RollingTimes(next.historyLimit());
            clearLive();
        }
        if (next.captureLimit() != previous.captureLimit()) {
            captureEpoch++;
            long id = capture.nextId();
            capture = new Capture(next.captureLimit());
            capture.continueIds(id);
        }
        config = next;
        if (previous.enabled() != next.enabled()) {
            capture.pause();
            clearLive();
        }
        if (previous.modSampling() != next.modSampling() || previous.enabled() != next.enabled()) restartSampler();
        snapshot = new Snapshot(next.enabled(), inWorld, paused, snapshot.sampledAtNs(), snapshot.frames(), ticks.size(), latestTick, ticks.mean(),
            snapshot.latestSlow(), snapshot.latestStutter(), snapshot.latestSections(), snapshot.rendering(), snapshot.memory());
    }

    public void session(boolean inWorld) {
        owned();
        this.inWorld = inWorld;
        capture.pause();
        clearLive();
        restartSampler();
    }

    private void clearLive() {
        frames.clear();
        ticks.clear();
        latestTick = 0;
        discard = true;
        nextRefresh = 0;
        snapshot = emptySnapshot();
    }

    private Snapshot emptySnapshot() {
        return new Snapshot(!closed && config.enabled(), inWorld, paused, 0, FrameStats.EMPTY, 0, 0, 0, false, false,
            List.of(), Rendering.UNKNOWN, Memory.UNKNOWN);
    }

    private void stopSampler() {
        var old = sampler;
        sampler = null;
        if (old != null) old.close();
    }

    private void restartSampler() {
        stopSampler();
        if (!closed && config.enabled() && config.modSampling()) sampler = new ModSampler(owner, roots);
    }

    private void owned() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("FilaScope operation requires the client thread");
        if (closed) throw new IllegalStateException("Profiler is closed");
    }

    // Instrumentation entry points. Disabled collection skips clock reads and storage.
    public static Profiler active() {
        var current = instance;
        return current != null && current.config.enabled() && current.owner == Thread.currentThread() ? current : null;
    }

    public static Profiler inFrame() {
        var current = instance;
        return current != null && current.owner == Thread.currentThread() && current.openFrame ? current : null;
    }

    public boolean beginFrame(long now, boolean paused) {
        if (openFrame) return false;
        openFrame = true;
        discard = presented = false;
        frameCaptureEpoch = capture.state() == CaptureState.RECORDING ? captureEpoch : -1;
        frameInterface = interfaceOpen;
        this.paused = paused;
        entities = visible = chunkQueue = -1;
        sections.reset(now);
        return true;
    }

    public void presented() { presented = true; }

    public void endFrame(long elapsed, long now, boolean succeeded) {
        openFrame = false;
        if (!presented || !succeeded || discard || elapsed <= 0) return;
        boolean slow = elapsed >= SLOW_NS;
        boolean stutter = elapsed >= STUTTER_NS && frames.size() >= 20 && elapsed >= 2 * frames.mean();
        byte flag = (byte) ((slow ? FLAG_SLOW : 0) | (stutter ? FLAG_STUTTER : 0) | (frameInterface || interfaceOpen ? FLAG_INTERFACE : 0));
        frames.add(elapsed, flag);
        if (frameCaptureEpoch == captureEpoch) {
            capture.add(elapsed, flag, sections.offsets, sections.durations, sections.calls, entities, visible, chunkQueue);
        }
        if (nextRefresh == 0 || now - nextRefresh >= 0) {
            nextRefresh = now + REFRESH_NS;
            var current = new ArrayList<SectionTiming>();
            for (var section : Section.values()) {
                int i = section.ordinal();
                if (sections.calls[i] > 0) current.add(new SectionTiming(section, sections.offsets[i], sections.durations[i], sections.calls[i]));
            }
            snapshot = new Snapshot(true, inWorld, paused, now, frames.stats(), ticks.size(), latestTick, ticks.mean(), slow,
                stutter, current, new Rendering(entities, visible, chunkQueue), memory());
        }
    }

    public long enter(Section section) {
        long now = System.nanoTime();
        sections.enter(section.ordinal(), now);
        return now;
    }

    public void exit(Section section, long start, boolean succeeded) {
        long now = System.nanoTime();
        boolean counted = sections.exit(section.ordinal(), start, now, succeeded);
        if (section == Section.CLIENT_TICK && counted && !discard) {
            latestTick = now - start;
            if (latestTick > 0) ticks.add(latestTick);
        }
    }

    public void submittedEntities(int count) { entities = count; }
    public boolean recordsVanillaTerrain() { return vanillaTerrainAvailable; }
    public void vanillaTerrain(int visible, int queue) { this.visible = visible; chunkQueue = queue; }

    private Memory memory() {
        var usage = heap.getHeapMemoryUsage();
        long count = -1, elapsed = -1;
        for (var collector : collectors) {
            long c = collector.getCollectionCount();
            long ms = collector.getCollectionTime();
            if (c >= 0) count = Math.max(0, count) + c;
            if (ms >= 0) elapsed = Math.max(0, elapsed) + ms;
        }
        return new Memory(usage.getUsed(), usage.getMax(), count, elapsed);
    }
}
