package dev.wiktorfila.filascope.profiling;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

final class Capture {
    private static final Profiler.Section[] SECTIONS = Profiler.Section.values();
    private static final int WIDTH = SECTIONS.length;
    private final int capacity;
    private long[] times;
    private long[] offsets;
    private long[] durations;
    private int[] calls;
    private byte[] flags;
    private int[] rendering;
    private int next;
    private int size;
    private long nextId = 1;
    private Profiler.CaptureState state = Profiler.CaptureState.STOPPED;

    Capture(int capacity) {
        this.capacity = capacity;
    }

    private void allocate() {
        if (times != null) return;
        times = new long[capacity];
        flags = new byte[capacity];
        rendering = new int[capacity * 3];
        offsets = new long[capacity * WIDTH];
        durations = new long[capacity * WIDTH];
        calls = new int[capacity * WIDTH];
    }

    void start() {
        allocate();
        reset();
        state = Profiler.CaptureState.RECORDING;
    }
    void pause() { if (state == Profiler.CaptureState.RECORDING) state = Profiler.CaptureState.PAUSED; }
    void resume() { if (state == Profiler.CaptureState.PAUSED) state = Profiler.CaptureState.RECORDING; }
    void stop() { state = Profiler.CaptureState.STOPPED; }
    void reset() { next = size = 0; stop(); }
    Profiler.CaptureState state() { return state; }

    long nextId() { return nextId; }

    void continueIds(long id) { nextId = id; }

    void add(long time, byte flag, long[] frameOffsets, long[] frameDurations, int[] frameCalls, int entities, int sections, int queue) {
        if (state != Profiler.CaptureState.RECORDING) return;
        times[next] = time;
        flags[next] = flag;
        rendering[next * 3] = entities;
        rendering[next * 3 + 1] = sections;
        rendering[next * 3 + 2] = queue;
        int offset = next * WIDTH;
        System.arraycopy(frameOffsets, 0, offsets, offset, WIDTH);
        System.arraycopy(frameDurations, 0, durations, offset, WIDTH);
        System.arraycopy(frameCalls, 0, calls, offset, WIDTH);
        next = (next + 1) % times.length;
        size = Math.min(size + 1, times.length);
        nextId++;
    }

    List<Profiler.FrameSummary> list(int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative capture limit");
        int count = Math.min(size, limit);
        var result = new ArrayList<Profiler.FrameSummary>(count);
        for (long id = nextId - count; id < nextId; id++) result.add(summary(id, index(id)));
        return List.copyOf(result);
    }

    Optional<Profiler.RecordedFrame> frame(long id) {
        if (id < nextId - size || id >= nextId) return Optional.empty();
        int index = index(id);
        var sections = new ArrayList<Profiler.SectionTiming>(WIDTH);
        for (var section : SECTIONS) {
            int i = index * WIDTH + section.ordinal();
            if (calls[i] != 0) sections.add(new Profiler.SectionTiming(section, offsets[i], durations[i], calls[i]));
        }
        return Optional.of(new Profiler.RecordedFrame(summary(id, index), sections,
            new Profiler.Rendering(rendering[index * 3], rendering[index * 3 + 1], rendering[index * 3 + 2])));
    }

    int size() { return size; }

    /** Copies the newest frames, oldest first. Returns the first copied ID, or the next ID when empty. */
    long copy(long[] durations, byte[] flagsOut, int[] count) {
        int n = times == null ? 0 : Math.min(size, durations.length);
        for (int i = 0; i < n; i++) {
            int index = index(nextId - n + i);
            durations[i] = times[index];
            if (flagsOut != null) flagsOut[i] = flags[index];
        }
        count[0] = n;
        return nextId - n;
    }

    private int index(long id) {
        return (next + times.length - (int) (nextId - id)) % times.length;
    }

    private Profiler.FrameSummary summary(long id, int index) {
        byte flag = flags[index];
        return new Profiler.FrameSummary(id, times[index], (flag & Profiler.FLAG_SLOW) != 0, (flag & Profiler.FLAG_STUTTER) != 0,
            (flag & Profiler.FLAG_INTERFACE) != 0);
    }
}
