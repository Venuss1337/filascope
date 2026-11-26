package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filascope.profiling.Profiler;

/**
 * A time-proportional frame-time strip. Each frame occupies its own duration on the horizontal axis, so the
 * strip advances at wall-clock speed whatever the frame rate. Each device-pixel column shows the longest frame
 * it covers and its worst flag, so a single spike is never averaged away. Heights are raw frame times.
 */
final class FrameStrip {
    private float[] columns = new float[0];
    private byte[] flags = new byte[0];
    private boolean[] gaps = new boolean[0];
    private float[] rects = new float[0];
    private int[] colors = new int[0];
    private float windowMaxMs;
    private int frames;
    private double coveredNs;

    /** Aggregates the newest frames into columns. Returns the longest frame in the window in milliseconds. */
    float aggregate(Profiler.FrameBuffer buffer, double windowNs, int columnCount) {
        if (columns.length < columnCount) {
            columns = new float[columnCount];
            flags = new byte[columnCount];
            gaps = new boolean[columnCount];
        }
        java.util.Arrays.fill(columns, 0, columnCount, 0);
        java.util.Arrays.fill(flags, 0, columnCount, (byte) 0);
        java.util.Arrays.fill(gaps, 0, columnCount, false);
        boolean previousWide = false;
        windowMaxMs = 0;
        frames = 0;
        double elapsed = 0;
        double perColumn = windowNs / columnCount;
        for (int i = buffer.size() - 1; i >= 0 && elapsed < windowNs; i--) {
            long duration = buffer.durationNs(i);
            float ms = duration / 1e6f;
            int first = (int) (elapsed / perColumn);
            int last = Math.min(columnCount - 1, (int) Math.ceil((elapsed + duration) / perColumn) - 1);
            // Where two frames are both wide enough to read individually, the column they share becomes a
            // one-pixel separator. Narrow frames never share it, so no spike can hide in a separator.
            boolean wide = last - first >= 3;
            if (wide && previousWide && first < columnCount) gaps[first] = true;
            previousWide = wide;
            for (int column = first; column <= Math.max(first, last) && column < columnCount; column++) {
                if (ms > columns[column]) columns[column] = ms;
                flags[column] |= buffer.flags(i);
            }
            windowMaxMs = Math.max(windowMaxMs, ms);
            elapsed += duration;
            frames++;
        }
        coveredNs = Math.min(elapsed, windowNs);
        return windowMaxMs;
    }

    int frames() { return frames; }
    double coveredNs() { return coveredNs; }

    /** Draws columns aggregated by the last call, newest at the right edge. */
    void draw(Canvas canvas, Rect area, int columnCount, double scaleMs, int base, float alpha) {
        int needed = columnCount * 4;
        if (rects.length < needed) {
            rects = new float[needed];
            colors = new int[columnCount];
        }
        float columnWidth = area.width() / columnCount;
        int count = 0;
        int column = 0;
        while (column < columnCount) {
            float value = columns[column];
            if (value <= 0 || gaps[column]) {
                column++;
                continue;
            }
            byte flag = flags[column];
            int end = column + 1;
            while (end < columnCount && columns[end] == value && flags[end] == flag && !gaps[end]) end++;
            float fraction = (float) Math.min(1, value / scaleMs);
            float height = Math.max(fraction * area.height(), 0.5f);
            int color = (flag & Profiler.FLAG_STUTTER) != 0 ? Theme.STUTTER
                : (flag & Profiler.FLAG_SLOW) != 0 ? Theme.SLOW : base;
            if (value > scaleMs) color |= 0xFF000000;
            float right = area.right() - column * columnWidth;
            float left = area.right() - end * columnWidth;
            int k = count * 4;
            rects[k] = left;
            rects[k + 1] = area.bottom() - height;
            rects[k + 2] = right - left;
            rects[k + 3] = height;
            colors[count++] = Theme.alpha(color, alpha);
            column = end;
        }
        canvas.rectangles(rects, colors, count);
    }

    /** A readable scale: room above the tallest typical frame, at least one 60 Hz frame. */
    static double niceScale(double maxMs) {
        double target = Math.max(maxMs * 1.12, 17.5);
        double[] steps = {20, 25, 35, 50, 70, 100, 150, 200, 300, 500, 750, 1000, 2000, 5000};
        for (double step : steps) if (target <= step) return step;
        return target;
    }
}
