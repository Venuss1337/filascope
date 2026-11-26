package dev.wiktorfila.filascope.profiling;

import java.util.Arrays;

final class FrameSections {
    private static final int SIZE = Profiler.Section.values().length;
    final long[] offsets = new long[SIZE];
    final long[] durations = new long[SIZE];
    final int[] calls = new int[SIZE];
    private final int[] depth = new int[SIZE];
    private long frameStart;

    void reset(long frameStart) {
        this.frameStart = frameStart;
        Arrays.fill(durations, 0);
        Arrays.fill(calls, 0);
        Arrays.fill(depth, 0);
    }

    void enter(int section, long now) {
        if (depth[section]++ == 0 && calls[section] == 0) offsets[section] = now - frameStart;
    }

    boolean exit(int section, long start, long end, boolean completed) {
        if (--depth[section] == 0 && completed) {
            if (calls[section] == 0) offsets[section] = start - frameStart;
            durations[section] += end - start;
            calls[section]++;
            return true;
        }
        return false;
    }
}
