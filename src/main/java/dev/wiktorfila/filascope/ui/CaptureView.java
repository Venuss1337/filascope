package dev.wiktorfila.filascope.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.wiktorfila.filamcui.animation.Colors;
import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filascope.profiling.Profiler;
import net.minecraft.client.input.KeyEvent;

/**
 * Recording controls, a whole-capture overview with a brush, a frame-per-bar detail strip and the inspector
 * for one recorded frame. Frames are indexed by capture order, so every frame is equally easy to select.
 */
final class CaptureView extends View {
    private static final float BAR = 3.2f;
    private static final double REFRESH = 0.1;
    private Profiler.FrameBuffer buffer = new Profiler.FrameBuffer(Profiler.Config.DEFAULT.captureLimit());
    private final Scroller scroller = new Scroller();
    private final Anim detailScale = new Anim(35, Anim.Character.FLOW);
    private final Anim overviewScale = new Anim(35, Anim.Character.FLOW);
    private final Anim cursor = new Anim(0, Anim.Character.GLIDE);
    private final Anim reveal = new Anim(1, Anim.Character.SETTLE);
    private final Anim hoverBar = new Anim(0, Anim.Character.QUICK);
    private final Ui.Widget record = new Ui.Widget();
    private final Ui.Widget pause = new Ui.Widget();
    private final Ui.Widget clear = new Ui.Widget();
    private final Ui.Widget follow = new Ui.Widget();
    private final Ui.Widget[] steps = {new Ui.Widget(), new Ui.Widget(), new Ui.Widget(), new Ui.Widget()};
    private final Object brush = new Object();
    private final Object barsTip = new Object();
    private float[] rects = new float[0];
    private int[] colors = new int[0];
    private float[] overviewMax = new float[0];
    private byte[] overviewFlags = new byte[0];
    private double lastRead = -1;
    private Profiler.CaptureState lastState;
    private int lastCount = -1;
    private int interfaceFrames;
    private double capturedSeconds;
    private long selectedId = -1;
    private Profiler.RecordedFrame selectedFrame;
    private boolean following = true;
    private boolean cursorPlaced;
    private float detailWidth = 1;
    private float lastHoverIndex = -1;
    private String message;
    private String stepNote;
    private double stepNoteAt = -10;
    private final Anim note = new Anim(0, Anim.Character.QUICK);

    CaptureView(ScopeScreen screen) {
        super(screen);
    }

    @Override
    String title() {
        return "Capture";
    }

    @Override
    void selected(double now) {
        lastRead = -1;
    }

    @Override
    void draw(Ui ui, Rect area, boolean active) {
        var profiler = screen.profiler().orElse(null);
        if (profiler == null) {
            LiveView.empty(ui.canvas, area, "FilaScope is starting", "Captures become available once the client has started.");
            return;
        }
        double now = ui.now;
        refresh(profiler, now);
        toolbar(ui, profiler, new Rect(area.x(), area.y(), area.width(), 16));
        float top = area.y() + 24;
        if (buffer.size() == 0) {
            emptyState(ui, profiler, new Rect(area.x(), top, area.width(), area.bottom() - top));
            return;
        }
        Rect overview = new Rect(area.x(), top, area.width(), 16);
        float available = area.bottom() - overview.bottom() - 8;
        int laneRows = 1 + (selectedFrame == null ? Profiler.Section.values().length : selectedFrame.sections().size());
        float inspectorNeeded = 14 + 14 + laneRows * 9.5f + 12;
        float detailHeight = Math.clamp(available - inspectorNeeded, 40, Math.max(40, available * 0.42f));
        Rect detail = new Rect(area.x(), overview.bottom() + 8, area.width(), detailHeight);
        detail(ui, detail, now);
        overview(ui, overview, now);
        Rect inspector = new Rect(area.x(), detail.bottom() + 14, area.width(), area.bottom() - detail.bottom() - 14);
        ui.canvas.line(area.x(), detail.bottom() + 7, area.right(), detail.bottom() + 7, 0.5f, Theme.HAIRLINE);
        inspector(ui, profiler, inspector, now);
    }

    private void refresh(Profiler profiler, double now) {
        int limit = profiler.config().captureLimit();
        if (buffer.capacity() != limit) {
            buffer = new Profiler.FrameBuffer(limit);
            lastRead = -1;
        }
        var state = profiler.captureState();
        int count = profiler.recordedCount();
        boolean due = state == Profiler.CaptureState.RECORDING ? now - lastRead >= REFRESH : count != lastCount;
        if (lastRead < 0 || state != lastState || due) {
            profiler.readCapture(buffer);
            interfaceFrames = 0;
            double total = 0;
            for (int i = 0; i < buffer.size(); i++) {
                total += buffer.durationNs(i);
                if ((buffer.flags(i) & Profiler.FLAG_INTERFACE) != 0) interfaceFrames++;
            }
            capturedSeconds = total / 1e9;
            lastRead = now;
            lastState = state;
            lastCount = count;
            if (selectedId >= 0 && (buffer.size() == 0 || selectedId < buffer.firstId())) select(profiler, -1, now);
            if (selectedId >= 0 && selectedFrame == null) select(profiler, selectedId, now);
        }
    }

    private void select(Profiler profiler, long id, double now) {
        if (id == selectedId && selectedFrame != null) return;
        selectedId = id;
        selectedFrame = id < 0 ? null : profiler.recordedFrame(id).orElse(null);
        if (selectedFrame == null) {
            selectedId = -1;
            return;
        }
        reveal.jump(0, now);
        reveal.to(1, now);
        int index = (int) (id - buffer.firstId());
        if (!cursorPlaced) {
            cursorPlaced = true;
            cursor.jump(index, now);
        }
        cursor.to(index, now);
        double viewport = detailWidth;
        scroller.reveal(index * BAR - BAR * 4, (index + 5) * BAR, viewport, now);
        if (index < buffer.size() - 2) following = false;
    }

    private void toolbar(Ui ui, Profiler profiler, Rect r) {
        var canvas = ui.canvas;
        var state = profiler.captureState();
        boolean enabled = profiler.config().enabled();
        float x = r.x();
        if (state == Profiler.CaptureState.RECORDING) {
            if (ui.iconButton(record, new Rect(x, r.y(), 54, r.height()), Ui.Icon.STOP, "Stop", Ui.Kind.NORMAL, true)) profiler.stopCapture();
            x += 58;
            if (ui.iconButton(pause, new Rect(x, r.y(), 60, r.height()), Ui.Icon.PAUSE, "Pause", Ui.Kind.NORMAL, true)) profiler.pauseCapture();
            x += 64;
        } else if (state == Profiler.CaptureState.PAUSED) {
            if (ui.iconButton(record, new Rect(x, r.y(), 66, r.height()), Ui.Icon.RECORD, "Resume", Ui.Kind.PRIMARY, enabled)) profiler.resumeCapture();
            x += 70;
            if (ui.iconButton(pause, new Rect(x, r.y(), 54, r.height()), Ui.Icon.STOP, "Stop", Ui.Kind.NORMAL, true)) profiler.stopCapture();
            x += 58;
        } else {
            boolean replace = buffer.size() > 0;
            if (ui.iconButton(record, new Rect(x, r.y(), replace ? 74 : 64, r.height()), Ui.Icon.RECORD, replace ? "New capture" : "Record",
                Ui.Kind.PRIMARY, enabled)) {
                profiler.startCapture();
                following = true;
                select(profiler, -1, ui.now);
            }
            x += replace ? 78 : 68;
        }
        if (state != Profiler.CaptureState.RECORDING && buffer.size() > 0) {
            if (ui.button(clear, new Rect(x, r.y(), 44, r.height()), "Clear", Ui.Kind.QUIET, true)) {
                profiler.resetCapture();
                select(profiler, -1, ui.now);
            }
        }
        if (!enabled) message = "Turn on profiling in Settings to record";
        else message = null;

        var fmt = screen.fmt;
        var summary = fmt.clear();
        if (message != null) {
            summary.append(message);
        } else if (buffer.size() > 0) {
            Fmt.appendGrouped(summary, buffer.size()).append(" frames · ");
            Fmt.appendDuration(summary, capturedSeconds);
            if (interfaceFrames > 0) {
                summary.append(" · ");
                Fmt.appendGrouped(summary, interfaceFrames).append(" with FilaScope open");
            }
            summary.append(" · limit ");
            Fmt.appendGrouped(summary, buffer.capacity());
        } else {
            summary.append(state == Profiler.CaptureState.RECORDING ? "Waiting for the first frame" : "Holds up to ");
            if (state != Profiler.CaptureState.RECORDING) Fmt.appendGrouped(summary, buffer.capacity()).append(" frames");
        }
        canvas.text(Theme.SMALL, summary, r.right(), Ui.baseline(r, Theme.SMALL), message != null ? Theme.SLOW : Theme.INK_3, Canvas.Align.RIGHT);
    }

    private void emptyState(Ui ui, Profiler profiler, Rect r) {
        var canvas = ui.canvas;
        float cx = r.x() + r.width() / 2;
        float cy = r.y() + r.height() * 0.42f;
        canvas.surface(new Rect(cx - 13, cy - 34, 26, 26), Corners.uniform(13), Theme.WELL);
        ui.drawIcon(profiler.captureState() == Profiler.CaptureState.RECORDING ? Ui.Icon.RECORD : Ui.Icon.RECORD, cx - 4, cy - 21, 8,
            profiler.captureState() == Profiler.CaptureState.RECORDING ? Theme.RECORD : Theme.INK_3);
        boolean recording = profiler.captureState() == Profiler.CaptureState.RECORDING;
        canvas.text(Theme.HEADING, recording ? "Recording" : "No frames captured", cx, cy + 6, Theme.INK, Canvas.Align.CENTER);
        canvas.text(Theme.SMALL, "A capture keeps every complete frame with its section timings.", cx, cy + 18, Theme.INK_3, Canvas.Align.CENTER);
        canvas.text(Theme.SMALL, "Start one, close FilaScope and play. Reopen it to inspect gameplay without this view.", cx, cy + 27,
            Theme.INK_3, Canvas.Align.CENTER);
    }

    private void overview(Ui ui, Rect r, double now) {
        var canvas = ui.canvas;
        int n = buffer.size();
        int columns = Math.max(1, Math.round(r.width() * screen.guiScale() / 2f));
        if (overviewMax.length < columns) {
            overviewMax = new float[columns];
            overviewFlags = new byte[columns];
        }
        java.util.Arrays.fill(overviewMax, 0, columns, 0);
        java.util.Arrays.fill(overviewFlags, 0, columns, (byte) 0);
        float longest = 0;
        for (int i = 0; i < n; i++) {
            int column = (int) ((long) i * columns / n);
            float ms = buffer.durationNs(i) / 1e6f;
            if (ms > overviewMax[column]) overviewMax[column] = ms;
            overviewFlags[column] |= buffer.flags(i);
            longest = Math.max(longest, ms);
        }
        double s = overviewScale.to(FrameStrip.niceScale(Math.min(longest, 200)), now).get(now);
        canvas.surface(r, Corners.uniform(4), Theme.WELL);
        ensure(columns);
        float columnWidth = r.width() / columns;
        int count = 0;
        for (int c = 0; c < columns; c++) {
            if (overviewMax[c] <= 0) continue;
            float h = (float) Math.max(0.5, Math.min(1, overviewMax[c] / s) * (r.height() - 3));
            int k = count * 4;
            rects[k] = r.x() + c * columnWidth;
            rects[k + 1] = r.bottom() - 1.5f - h;
            rects[k + 2] = columnWidth;
            rects[k + 3] = h;
            colors[count++] = flagColor(overviewFlags[c], 0x996DA7EC);
        }
        canvas.rectangles(rects, colors, count);

        // The brush marks the frames visible in the detail strip.
        float visible = detailWidth / BAR;
        float start = (float) (scroller.update(now, Math.max(0, n * BAR - detailWidth)) / BAR);
        float bx = r.x() + r.width() * Math.min(1, start / n);
        float bw = Math.max(4, r.width() * Math.min(1, visible / n));
        Rect lens = new Rect(Math.min(bx, r.right() - bw), r.y(), bw, r.height());
        canvas.surface(lens, Corners.uniform(4), new Material(new Material.Gradient(0x1FFFFFFF, 0x0DFFFFFF, 90), 1, 0, 0,
            new Material.Border(0.6f, 0x80FFFFFF), Material.Shadow.NONE, 1));
        if (selectedId >= 0) {
            float sx = r.x() + r.width() * (selectedId - buffer.firstId() + 0.5f) / n;
            canvas.line(sx, r.y() + 1, sx, r.bottom() - 1, 0.7f, Theme.INK);
        }
        if (ui.drag(r, brush)) {
            float center = (ui.mouseX() - r.x()) / r.width() * n;
            following = false;
            scrollTo((center - visible / 2) * BAR, now);
        }
    }

    private void scrollTo(double position, double now) {
        // Brush drags track the pointer directly. Inertia is reserved for wheel input.
        scroller.place(Math.clamp(position, 0, Math.max(0, buffer.size() * BAR - detailWidth)), now);
    }

    private void detail(Ui ui, Rect r, double now) {
        var canvas = ui.canvas;
        int n = buffer.size();
        detailWidth = r.width() - 26;
        Rect plot = new Rect(r.x(), r.y(), detailWidth, r.height());
        double max = Math.max(0, n * BAR - plot.width());
        double wheel = ui.scroll(plot);
        if (wheel != 0) {
            following = false;
            scroller.wheel(wheel, now);
        }
        var state = screen.profiler().map(Profiler::captureState).orElse(Profiler.CaptureState.STOPPED);
        if (following && state == Profiler.CaptureState.RECORDING) scroller.reveal(max, max + plot.width(), plot.width(), now);
        double position = scroller.update(now, max);
        if (!following && position >= max - BAR && state == Profiler.CaptureState.RECORDING && wheel < 0) following = true;
        int first = Math.max(0, (int) Math.floor(position / BAR));
        int last = Math.min(n - 1, (int) Math.ceil((position + plot.width()) / BAR));

        float longest = 0;
        for (int i = first; i <= last; i++) longest = Math.max(longest, buffer.durationNs(i) / 1e6f);
        double s = detailScale.to(FrameStrip.niceScale(Math.min(longest, 250)), now).get(now);
        canvas.surface(plot, Corners.uniform(6), Theme.WELL);
        Rect inner = new Rect(plot.x() + 2, plot.y() + 6, plot.width() - 4, plot.height() - 9);
        for (double ms : new double[]{16.667, 33.333, 100}) {
            if (ms > s) continue;
            float y = (float) (inner.bottom() - ms / s * inner.height());
            canvas.line(inner.x(), y, inner.right(), y, 0.5f, Theme.HAIRLINE);
            canvas.text(Theme.SMALL, ms == 100 ? "100" : ms < 20 ? "16.7" : "33.3", r.right(), y + Theme.SMALL.capHeight() / 2, Theme.INK_3, Canvas.Align.RIGHT);
        }
        canvas.text(Theme.SMALL, "ms", r.right(), inner.bottom(), Theme.INK_4, Canvas.Align.RIGHT);

        int hovered = -1;
        if (ui.hover(inner)) {
            int index = (int) Math.floor((ui.mouseX() - inner.x() + position) / BAR);
            if (index >= 0 && index < n) hovered = index;
        }
        float hoverAlpha = hoverBar.to(hovered >= 0 ? 1 : 0, now).unit(now);
        if (hovered >= 0) lastHoverIndex = hovered;

        try (var clip = canvas.clip(inner)) {
            int span = last - first + 1;
            ensure(span * 2 + 2);
            int count = 0;
            for (int i = first; i <= last; i++) {
                float x = (float) (inner.x() + i * BAR - position);
                float ms = buffer.durationNs(i) / 1e6f;
                float h = (float) Math.max(0.8, Math.min(1, ms / s) * inner.height());
                byte flag = buffer.flags(i);
                int k = count * 4;
                rects[k] = x + 0.35f;
                rects[k + 1] = inner.bottom() - h;
                rects[k + 2] = BAR - 0.7f;
                rects[k + 3] = h;
                int color = flagColor(flag, 0xCC6DA7EC);
                if (ms > s) color |= 0xFF000000;
                if (i == hovered) color = Colors.interpolate(color, 0xFFFFFFFF, 0.35f * hoverAlpha);
                colors[count++] = color;
                if ((flag & Profiler.FLAG_INTERFACE) != 0) {
                    k = count * 4;
                    rects[k] = x;
                    rects[k + 1] = inner.bottom() + 1.2f;
                    rects[k + 2] = BAR;
                    rects[k + 3] = 0.8f;
                    colors[count++] = Theme.INK_4;
                }
            }
            canvas.rectangles(rects, colors, count);

            if (selectedId >= 0) {
                float cx = (float) (inner.x() + cursor.get(now) * BAR - position);
                Rect lens = new Rect(cx - 1.1f, inner.y() - 3, BAR + 2.2f, inner.height() + 5.5f);
                canvas.surface(lens, Corners.uniform(1.8f), new Material(new Material.Gradient(0x2EFFFFFF, 0x14FFFFFF, 90), 1, 0, 0,
                    new Material.Border(0.5f, 0xB3FFFFFF), Material.Shadow.NONE, 1));
            }
        }
        if (n * BAR > inner.width() && !following && state == Profiler.CaptureState.RECORDING) {
            Rect latest = new Rect(inner.right() - 44, inner.y() + 2, 42, 12);
            if (ui.button(follow, latest, "Latest", Ui.Kind.NORMAL, true)) following = true;
        }

        if (hovered >= 0) {
            var title = screen.fmt.clear().append('#');
            Fmt.appendGrouped(title, buffer.id(hovered)).append(" · ");
            Fmt.appendMs(title, buffer.durationNs(hovered) / 1e6).append(" ms");
            byte flag = buffer.flags(hovered);
            String detail = (flag & Profiler.FLAG_STUTTER) != 0 ? "Stutter" : (flag & Profiler.FLAG_SLOW) != 0 ? "Slow frame"
                : buffer.id(hovered) == selectedId ? "Selected" : "Click to inspect";
            if ((flag & Profiler.FLAG_INTERFACE) != 0) detail += " · FilaScope open";
            float tx = (float) (inner.x() + hovered * BAR - position + BAR / 2);
            ui.tip(barsTip, tx, inner.y() - 2, title, detail);
            long id = buffer.id(hovered);
            if (ui.click(inner)) screen.profiler().ifPresent(profiler -> select(profiler, id, now));
        }
    }

    private void inspector(Ui ui, Profiler profiler, Rect r, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        float left = Math.min(150, r.width() * 0.3f);
        Rect summary = new Rect(r.x(), r.y(), left, r.height());
        Rect lanes = new Rect(r.x() + left + 16, r.y(), r.width() - left - 16, r.height());
        canvas.line(lanes.x() - 8, r.y() + 2, lanes.x() - 8, r.bottom() - 2, 0.5f, Theme.HAIRLINE);

        // Navigation applies to the selection, or starts from the newest frame.
        float by = summary.bottom() - 15;
        float bw = (summary.width() - 9) / 4;
        Ui.Icon[] icons = {Ui.Icon.SPIKE_PREVIOUS, Ui.Icon.PREVIOUS, Ui.Icon.NEXT, Ui.Icon.SPIKE_NEXT};
        String[] tips = {"Previous slow frame", "Previous frame", "Next frame", "Next slow frame"};
        for (int i = 0; i < 4; i++) {
            Rect b = new Rect(summary.x() + i * (bw + 3), by, bw, 14);
            if (ui.iconButton(steps[i], b, icons[i], null, Ui.Kind.NORMAL, true)) step(profiler, i == 1 || i == 2 ? (i == 1 ? -1 : 1) : 0,
                i == 0 ? -1 : i == 3 ? 1 : 0, now);
            if (ui.hover(b)) ui.tip(steps[i], b.x() + b.width() / 2, b.y(), tips[i], i == 0 || i == 3 ? "Shift + arrow" : "Arrow keys");
        }

        float noteAlpha = note.to(stepNote != null && now - stepNoteAt < 1.8 ? 1 : 0, now).unit(now);
        if (noteAlpha > 0.01f && stepNote != null) {
            canvas.text(Theme.SMALL_STRONG, stepNote, summary.x() + summary.width() / 2, by - 5 + (1 - noteAlpha) * 2,
                Theme.alpha(Theme.INK_2, noteAlpha), Canvas.Align.CENTER);
        }
        if (selectedFrame == null) {
            canvas.text(Theme.LABEL, "FRAME", summary.x(), summary.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
            canvas.text(Theme.BODY, "Select a frame", summary.x(), summary.y() + 20, Theme.INK_2, Canvas.Align.LEFT);
            canvas.text(Theme.SMALL, "Click a bar, or step to the", summary.x(), summary.y() + 32, Theme.INK_3, Canvas.Align.LEFT);
            canvas.text(Theme.SMALL, "next slow frame.", summary.x(), summary.y() + 40, Theme.INK_3, Canvas.Align.LEFT);
            LiveView.empty(canvas, lanes, "Section timeline", "The selected frame's measured sections appear here.");
            return;
        }
        var frame = selectedFrame.summary();
        var heading = fmt.clear().append("FRAME #");
        Fmt.appendGrouped(heading, frame.id());
        canvas.text(Theme.LABEL, heading, summary.x(), summary.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        var duration = fmt.ms(frame.durationNs() / 1e6);
        canvas.text(Theme.FIGURE.withSize(18), duration, summary.x() - 0.5f, summary.y() + 13 + Theme.FIGURE.withSize(18).capHeight(),
            Theme.INK, Canvas.Align.LEFT);
        float unitX = summary.x() + Theme.FIGURE.withSize(18).width(duration) + 3;
        canvas.text(Theme.SMALL_STRONG, "ms", unitX, summary.y() + 13 + Theme.FIGURE.withSize(18).capHeight(), Theme.INK_3, Canvas.Align.LEFT);
        var fps = fmt.clear();
        Fmt.appendFixed(fps, 1e9 / frame.durationNs(), 0).append(" fps equivalent");
        canvas.text(Theme.SMALL, fps, summary.x(), summary.y() + 41, Theme.INK_3, Canvas.Align.LEFT);
        float tagX = summary.x();
        float tagY = summary.y() + 49;
        if (frame.stutter()) tagX = tag(canvas, tagX, tagY, "STUTTER", Theme.STUTTER);
        else if (frame.slow()) tagX = tag(canvas, tagX, tagY, "SLOW", Theme.SLOW);
        if (frame.interfaceOpen()) tag(canvas, tagX, tagY, "FILASCOPE OPEN", Theme.INK_3);
        var rendering = selectedFrame.rendering();
        float gaugeY = tagY + 22;
        if (gaugeY + 20 < by) {
            gaugeLine(canvas, summary, gaugeY, "Entities", rendering.submittedEntities());
            gaugeLine(canvas, summary, gaugeY + 9, "Visible sections", rendering.vanillaVisibleSections());
            if (gaugeY + 29 < by) gaugeLine(canvas, summary, gaugeY + 18, "Chunk queue", rendering.vanillaChunkQueue());
        }
        lanes(ui, lanes, frame.durationNs(), now);
    }

    private void lanes(Ui ui, Rect r, long frameNs, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        float labelWidth = 62;
        float valueWidth = 64;
        Rect axis = new Rect(r.x() + labelWidth, r.y(), r.width() - labelWidth - valueWidth, r.height());
        canvas.text(Theme.LABEL, "SECTION", r.x(), r.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.LABEL, "WITHIN THE FRAME", axis.x(), r.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.LABEL, "TOTAL · CALLS", r.right(), r.y() + 5, Theme.INK_3, Canvas.Align.RIGHT);
        var sections = selectedFrame.sections();
        int all = Profiler.Section.values().length;
        float spare = r.height() - 26;
        // Unmeasured sections keep their rows when there is room, so the layout stays stable between frames.
        boolean compact = spare < (all + 1) * 9;
        int rows = 1 + (compact ? sections.size() : all);
        float rowHeight = Math.clamp(spare / rows, 8, 11.5f);
        float y = r.y() + 11;
        float progress = (float) reveal.get(now);
        double frameMs = frameNs / 1e6;
        double step = frameMs > 120 ? 50 : frameMs > 60 ? 20 : frameMs > 25 ? 10 : 5;
        for (double t = step; t < frameMs; t += step) {
            float x = (float) (axis.x() + t / frameMs * axis.width());
            canvas.line(x, y, x, y + rowHeight * rows, 0.4f, Theme.HAIRLINE);
        }

        // The whole frame, as the reference every section is measured against.
        float frameLane = y + rowHeight / 2;
        float frameBaseline = y + (rowHeight + Theme.SMALL.capHeight()) / 2;
        canvas.text(Theme.SMALL_STRONG, "Whole frame", r.x(), frameBaseline, Theme.INK, Canvas.Align.LEFT);
        canvas.surface(new Rect(axis.x(), frameLane - 2, Math.max(0.5f, axis.width() * Math.min(1, progress * 1.15f)), 4), Corners.uniform(2),
            Material.solid(0x2EFFFFFF));
        canvas.text(Theme.SMALL_STRONG, fmt.ms(frameMs).append(" ms"), r.right() - 14, frameBaseline, Theme.INK, Canvas.Align.RIGHT);
        int row = 1;
        for (var section : Profiler.Section.values()) {
            Profiler.SectionTiming timing = null;
            for (var candidate : sections) if (candidate.section() == section) timing = candidate;
            if (timing == null && compact) continue;
            float rowTop = y + row * rowHeight;
            float baseline = rowTop + (rowHeight + Theme.SMALL.capHeight()) / 2;
            Rect hit = new Rect(r.x(), rowTop, r.width(), rowHeight);
            boolean hot = ui.hover(hit);
            if (hot) canvas.surface(new Rect(r.x() - 3, rowTop, r.width() + 6, rowHeight), Corners.uniform(3), Material.solid(0x0FFFFFFF));
            canvas.text(Theme.SMALL, SectionNames.label(section), r.x(), baseline, timing == null ? Theme.INK_4 : Theme.INK_2, Canvas.Align.LEFT);
            float lane = rowTop + rowHeight / 2;
            canvas.line(axis.x(), lane, axis.right(), lane, 0.4f, Theme.HAIRLINE);
            float local = Math.clamp(progress * 1.25f - row * 0.04f, 0, 1);
            if (timing != null) {
                float start = (float) (axis.x() + Math.min(1, timing.firstOffsetNs() / (double) frameNs) * axis.width());
                float barHeight = Math.min(4.5f, rowHeight - 3.5f);
                if (timing.calls() == 1) {
                    float width = (float) (Math.min(1, timing.totalNs() / (double) frameNs) * axis.width());
                    width = Math.max(1, Math.min(width, axis.right() - start)) * local;
                    canvas.surface(new Rect(start, lane - barHeight / 2, Math.max(0.6f, width), barHeight), Corners.uniform(1.2f),
                        Material.solid(Theme.alpha(Theme.SIGNAL, hot ? 1 : 0.85f)));
                } else {
                    // Repeated calls can be disjoint: mark the first call and state the count instead of a span.
                    canvas.surface(new Rect(start - 0.6f, lane - barHeight / 2 - 0.5f, 1.4f, barHeight + 1), Corners.uniform(0.6f),
                        Material.solid(Theme.alpha(Theme.SIGNAL, local)));
                    var calls = fmt.clear().append('×');
                    Fmt.appendGrouped(calls, timing.calls());
                    canvas.text(Theme.SMALL_STRONG, calls, start + 3, baseline, Theme.alpha(Theme.SIGNAL, local), Canvas.Align.LEFT);
                }
                canvas.text(Theme.SMALL_STRONG, fmt.ms(timing.totalNs() / 1e6).append(" ms"), r.right() - 14, baseline, Theme.INK, Canvas.Align.RIGHT);
                canvas.text(Theme.SMALL, fmt.integer(timing.calls()), r.right(), baseline, Theme.INK_3, Canvas.Align.RIGHT);
                if (hot) {
                    var title = fmt.clear().append(SectionNames.label(section)).append(" · first at ");
                    Fmt.appendMs(title, timing.firstOffsetNs() / 1e6).append(" ms");
                    ui.tip(hit, Math.max(start, ui.mouseX()), rowTop, title,
                        timing.calls() == 1 ? SectionNames.detail(section) : "Several calls; the total may span gaps");
                }
            } else {
                canvas.text(Theme.SMALL, "–", r.right() - 14, baseline, Theme.INK_4, Canvas.Align.RIGHT);
                if (hot) ui.tip(hit, ui.mouseX(), rowTop, SectionNames.label(section) + " not measured",
                    "Not reached in this frame, or bypassed by the renderer");
            }
            row++;
        }
        float footer = y + row * rowHeight + 8;
        if (footer < r.bottom() + 2) {
            String note = "Inclusive CPU-side times. Sections nest, so totals overlap.";
            if (Theme.SMALL.width(note) > r.right() - axis.x()) note = "Sections nest, so totals overlap.";
            canvas.text(Theme.SMALL, note, axis.x(), footer, Theme.INK_4, Canvas.Align.LEFT);
        }
    }

    private void gaugeLine(Canvas canvas, Rect col, float baseline, String label, int value) {
        canvas.text(Theme.SMALL, label, col.x(), baseline, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.SMALL_STRONG, value >= 0 ? screen.fmt.integer(value) : screen.fmt.text("–"), col.right(), baseline,
            value >= 0 ? Theme.INK_2 : Theme.INK_4, Canvas.Align.RIGHT);
    }

    private static float tag(Canvas canvas, float x, float y, String text, int color) {
        float width = Theme.LABEL.width(text) + 8;
        canvas.surface(new Rect(x, y, width, 10), Corners.uniform(5), new Material(Material.Gradient.solid(Theme.alpha(color, 0.16f)),
            1, 0, 0, new Material.Border(0.5f, Theme.alpha(color, 0.6f)), Material.Shadow.NONE, 0));
        canvas.text(Theme.LABEL, text, x + 4, y + 5 + Theme.LABEL.capHeight() / 2, color, Canvas.Align.LEFT);
        return x + width + 3;
    }

    private static int flagColor(byte flag, int base) {
        return (flag & Profiler.FLAG_STUTTER) != 0 ? Theme.STUTTER : (flag & Profiler.FLAG_SLOW) != 0 ? Theme.SLOW : base;
    }

    private void ensure(int quads) {
        if (rects.length < quads * 4) {
            rects = new float[quads * 4];
            colors = new int[quads];
        }
    }

    /** Moves by one frame, or to the previous or next slow frame. */
    private void step(Profiler profiler, int frames, int spikes, double now) {
        int n = buffer.size();
        if (n == 0) return;
        int index = selectedId >= 0 ? (int) (selectedId - buffer.firstId()) : spikes < 0 || frames < 0 ? n : -1;
        if (frames != 0) {
            index = Math.clamp(index + frames, 0, n - 1);
        } else {
            int i = index + spikes;
            while (i >= 0 && i < n && (buffer.flags(i) & (Profiler.FLAG_SLOW | Profiler.FLAG_STUTTER)) == 0) i += spikes;
            if (i < 0 || i >= n) {
                stepNote = spikes < 0 ? "No earlier slow frame" : "No later slow frame";
                stepNoteAt = now;
                return;
            }
            index = i;
        }
        select(profiler, buffer.id(index), now);
    }

    @Override
    boolean keyPressed(KeyEvent event) {
        var profiler = screen.profiler().orElse(null);
        if (profiler == null) return false;
        double now = screen.now();
        if (event.isLeft() || event.isRight()) {
            int direction = event.isLeft() ? -1 : 1;
            if (event.hasShiftDown()) step(profiler, 0, direction, now);
            else step(profiler, direction, 0, now);
            return true;
        }
        if (event.key() == InputConstants.KEY_HOME && buffer.size() > 0) {
            select(profiler, buffer.id(0), now);
            return true;
        }
        if (event.key() == InputConstants.KEY_END && buffer.size() > 0) {
            select(profiler, buffer.id(buffer.size() - 1), now);
            return true;
        }
        if (event.key() == InputConstants.KEY_SPACE) {
            switch (profiler.captureState()) {
                case RECORDING -> profiler.pauseCapture();
                case PAUSED -> profiler.resumeCapture();
                default -> {
                    if (profiler.config().enabled()) profiler.startCapture();
                }
            }
            return true;
        }
        return false;
    }
}
