package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;

/** Live overview of the rolling window: frame rate, the frame-time strip and grouped readings. */
final class LiveView extends View {
    private static final double WINDOW_NS = 5e9;
    private final Profiler.FrameBuffer buffer = new Profiler.FrameBuffer(4096);
    private final FrameStrip strip = new FrameStrip();
    private final Anim scale = new Anim(35, Anim.Character.FLOW);
    private final Anim avgFps = new Anim(0, Anim.Character.SETTLE);
    private final Anim low1 = new Anim(0, Anim.Character.SETTLE);
    private final Anim low01 = new Anim(0, Anim.Character.SETTLE);
    private final Anim current = new Anim(0, Anim.Character.SETTLE);
    private final Anim average = new Anim(0, Anim.Character.SETTLE);
    private final Anim p95 = new Anim(0, Anim.Character.SETTLE);
    private final Anim p99 = new Anim(0, Anim.Character.SETTLE);
    private final Anim max = new Anim(0, Anim.Character.SETTLE);
    private final Anim tickAverage = new Anim(0, Anim.Character.SETTLE);
    private final Anim tickLatest = new Anim(0, Anim.Character.SETTLE);
    private final Anim heapUsed = new Anim(0, Anim.Character.SETTLE);
    private final Anim heapFraction = new Anim(0, Anim.Character.SETTLE);
    private final Anim entities = new Anim(0, Anim.Character.SETTLE);
    private final Anim visibleSections = new Anim(0, Anim.Character.SETTLE);
    private final Anim chunkQueue = new Anim(0, Anim.Character.SETTLE);
    private final Anim[] sectionTimes = new Anim[Profiler.Section.values().length];
    private static final double[] BUCKETS_MS = {8.334, 16.667, Profiler.SLOW_NS / 1e6, 50};
    private static final String[] BUCKET_LABELS = {"Under 8.3 ms", "8.3 – 16.7 ms", "16.7 – 33.3 ms", "33.3 – 50 ms", "50 ms or more"};
    private final Anim[] distribution = new Anim[BUCKETS_MS.length + 1];
    private final int[] bucketCounts = new int[BUCKETS_MS.length + 1];
    private int rowsVisible = 5;
    private final Ui.Widget enable = new Ui.Widget();
    private final Ui.Widget notice = new Ui.Widget();
    private final Object chartTip = new Object();
    private float[] tickPoints = new float[0];
    private long[] ticks = new long[0];
    private long sampledAt = Long.MIN_VALUE;
    private Profiler.Snapshot snapshot;
    private String error;

    LiveView(ScopeScreen screen) {
        super(screen);
        for (int i = 0; i < sectionTimes.length; i++) sectionTimes[i] = new Anim(0, Anim.Character.SETTLE);
        for (int i = 0; i < distribution.length; i++) distribution[i] = new Anim(0, Anim.Character.SETTLE);
    }

    @Override
    String title() {
        return "Live";
    }

    @Override
    void draw(Ui ui, Rect area, boolean active) {
        var canvas = ui.canvas;
        double now = ui.now;
        var profiler = screen.profiler().orElse(null);
        if (profiler == null) {
            empty(canvas, area, "FilaScope is starting", "Profiling becomes available once the client has started.");
            return;
        }
        snapshot = profiler.snapshot();
        if (!snapshot.enabled()) {
            empty(canvas, area, "Profiling is off", "Turn it on to measure frames, ticks and memory.");
            Rect button = new Rect(area.x() + area.width() / 2 - 45, area.y() + area.height() / 2 + 16, 90, 16);
            if (ui.button(enable, button, "Turn on profiling", Ui.Kind.PRIMARY, true)) {
                var config = profiler.config();
                try {
                    profiler.configure(new Profiler.Config(true, config.historyLimit(), config.captureLimit(), config.modSampling()));
                    error = null;
                } catch (IOException failure) {
                    error = "Could not save settings";
                }
            }
            if (error != null) canvas.text(Theme.SMALL, error, area.x() + area.width() / 2, button.bottom() + 12, Theme.STUTTER, Canvas.Align.CENTER);
            return;
        }
        var stats = snapshot.frames();
        if (stats.count() == 0) {
            empty(canvas, area, "Waiting for frames", "Readings appear after the next presented frames.");
            return;
        }
        retarget(profiler, now);

        float bandHeight = Math.clamp(area.height() * 0.36f, 58, 92);
        rowsVisible = Math.clamp((int) ((bandHeight - 22) / 11) + 1, 3, 5);
        float topHeight = area.height() - bandHeight - 16;
        float heroWidth = Math.min(156, area.width() * 0.3f);
        hero(ui, new Rect(area.x(), area.y(), heroWidth, topHeight), stats, now);
        chart(ui, profiler, new Rect(area.x() + heroWidth + 14, area.y(), area.width() - heroWidth - 14, topHeight), stats, now);
        canvas.line(area.x(), area.y() + topHeight + 8, area.right(), area.y() + topHeight + 8, 0.5f, Theme.HAIRLINE);
        readings(ui, new Rect(area.x(), area.y() + topHeight + 16, area.width(), area.height() - topHeight - 16), now);
    }

    private void retarget(Profiler profiler, double now) {
        if (snapshot.sampledAtNs() == sampledAt) return;
        boolean first = sampledAt == Long.MIN_VALUE;
        sampledAt = snapshot.sampledAtNs();
        var stats = snapshot.frames();
        set(avgFps, stats.averageFps().orElse(0), first, now);
        set(low1, stats.onePercentLowFps().orElse(0), first, now);
        set(low01, stats.pointOnePercentLowFps().orElse(0), first, now);
        set(current, stats.currentNs() / 1e6, first, now);
        set(average, stats.averageNs() / 1e6, first, now);
        set(p95, stats.p95Ns().orElse(0) / 1e6, first, now);
        set(p99, stats.p99Ns().orElse(0) / 1e6, first, now);
        set(max, stats.maxNs() / 1e6, first, now);
        set(tickAverage, snapshot.averageTickNs() / 1e6, first, now);
        set(tickLatest, snapshot.latestTickNs() / 1e6, first, now);
        var memory = snapshot.memory();
        set(heapUsed, Math.max(0, memory.heapUsedBytes()), first, now);
        set(heapFraction, memory.heapMaxBytes() > 0 ? (double) memory.heapUsedBytes() / memory.heapMaxBytes() : 0, first, now);
        var rendering = snapshot.rendering();
        set(entities, Math.max(0, rendering.submittedEntities()), first, now);
        set(visibleSections, Math.max(0, rendering.vanillaVisibleSections()), first, now);
        set(chunkQueue, Math.max(0, rendering.vanillaChunkQueue()), first, now);
        for (var section : Profiler.Section.values()) sectionTimes[section.ordinal()].to(0, now);
        for (var timing : snapshot.latestSections()) set(sectionTimes[timing.section().ordinal()], timing.totalNs() / 1e6, first, now);
        // Tick history only changes the sparkline, which follows the snapshot cadence.
        ticks = profiler.tickHistory(90);
        // The distribution counts raw frames in the window by duration. Its bars are the only animated part.
        profiler.readHistory(buffer);
        java.util.Arrays.fill(bucketCounts, 0);
        for (int i = 0; i < buffer.size(); i++) {
            double ms = buffer.durationNs(i) / 1e6;
            int bucket = 0;
            while (bucket < BUCKETS_MS.length && ms >= BUCKETS_MS[bucket]) bucket++;
            bucketCounts[bucket]++;
        }
        for (int i = 0; i < distribution.length; i++) {
            set(distribution[i], buffer.size() == 0 ? 0 : (double) bucketCounts[i] / buffer.size(), first, now);
        }
    }

    private void hero(Ui ui, Rect r, Profiler.FrameStats stats, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        canvas.text(Theme.LABEL, "AVERAGE FPS", r.x(), r.y() + 8, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.HERO, fmt.fixed(avgFps.get(now), 0), r.x() - 1.5f, r.y() + 12 + Theme.HERO.capHeight(), Theme.INK, Canvas.Align.LEFT);
        var window = fmt.clear().append("Last ");
        Fmt.appendGrouped(window, stats.count()).append(" frames · ");
        Fmt.appendDuration(window, stats.count() * stats.averageNs() / 1e9);
        canvas.text(Theme.SMALL, window, r.x(), r.y() + 22 + Theme.HERO.capHeight() + 6, Theme.INK_3, Canvas.Align.LEFT);

        float y = r.y() + 22 + Theme.HERO.capHeight() + 20;
        float column = Math.min(74, r.width() / 2);
        figure(ui, r.x(), y, "1% LOW", stats.onePercentLowFps().isPresent(), low1.get(now), "Needs 100 frames", now);
        figure(ui, r.x() + column, y, "0.1% LOW", stats.pointOnePercentLowFps().isPresent(), low01.get(now), "Needs 1,000 frames", now);
        float distributionTop = y + 32;
        if (r.bottom() - distributionTop >= 58) {
            distribution(ui, new Rect(r.x(), distributionTop, r.width(), r.bottom() - distributionTop), now);
        } else if (snapshot.paused() && r.bottom() - y > 40) {
            chip(canvas, r.x(), y + 30, "Game paused", Theme.INK_2);
        }
    }

    private void distribution(Ui ui, Rect r, double now) {
        var canvas = ui.canvas;
        canvas.text(Theme.LABEL, "DISTRIBUTION", r.x(), r.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        if (snapshot.paused()) chip(canvas, r.right() - Theme.SMALL_STRONG.width("Game paused") - 10, r.y() + 5, "Game paused", Theme.INK_2);
        float rowHeight = Math.min(10, (r.height() - 12) / distribution.length);
        float labelWidth = 52;
        float barX = r.x() + labelWidth;
        float barWidth = r.width() - labelWidth - 26;
        for (int i = 0; i < distribution.length; i++) {
            float top = r.y() + 11 + i * rowHeight;
            float baseline = top + (rowHeight + Theme.SMALL.capHeight()) / 2;
            boolean slow = i >= 3;
            canvas.text(Theme.SMALL, BUCKET_LABELS[i], r.x(), baseline, slow ? Theme.INK_2 : Theme.INK_3, Canvas.Align.LEFT);
            float share = (float) Math.clamp(distribution[i].get(now), 0, 1);
            float y = top + rowHeight / 2 - 1.5f;
            canvas.surface(new Rect(barX, y, barWidth, 3), Corners.uniform(1.5f), Material.solid(0x12FFFFFF));
            if (share > 0) {
                canvas.surface(new Rect(barX, y, Math.max(3, barWidth * share), 3), Corners.uniform(1.5f),
                    Material.solid(slow ? Theme.SLOW : Theme.alpha(Theme.SIGNAL, 0.55f + 0.45f * Math.min(1, share * 2))));
            }
            var percent = screen.fmt.clear();
            Fmt.appendFixed(percent, share * 100, share > 0 && share < 0.1 ? 1 : 0).append('%');
            canvas.text(Theme.SMALL_STRONG, percent, r.right(), baseline, bucketCounts[i] > 0 ? Theme.INK : Theme.INK_4, Canvas.Align.RIGHT);
            Rect hit = new Rect(r.x(), top, r.width(), rowHeight);
            if (ui.hover(hit)) {
                var title = screen.fmt.clear();
                Fmt.appendGrouped(title, bucketCounts[i]).append(" frames · ").append(BUCKET_LABELS[i]);
                ui.tip(hit, barX + barWidth / 2, top, title, slow ? "Slow frames, at least 33.3 ms" : "Share of frames in the window");
            }
        }
    }

    private void figure(Ui ui, float x, float y, String label, boolean available, double value, String missing, double now) {
        var canvas = ui.canvas;
        canvas.text(Theme.LABEL, label, x, y, Theme.INK_3, Canvas.Align.LEFT);
        Rect hit = new Rect(x, y - 6, 60, 24);
        if (available) {
            canvas.text(Theme.FIGURE, screen.fmt.fixed(value, 0), x - 0.5f, y + 6 + Theme.FIGURE.capHeight(), Theme.INK, Canvas.Align.LEFT);
            if (ui.hover(hit)) ui.tip(hit, x + 20, y - 6, label + " FPS",
                "Inverse mean of the slowest " + (label.startsWith("1%") ? "1%" : "0.1%") + " of frames");
        } else {
            canvas.text(Theme.FIGURE, "–", x, y + 6 + Theme.FIGURE.capHeight(), Theme.INK_4, Canvas.Align.LEFT);
            if (ui.hover(hit)) ui.tip(hit, x + 20, y - 6, label + " unavailable", missing + " in the window");
        }
    }

    private void chart(Ui ui, Profiler profiler, Rect r, Profiler.FrameStats stats, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        float headerBaseline = r.y() + 8;
        canvas.text(Theme.LABEL, "FRAME TIME", r.x(), headerBaseline, Theme.INK_3, Canvas.Align.LEFT);

        // Flags in the window, labelled so meaning never rests on color.
        float x = r.right();
        x = legend(canvas, x, headerBaseline, Theme.STUTTER, fmt.integer(stats.stutterFrames()).append(" stutter"));
        x = legend(canvas, x - 10, headerBaseline, Theme.SLOW, fmt.integer(stats.slowFrames()).append(" slow"));
        Rect pill = new Rect(r.x() + Theme.LABEL.width("FRAME TIME") + 8, r.y() + 1, 68, 11);
        float hover = ui.plate(notice, pill, true);
        canvas.surface(new Rect(pill.x() + 5, pill.y() + 3.5f, 4, 4), Corners.uniform(2),
            new Material(new Material.Gradient(Theme.INK_2, 0x00FFFFFF, 0), 1, 0, 0, new Material.Border(0.5f, Theme.INK_2), Material.Shadow.NONE, 0));
        canvas.text(Theme.SMALL, "Includes FilaScope", pill.x() + 12, Ui.baseline(pill, Theme.SMALL), hover > 0.5f ? Theme.INK_2 : Theme.INK_3, Canvas.Align.LEFT);
        if (ui.hover(pill)) ui.tip(notice, pill.x() + pill.width() / 2, pill.y(), "Measured with FilaScope open",
            "Close it while playing, or record a capture and inspect it later.");

        Rect plot = new Rect(r.x(), r.y() + 16, r.width() - 26, r.height() - 30);
        profiler.readHistory(buffer);
        int columns = Math.max(1, Math.round(plot.width() * screen.guiScale()));
        float longest = strip.aggregate(buffer, WINDOW_NS, columns);
        double typical = Math.max(stats.p99Ns().orElse(stats.maxNs()) / 1e6, stats.averageNs() / 1e6 * 2);
        double target = FrameStrip.niceScale(Math.min(longest, Math.max(typical * 2.5, 40)));
        double s = scale.to(target, now).get(now);

        canvas.surface(plot, Corners.uniform(6), Theme.WELL);
        Rect inner = new Rect(plot.x() + 1, plot.y() + 4, plot.width() - 2, plot.height() - 5);
        gridLine(canvas, inner, r.right(), s, 16.667, "16.7");
        gridLine(canvas, inner, r.right(), s, 33.333, "33.3");
        if (s > 90) gridLine(canvas, inner, r.right(), s, 100, "100");
        canvas.text(Theme.SMALL, "ms", r.right(), inner.bottom(), Theme.INK_4, Canvas.Align.RIGHT);
        try (var clip = canvas.clip(inner)) {
            strip.draw(canvas, inner, columns, s, 0xD96DA7EC, 1);
        }
        if (longest > s) {
            var label = fmt.clear().append("↑ ");
            Fmt.appendMs(label, longest).append(" ms peak");
            canvas.text(Theme.SMALL_STRONG, label, inner.x() + 4, inner.y() + 2 + Theme.SMALL_STRONG.capHeight(), Theme.STUTTER, Canvas.Align.LEFT);
        }
        double seconds = strip.coveredNs() / 1e9;
        var axis = fmt.clear().append('−');
        Fmt.appendFixed(axis, WINDOW_NS / 1e9, 0).append(" s");
        canvas.text(Theme.SMALL, axis, plot.x(), plot.bottom() + 9, Theme.INK_4, Canvas.Align.LEFT);
        canvas.text(Theme.SMALL, "now", plot.right(), plot.bottom() + 9, Theme.INK_4, Canvas.Align.RIGHT);
        if (seconds < WINDOW_NS / 1e9 * 0.98) {
            var held = fmt.clear().append("History holds ");
            Fmt.appendFixed(held, seconds, 1).append(" s");
            canvas.text(Theme.SMALL, held, plot.x() + plot.width() / 2, plot.bottom() + 9, Theme.INK_4, Canvas.Align.CENTER);
        }

        if (ui.hover(inner)) {
            // Hover reads the raw column under the cursor: the longest frame within that slice of time.
            float mx = ui.mouseX();
            canvas.line(mx, inner.y(), mx, inner.bottom(), 0.5f, Theme.HAIRLINE_STRONG);
            double ago = (inner.right() - mx) / inner.width() * WINDOW_NS / 1e9;
            var title = fmt.clear();
            double value = columnValue(inner, mx);
            if (value > 0) Fmt.appendMs(title, value).append(" ms longest frame");
            else title.append("No frames");
            String detail = String.format(java.util.Locale.ROOT, "%.2f s ago", ago);
            ui.tip(chartTip, mx, inner.y(), title, detail);
        }
    }

    private double columnValue(Rect inner, float mouseX) {
        int columns = Math.max(1, Math.round(inner.width() * screen.guiScale()));
        double perColumn = WINDOW_NS / columns;
        double target = (inner.right() - mouseX) / inner.width() * WINDOW_NS;
        double elapsed = 0;
        for (int i = buffer.size() - 1; i >= 0; i--) {
            long d = buffer.durationNs(i);
            if (target >= elapsed - perColumn && target < elapsed + d + perColumn) return d / 1e6;
            elapsed += d;
            if (elapsed > WINDOW_NS) break;
        }
        return 0;
    }

    private void gridLine(Canvas canvas, Rect inner, float labelRight, double scaleMs, double ms, String label) {
        if (ms > scaleMs) return;
        float y = (float) (inner.bottom() - ms / scaleMs * inner.height());
        canvas.line(inner.x(), y, inner.right(), y, 0.5f, Theme.HAIRLINE);
        canvas.text(Theme.SMALL, label, labelRight, y + Theme.SMALL.capHeight() / 2, Theme.INK_3, Canvas.Align.RIGHT);
    }

    private float legend(Canvas canvas, float right, float baseline, int color, CharSequence label) {
        float width = Theme.SMALL.width(label);
        canvas.text(Theme.SMALL, label, right, baseline, Theme.INK_2, Canvas.Align.RIGHT);
        float sx = right - width - 7;
        canvas.surface(new Rect(sx, baseline - 4.5f, 4.5f, 4.5f), Corners.uniform(1.2f), Material.solid(color));
        return sx;
    }

    private void readings(Ui ui, Rect r, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        int columns = Math.clamp((int) (r.width() / 100), 3, 5);
        float gap = 14;
        float width = (r.width() - gap * (columns - 1)) / columns;
        var stats = snapshot.frames();
        for (int c = 0; c < columns; c++) {
            float x = r.x() + c * (width + gap);
            if (c > 0) canvas.line(x - gap / 2, r.y() + 2, x - gap / 2, r.bottom() - 4, 0.5f, Theme.HAIRLINE);
            Rect col = new Rect(x, r.y(), width, r.height());
            switch (c) {
                case 0 -> {
                    header(canvas, col, "FRAME TIME", "ms");
                    row(canvas, col, 0, "Latest", fmt.ms(current.get(now)), true);
                    row(canvas, col, 1, "Average", fmt.ms(average.get(now)), true);
                    row(canvas, col, 2, "P95", stats.p95Ns().isPresent() ? fmt.ms(p95.get(now)) : fmt.text("–"), stats.p95Ns().isPresent());
                    row(canvas, col, 3, "P99", stats.p99Ns().isPresent() ? fmt.ms(p99.get(now)) : fmt.text("–"), stats.p99Ns().isPresent());
                    row(canvas, col, 4, "Longest", fmt.ms(max.get(now)), true);
                }
                case 1 -> {
                    header(canvas, col, "CLIENT TICK", "ms");
                    boolean ticks = snapshot.tickSamples() > 0;
                    row(canvas, col, 0, "Average", ticks ? fmt.ms(tickAverage.get(now)) : fmt.text("–"), ticks);
                    row(canvas, col, 1, "Latest", ticks ? fmt.ms(tickLatest.get(now)) : fmt.text("–"), ticks);
                    row(canvas, col, 2, "Samples", fmt.integer(snapshot.tickSamples()), ticks);
                    sparkline(canvas, new Rect(col.x(), col.y() + 46, col.width(), Math.min(24, col.bottom() - col.y() - 46)));
                }
                case 2 -> memory(ui, col, now);
                case 3 -> {
                    header(canvas, col, "RENDERING", "count");
                    var rendering = snapshot.rendering();
                    gauge(ui, col, 0, "Entities", rendering.submittedEntities(), entities.get(now));
                    gauge(ui, col, 1, "Visible sections", rendering.vanillaVisibleSections(), visibleSections.get(now));
                    gauge(ui, col, 2, "Chunk queue", rendering.vanillaChunkQueue(), chunkQueue.get(now));
                }
                default -> lastFrame(ui, col, now);
            }
        }
    }

    private void memory(Ui ui, Rect col, double now) {
        var canvas = ui.canvas;
        var memory = snapshot.memory();
        header(canvas, col, "MEMORY", "heap");
        boolean known = memory.heapUsedBytes() >= 0;
        var used = screen.fmt.clear();
        if (known) Fmt.appendBytes(used, (long) heapUsed.get(now));
        else used.append('–');
        row(canvas, col, 0, "Used", used, known);
        var limit = screen.fmt.clear();
        Fmt.appendBytes(limit, memory.heapMaxBytes());
        row(canvas, col, 1, "Limit", limit, memory.heapMaxBytes() > 0);
        float barY = col.y() + 38;
        Rect track = new Rect(col.x(), barY, col.width(), 2.5f);
        canvas.surface(track, Corners.uniform(1.25f), Material.solid(0x1FFFFFFF));
        float fraction = (float) Math.clamp(heapFraction.get(now), 0, 1);
        if (fraction > 0) {
            canvas.surface(new Rect(track.x(), track.y(), Math.max(2.5f, track.width() * fraction), track.height()), Corners.uniform(1.25f),
                Material.solid(fraction > 0.9f ? Theme.SLOW : Theme.SIGNAL));
        }
        if (barY + 23 > col.bottom() + 1) return;
        rowAt(canvas, col, barY + 12, "GC runs", memory.gcCollections() >= 0 ? screen.fmt.integer(memory.gcCollections()) : screen.fmt.text("–"),
            memory.gcCollections() >= 0);
        var gcTime = screen.fmt.clear();
        if (memory.gcElapsedMillis() >= 0) Fmt.appendGrouped(gcTime, memory.gcElapsedMillis()).append(" ms");
        else gcTime.append('–');
        if (barY + 23 <= col.bottom() + 1) rowAt(canvas, col, barY + 23, "GC time", gcTime, memory.gcElapsedMillis() >= 0);
        Rect hit = new Rect(col.x(), barY + 4, col.width(), 24);
        if (ui.hover(hit)) ui.tip(hit, col.x() + col.width() / 2, barY + 4, "Totals since the game started",
            "Summed over the JVM's collectors");
    }

    private void gauge(Ui ui, Rect col, int index, String label, int raw, double shown) {
        boolean available = raw >= 0;
        row(ui.canvas, col, index, label, available ? screen.fmt.integer(Math.round(shown)) : screen.fmt.text("–"), available);
        Rect hit = new Rect(col.x(), col.y() + 10 + index * 11, col.width(), 11);
        if (!available && ui.hover(hit)) {
            ui.tip(hit, hit.x() + hit.width() / 2, hit.y(), label + " unavailable",
                raw == -1 && !snapshot.inWorld() ? "No world is loaded" : "Not measured with the active renderer");
        }
    }

    private void lastFrame(Ui ui, Rect col, double now) {
        var canvas = ui.canvas;
        header(canvas, col, "LAST FRAME", "ms");
        int row = 0;
        for (var timing : snapshot.latestSections()) {
            if (row >= rowsVisible) break;
            row(canvas, col, row++, SectionNames.label(timing.section()), screen.fmt.ms(sectionTimes[timing.section().ordinal()].get(now)), true);
        }
        Rect hit = new Rect(col.x(), col.y(), col.width(), 12);
        if (ui.hover(hit)) ui.tip(hit, col.x() + col.width() / 2, col.y(), "Inclusive section times",
            "Sections can nest, so they do not add up to the frame");
    }

    private void sparkline(Canvas canvas, Rect r) {
        if (ticks.length < 2 || r.height() < 8) return;
        if (tickPoints.length != ticks.length * 2) tickPoints = new float[ticks.length * 2];
        double top = 0;
        for (long t : ticks) top = Math.max(top, t);
        top = Math.max(top / 1e6 * 1.15, 2);
        for (int i = 0; i < ticks.length; i++) {
            tickPoints[i * 2] = r.x() + r.width() * i / (ticks.length - 1);
            tickPoints[i * 2 + 1] = (float) (r.bottom() - Math.min(1, ticks[i] / 1e6 / top) * r.height());
        }
        canvas.area(tickPoints, r.bottom(), Theme.SIGNAL_GLOW);
        canvas.polyline(tickPoints, 0.7f, Theme.SIGNAL_SOFT);
    }

    static void header(Canvas canvas, Rect col, String label, String unit) {
        canvas.text(Theme.LABEL, label, col.x(), col.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.LABEL, unit.toUpperCase(java.util.Locale.ROOT), col.right(), col.y() + 5, Theme.INK_4, Canvas.Align.RIGHT);
    }

    static void row(Canvas canvas, Rect col, int index, CharSequence label, CharSequence value, boolean available) {
        if (col.y() + 17 + index * 11 > col.bottom() + 1) return;
        rowAt(canvas, col, col.y() + 17 + index * 11, label, value, available);
    }

    static void rowAt(Canvas canvas, Rect col, float baseline, CharSequence label, CharSequence value, boolean available) {
        canvas.text(Theme.SMALL, label, col.x(), baseline, Theme.INK_2, Canvas.Align.LEFT);
        canvas.text(Theme.SMALL_STRONG, value, col.right(), baseline, available ? Theme.INK : Theme.INK_4, Canvas.Align.RIGHT);
    }

    private static void chip(Canvas canvas, float x, float baseline, String text, int ink) {
        float width = Theme.SMALL_STRONG.width(text) + 10;
        canvas.surface(new Rect(x, baseline - 7.5f, width, 11), Corners.uniform(5.5f), Theme.WELL);
        canvas.text(Theme.SMALL_STRONG, text, x + 5, baseline, ink, Canvas.Align.LEFT);
    }

    static void empty(Canvas canvas, Rect area, String title, String detail) {
        float cy = area.y() + area.height() / 2;
        canvas.text(Theme.HEADING, title, area.x() + area.width() / 2, cy - 4, Theme.INK, Canvas.Align.CENTER);
        canvas.text(Theme.SMALL, detail, area.x() + area.width() / 2, cy + 8, Theme.INK_3, Canvas.Align.CENTER);
    }

    private static void set(Anim anim, double value, boolean jump, double now) {
        if (jump) anim.jump(value, now);
        else anim.to(value, now);
    }
}
