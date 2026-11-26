package dev.wiktorfila.filascope.dev;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

public final class Benchmark {
    private static final ThreadMXBean THREAD = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final long[] TIMES = new long[20_000];
    private static final long[] BYTES = new long[TIMES.length];
    private static boolean active;
    private static int count;
    private static long previous;
    private static long previousBytes;

    private Benchmark() {}

    static void start() {
        count = 0;
        previous = 0;
        active = true;
    }

    public static void frame() {
        if (!active || count >= TIMES.length) return;
        long now = System.nanoTime();
        long bytes = THREAD == null ? -1 : THREAD.getCurrentThreadAllocatedBytes();
        if (previous != 0) {
            TIMES[count] = now - previous;
            BYTES[count++] = bytes < 0 ? -1 : bytes - previousBytes;
        }
        previous = now;
        previousBytes = bytes;
    }

    static String stop(String mode) {
        active = false;
        if (count == 0) throw new IllegalStateException("No measured frames");
        Arrays.sort(TIMES, 0, count);
        Arrays.sort(BYTES, 0, count);
        return String.format(Locale.ROOT,
            "%s n=%d frame_ms_p50_p95_p99=%.3f/%.3f/%.3f allocated_B_p50_p95=%d/%d",
            mode, count, rank(TIMES, 50) / 1e6, rank(TIMES, 95) / 1e6, rank(TIMES, 99) / 1e6,
            rank(BYTES, 50), rank(BYTES, 95));
    }

    private static long rank(long[] values, int p) { return values[(count * p + 99) / 100 - 1]; }
}
