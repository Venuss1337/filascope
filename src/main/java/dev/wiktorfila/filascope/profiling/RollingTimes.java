package dev.wiktorfila.filascope.profiling;

import java.util.Arrays;
import java.util.OptionalDouble;

final class RollingTimes {
    private final long[] values;
    private final byte[] flags;
    private final long[] sorted;
    private int next;
    private int size;
    private double sum;
    private int slow;
    private int stutter;

    RollingTimes(int capacity) {
        values = new long[capacity];
        flags = new byte[capacity];
        sorted = new long[capacity];
    }

    void add(long ns) {
        add(ns, (byte) 0);
    }

    void add(long ns, byte flag) {
        if (size == values.length) {
            sum -= values[next];
            count(flags[next], -1);
        } else {
            size++;
        }
        values[next] = ns;
        flags[next] = flag;
        count(flag, 1);
        sum += ns;
        next = (next + 1) % values.length;
    }

    private void count(byte flag, int delta) {
        if ((flag & Profiler.FLAG_SLOW) != 0) slow += delta;
        if ((flag & Profiler.FLAG_STUTTER) != 0) stutter += delta;
    }

    /** Newest entries last. Returns the number written. */
    int copy(long[] durations, byte[] flagsOut) {
        int count = Math.min(size, durations.length);
        int start = (next + values.length - count) % values.length;
        int first = Math.min(values.length - start, count);
        System.arraycopy(values, start, durations, 0, first);
        System.arraycopy(values, 0, durations, first, count - first);
        if (flagsOut != null) {
            System.arraycopy(flags, start, flagsOut, 0, first);
            System.arraycopy(flags, 0, flagsOut, first, count - first);
        }
        return count;
    }

    int size() { return size; }
    double mean() { return size == 0 ? 0 : sum / size; }

    void clear() {
        size = next = 0;
        sum = 0;
        slow = stutter = 0;
    }

    long[] copy(int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative history limit");
        long[] result = new long[Math.min(size, limit)];
        int start = (next + values.length - result.length) % values.length;
        int first = Math.min(values.length - start, result.length);
        System.arraycopy(values, start, result, 0, first);
        System.arraycopy(values, 0, result, first, result.length - first);
        return result;
    }

    Profiler.FrameStats stats() {
        if (size == 0) return Profiler.FrameStats.EMPTY;
        System.arraycopy(values, 0, sorted, 0, size);
        Arrays.sort(sorted, 0, size);
        long latest = values[(next + values.length - 1) % values.length];
        return new Profiler.FrameStats(size, latest, mean(), sorted[0], sorted[size - 1],
            percentile(95, 20), percentile(99, 100), low(100), low(1000), slow, stutter);
    }

    private OptionalDouble percentile(int percent, int minimum) {
        return size < minimum ? OptionalDouble.empty() : OptionalDouble.of(sorted[(size * percent + 99) / 100 - 1]);
    }

    private OptionalDouble low(int denominator) {
        if (size < denominator) return OptionalDouble.empty();
        int count = (size + denominator - 1) / denominator;
        double tail = 0;
        for (int i = size - count; i < size; i++) tail += sorted[i];
        return OptionalDouble.of(1e9 * count / tail);
    }
}
