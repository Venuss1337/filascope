package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.animation.MotionClock;
import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filascope.profiling.Profiler;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The gameplay overlay. One clear surface, a few runs of text and one batched strip: no backdrop sampling,
 * shadows or per-frame history copies beyond the visible window. Readings retarget at the snapshot cadence.
 */
final class Hud implements HudElement {
    private static final double GRAPH_WINDOW_NS = 3e9;
    private static final float MARGIN = 6;
    private final MotionClock clock = new MotionClock();
    private final Anim shown = new Anim(0, Anim.Character.GLIDE);
    private final Anim x = new Anim(MARGIN, Anim.Character.GLIDE);
    private final Anim y = new Anim(MARGIN, Anim.Character.GLIDE);
    private final Anim width = new Anim(0, Anim.Character.GLIDE);
    private final Anim height = new Anim(0, Anim.Character.GLIDE);
    private final Anim fps = new Anim(0, Anim.Character.SETTLE);
    private final Anim frame = new Anim(0, Anim.Character.SETTLE);
    private final Anim tick = new Anim(0, Anim.Character.SETTLE);
    private final Anim heap = new Anim(0, Anim.Character.SETTLE);
    private final Anim scale = new Anim(35, Anim.Character.FLOW);
    private final Anim record = new Anim(0, Anim.Character.QUICK);
    private final Profiler.FrameBuffer buffer = new Profiler.FrameBuffer(2048);
    private final FrameStrip strip = new FrameStrip();
    private final Fmt fmt = new Fmt();
    private long sampledAt = Long.MIN_VALUE;
    private boolean placed;

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        var minecraft = Minecraft.getInstance();
        var profiler = Profiler.client().orElse(null);
        var settings = Interface.settings();
        boolean recording = profiler != null && profiler.captureState() == Profiler.CaptureState.RECORDING;
        double now = clock.tick(System.nanoTime(), true);
        float visible = shown.to(settings.hudVisible() && profiler != null ? 1 : 0, now).unit(now);
        float rec = record.to(recording ? 1 : 0, now).unit(now);
        if (visible <= 0.004f && rec <= 0.004f) {
            placed = false;
            return;
        }
        var canvas = new Canvas(graphics);
        int guiWidth = graphics.guiWidth();
        int guiHeight = graphics.guiHeight();
        if (visible <= 0.004f) {
            recordingBadge(canvas, settings.hudCorner(), guiWidth, guiHeight, rec, now);
            return;
        }

        var snapshot = profiler.snapshot();
        var stats = snapshot.frames();
        boolean live = snapshot.enabled() && stats.count() > 0;
        if (snapshot.sampledAtNs() != sampledAt && live) {
            boolean first = sampledAt == Long.MIN_VALUE;
            sampledAt = snapshot.sampledAtNs();
            set(fps, stats.averageFps().orElse(0), first, now);
            set(frame, stats.currentNs() / 1e6, first, now);
            set(tick, snapshot.averageTickNs() / 1e6, first, now);
            var memory = snapshot.memory();
            set(heap, memory.heapMaxBytes() > 0 ? 100.0 * memory.heapUsedBytes() / memory.heapMaxBytes() : 0, first, now);
        }

        float w = settings.hudGraph() ? 96 : 70;
        float rowHeight = 9;
        int extraRows = (settings.hudTick() ? 1 : 0) + (settings.hudMemory() ? 1 : 0);
        float graphHeight = settings.hudGraph() ? 15 : 0;
        float h = 20 + graphHeight + (graphHeight > 0 ? 3 : 0) + extraRows * rowHeight + (extraRows > 0 ? 1 : 0);
        var corner = settings.hudCorner();
        float tx = corner.right() ? guiWidth - w - MARGIN : MARGIN;
        float ty = corner.bottom() ? guiHeight - h - MARGIN - (corner == UiSettings.Corner.BOTTOM_LEFT ? 0 : 0) : MARGIN;
        if (!placed) {
            placed = true;
            x.jump(tx, now);
            y.jump(ty, now);
            width.jump(w, now);
            height.jump(h, now);
        }
        float px = (float) x.to(tx, now).get(now);
        float py = (float) y.to(ty, now).get(now);
        float pw = (float) width.to(w, now).get(now);
        float ph = (float) height.to(h, now).get(now);
        float rise = (1 - visible) * (corner.bottom() ? 4 : -4);

        try (var fade = canvas.transform(0, rise, 1, 1, visible)) {
            Rect box = new Rect(px, py, pw, ph);
            canvas.surface(box, Corners.uniform(7), Theme.hud(settings.quality()));
            try (var clip = canvas.clip(box)) {
                float left = px + 7;
                float baseline = py + 13.5f;
                if (!snapshot.enabled()) {
                    canvas.text(Theme.SMALL_STRONG, "Profiling off", left, baseline - 1, Theme.INK_2, Canvas.Align.LEFT);
                } else if (!live) {
                    canvas.text(Theme.SMALL_STRONG, "Waiting for frames", left, baseline - 1, Theme.INK_2, Canvas.Align.LEFT);
                } else {
                    var value = fmt.fixed(fps.get(now), 0);
                    canvas.text(Theme.FIGURE.withSize(11), value, left, baseline, Theme.INK, Canvas.Align.LEFT);
                    float valueWidth = Theme.FIGURE.withSize(11).width(value);
                    canvas.text(Theme.LABEL, "FPS", left + valueWidth + 2.5f, baseline, Theme.INK_3, Canvas.Align.LEFT);
                    if (settings.hudFrameTime()) {
                        float right = px + pw - 7 - (rec > 0.01f ? 11 * rec : 0);
                        canvas.text(Theme.LABEL, "MS", right, baseline, Theme.INK_3, Canvas.Align.RIGHT);
                        canvas.text(Theme.VALUE, fmt.ms(frame.get(now)), right - Theme.LABEL.width("MS") - 2, baseline,
                            Theme.INK_2, Canvas.Align.RIGHT);
                    }
                }
                if (rec > 0.01f) dot(canvas, px + pw - 8.5f, baseline - 3, rec, now);
                float cursor = py + 20;
                if (graphHeight > 0) {
                    Rect graph = new Rect(px + 6, cursor, pw - 12, graphHeight);
                    graph(canvas, profiler, graph, minecraft.getWindow().getGuiScale(), now, live);
                    cursor += graphHeight + 3;
                }
                if (settings.hudTick()) {
                    row(canvas, "TICK", live ? fmt.ms(tick.get(now)).append(" ms") : fmt.text("–"), px, pw, cursor);
                    cursor += rowHeight;
                }
                if (settings.hudMemory()) {
                    row(canvas, "HEAP", live && heap.target() > 0 ? fmt.fixed(heap.get(now), 0).append('%') : fmt.text("–"), px, pw, cursor);
                }
            }
        }
    }

    private void graph(Canvas canvas, Profiler profiler, Rect area, int guiScale, double now, boolean live) {
        canvas.line(area.x(), area.bottom(), area.right(), area.bottom(), 0.5f, Theme.HAIRLINE);
        if (!live) return;
        profiler.readHistory(buffer);
        int columns = Math.max(1, Math.round(area.width() * guiScale));
        float max = strip.aggregate(buffer, GRAPH_WINDOW_NS, columns);
        double target = FrameStrip.niceScale(Math.min(max, 250));
        double s = scale.to(target, now).get(now);
        // A 60 Hz reference marks where a frame stops fitting in one refresh.
        float reference = (float) (area.bottom() - Math.min(1, 16.667 / s) * area.height());
        canvas.line(area.x(), reference, area.right(), reference, 0.4f, Theme.INK_4);
        strip.draw(canvas, area, columns, s, Theme.SIGNAL_SOFT, 1);
    }

    private void row(Canvas canvas, String label, CharSequence value, float px, float pw, float top) {
        float baseline = top + 6;
        canvas.text(Theme.LABEL, label, px + 7, baseline, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.SMALL_STRONG, value, px + pw - 7, baseline, Theme.INK_2, Canvas.Align.RIGHT);
    }

    private void recordingBadge(Canvas canvas, UiSettings.Corner corner, int guiWidth, int guiHeight, float alpha, double now) {
        float w = 30, h = 12;
        float bx = corner.right() ? guiWidth - w - MARGIN : MARGIN;
        float by = corner.bottom() ? guiHeight - h - MARGIN : MARGIN;
        try (var fade = canvas.transform(0, 0, 1, 1, alpha)) {
            canvas.surface(new Rect(bx, by, w, h), Corners.uniform(h / 2), Theme.hud(Interface.settings().quality()));
            dot(canvas, bx + 7, by + h / 2, 1, now);
            canvas.text(Theme.LABEL, "REC", bx + 11.5f, by + (h + Theme.LABEL.capHeight()) / 2, Theme.INK, Canvas.Align.LEFT);
        }
    }

    /** A recording light that breathes slowly. Steady under reduced motion. */
    private static void dot(Canvas canvas, float cx, float cy, float alpha, double now) {
        float pulse = Anim.reduced ? 1 : (float) (0.78 + 0.22 * Math.cos(now * Math.PI * 1.1));
        float r = 1.7f;
        canvas.surface(new Rect(cx - r * 2.2f, cy - r * 2.2f, r * 4.4f, r * 4.4f), Corners.uniform(r * 2.2f),
            Material.solid(Theme.alpha(Theme.RECORD, 0.16f * pulse * alpha)));
        canvas.surface(new Rect(cx - r, cy - r, r * 2, r * 2), Corners.uniform(r), Material.solid(Theme.alpha(Theme.RECORD, alpha * pulse)));
    }

    private static void set(Anim anim, double value, boolean jump, double now) {
        if (jump) anim.jump(value, now);
        else anim.to(value, now);
    }
}
