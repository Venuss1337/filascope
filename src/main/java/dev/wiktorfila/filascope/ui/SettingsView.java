package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.util.function.UnaryOperator;
import net.minecraft.client.KeyMapping;

/**
 * Profiling configuration, HUD preferences, presentation and shortcuts. Two columns when there is room,
 * one otherwise, scrolling inertially when the page is taller than the slab. Destructive changes ask once more.
 */
final class SettingsView extends View {
    private static final int[] HISTORY = {300, 600, 1200, 2400, 4096};
    private static final int[] CAPTURE = {600, 2400, 6000, 20000};
    private static final double CONFIRM_SECONDS = 4;
    private final Scroller scroller = new Scroller();
    private final Ui.Widget enabled = new Ui.Widget();
    private final Ui.Widget history = new Ui.Widget();
    private final Ui.Widget capture = new Ui.Widget();
    private final Ui.Widget sampling = new Ui.Widget();
    private final Ui.Widget hud = new Ui.Widget();
    private final Ui.Widget corner = new Ui.Widget();
    private final Ui.Widget cornerY = new Ui.Widget();
    private final Ui.Widget[] metrics = {new Ui.Widget(), new Ui.Widget(), new Ui.Widget(), new Ui.Widget()};
    private final Ui.Widget quality = new Ui.Widget();
    private final Ui.Widget motion = new Ui.Widget();
    private final Anim notice = new Anim(0, Anim.Character.QUICK);
    private float contentHeight;
    private String status;
    private boolean statusError;
    private double statusAt = -10;
    private int pendingCapture = -1;
    private double pendingAt;

    SettingsView(ScopeScreen screen) {
        super(screen);
    }

    @Override
    String title() {
        return "Settings";
    }

    @Override
    void draw(Ui ui, Rect area, boolean active) {
        var canvas = ui.canvas;
        double now = ui.now;
        var profiler = screen.profiler().orElse(null);
        scroller.wheel(ui.scroll(area), now);
        float offset = (float) scroller.update(now, contentHeight - area.height());
        boolean twoColumns = area.width() >= 380;
        float gap = 24;
        float columnWidth = twoColumns ? (area.width() - gap) / 2 : area.width();

        try (var clip = canvas.clip(new Rect(area.x() - 4, area.y() - 2, area.width() + 8, area.height() + 4));
             var shift = canvas.transform(0, -offset, 1, 1, 1)) {
            long saved = ui.translate(0, -offset);
            float leftX = area.x();
            float rightX = twoColumns ? area.x() + columnWidth + gap : area.x();
            float y = area.y();
            y = profiling(ui, profiler, new Rect(leftX, y, columnWidth, 0), now);
            float leftBottom;
            float rightBottom;
            if (twoColumns) {
                leftBottom = appearance(ui, new Rect(leftX, y + 10, columnWidth, 0), now);
                rightBottom = hudSettings(ui, new Rect(rightX, area.y(), columnWidth, 0), now);
                rightBottom = shortcuts(ui, new Rect(rightX, rightBottom + 10, columnWidth, 0));
                canvas.line(rightX - gap / 2, area.y() + 2, rightX - gap / 2, Math.max(leftBottom, rightBottom) - 4, 0.5f, Theme.HAIRLINE);
            } else {
                y = hudSettings(ui, new Rect(leftX, y + 10, columnWidth, 0), now);
                y = appearance(ui, new Rect(leftX, y + 10, columnWidth, 0), now);
                leftBottom = shortcuts(ui, new Rect(leftX, y + 10, columnWidth, 0));
                rightBottom = leftBottom;
            }
            contentHeight = Math.max(leftBottom, rightBottom) - area.y() + 6;
            ui.restore(saved);
        }
        if (offset > 0.5f) canvas.line(area.x(), area.y() - 1, area.right(), area.y() - 1, 0.5f, Theme.HAIRLINE_STRONG);
        if (offset < contentHeight - area.height() - 0.5f) canvas.line(area.x(), area.bottom() + 1, area.right(), area.bottom() + 1, 0.5f, Theme.HAIRLINE_STRONG);
        float shown = notice.to(status != null && now - statusAt < 2.5 ? 1 : 0, now).unit(now);
        if (shown > 0.01f && status != null) {
            float width = Theme.SMALL_STRONG.width(status) + 14;
            Rect toast = new Rect(area.right() - width, area.bottom() - 14 + (1 - shown) * 4, width, 13);
            try (var fade = canvas.transform(0, 0, 1, 1, shown)) {
                canvas.surface(toast, Corners.uniform(6.5f), Theme.TOOLTIP);
                canvas.text(Theme.SMALL_STRONG, status, toast.x() + 7, Ui.baseline(toast, Theme.SMALL_STRONG), statusError ? Theme.STUTTER : Theme.GOOD,
                    Canvas.Align.LEFT);
            }
        }
    }

    private float profiling(Ui ui, Profiler profiler, Rect col, double now) {
        var canvas = ui.canvas;
        float y = col.y();
        canvas.text(Theme.LABEL, "PROFILING", col.x(), y + 5, Theme.INK_3, Canvas.Align.LEFT);
        y += 14;
        if (profiler == null) {
            canvas.text(Theme.SMALL, "Available once the client has started.", col.x(), y + 6, Theme.INK_3, Canvas.Align.LEFT);
            return y + 14;
        }
        var config = profiler.config();
        Rect toggle = new Rect(col.right() - 20, y + 3, 20, 11);
        label(canvas, col, y, "Collect measurements", "Turning off pauses capture and clears live history");
        if (ui.toggle(enabled, toggle, config.enabled(), true)) {
            configure(profiler, new Profiler.Config(!config.enabled(), config.historyLimit(), config.captureLimit(), config.modSampling()), now);
        }
        y += 26;

        label(canvas, col, y, "Rolling window", "Frames behind live statistics. Changing it clears them.");
        y += 22;
        int h = ui.segmented(history, new Rect(col.x(), y, col.width(), 14), labels(HISTORY, config.historyLimit()),
            selection(HISTORY, config.historyLimit()), true);
        if (h >= 0) {
            int value = value(HISTORY, config.historyLimit(), h);
            if (value != config.historyLimit()) {
                configure(profiler, new Profiler.Config(config.enabled(), value, config.captureLimit(), config.modSampling()), now);
            }
        }
        y += 22;

        int frames = profiler.recordedCount();
        boolean confirming = pendingCapture >= 0 && now - pendingAt < CONFIRM_SECONDS;
        canvas.text(Theme.BODY_STRONG, "Capture length", col.x(), y + 7, Theme.INK, Canvas.Align.LEFT);
        if (confirming) {
            var warning = screen.fmt.clear().append("Click again to clear ");
            Fmt.appendGrouped(warning, frames).append(" captured frames");
            canvas.text(Theme.SMALL_STRONG, warning, col.x(), y + 16, Theme.SLOW, Canvas.Align.LEFT);
        } else {
            canvas.text(Theme.SMALL, "Most recent frames a capture keeps", col.x(), y + 16, Theme.INK_3, Canvas.Align.LEFT);
        }
        y += 22;
        int c = ui.segmented(capture, new Rect(col.x(), y, col.width(), 14), labels(CAPTURE, config.captureLimit()),
            selection(CAPTURE, config.captureLimit()), true);
        if (c >= 0) {
            int value = value(CAPTURE, config.captureLimit(), c);
            if (value != config.captureLimit()) {
                if (frames > 0 && !(confirming && pendingCapture == value)) {
                    pendingCapture = value;
                    pendingAt = now;
                } else {
                    pendingCapture = -1;
                    configure(profiler, new Profiler.Config(config.enabled(), config.historyLimit(), value, config.modSampling()), now);
                }
            }
        }
        y += 22;

        Rect samplingToggle = new Rect(col.right() - 20, y + 3, 20, 11);
        label(canvas, col, y, "Sample mod activity", "Ten stack samples a second, shown on the Mods page");
        if (ui.toggle(sampling, samplingToggle, config.modSampling(), config.enabled())) {
            configure(profiler, new Profiler.Config(config.enabled(), config.historyLimit(), config.captureLimit(), !config.modSampling()), now);
        }
        return y + 24;
    }

    private float appearance(Ui ui, Rect col, double now) {
        var canvas = ui.canvas;
        var settings = Interface.settings();
        float y = col.y();
        canvas.text(Theme.LABEL, "APPEARANCE", col.x(), y + 5, Theme.INK_3, Canvas.Align.LEFT);
        y += 14;
        label(canvas, col, y, "Glass", "Frosted blurs the world behind the profiler");
        y += 22;
        int q = ui.segmented(quality, new Rect(col.x(), y, col.width(), 14), new CharSequence[]{"Frosted", "Clear", "Solid"},
            settings.quality().ordinal(), true);
        if (q >= 0 && q != settings.quality().ordinal()) apply(s -> s.withQuality(Theme.Quality.values()[q]), now);
        y += 22;
        Rect motionToggle = new Rect(col.right() - 20, y + 3, 20, 11);
        label(canvas, col, y, "Reduce motion", "Values and pages change without movement");
        if (ui.toggle(motion, motionToggle, settings.reducedMotion(), true)) apply(s -> s.withReducedMotion(!s.reducedMotion()), now);
        return y + 24;
    }

    private float hudSettings(Ui ui, Rect col, double now) {
        var canvas = ui.canvas;
        var settings = Interface.settings();
        float y = col.y();
        canvas.text(Theme.LABEL, "GAMEPLAY HUD", col.x(), y + 5, Theme.INK_3, Canvas.Align.LEFT);
        y += 14;
        Rect toggle = new Rect(col.right() - 20, y + 3, 20, 11);
        label(canvas, col, y, "Show HUD", "Clear glass without blur, so it stays inexpensive");
        if (ui.toggle(hud, toggle, settings.hudVisible(), true)) apply(s -> s.withHudVisible(!s.hudVisible()), now);
        y += 28;

        // Position: a miniature screen whose HUD marker glides to the chosen corner.
        label(canvas, col, y, "Position", "Click a corner of the screen");
        Rect screenRect = new Rect(col.right() - 60, y + 1, 60, 34);
        canvas.surface(screenRect, Corners.uniform(5), Theme.WELL);
        var current = settings.hudCorner();
        if (!corner.initialized) {
            corner.initialized = true;
            corner.position.jump(current.right() ? 1 : 0, now);
            cornerY.position.jump(current.bottom() ? 1 : 0, now);
        }
        float fx = (float) corner.position.to(current.right() ? 1 : 0, now).get(now);
        float fy = (float) cornerY.position.to(current.bottom() ? 1 : 0, now).get(now);
        float markerW = 19, markerH = 9;
        for (var option : UiSettings.Corner.values()) {
            Rect quadrant = new Rect(screenRect.x() + (option.right() ? screenRect.width() / 2 : 0),
                screenRect.y() + (option.bottom() ? screenRect.height() / 2 : 0), screenRect.width() / 2, screenRect.height() / 2);
            if (option != current && ui.hover(quadrant)) {
                Rect ghost = new Rect(screenRect.x() + 3 + (option.right() ? screenRect.width() - markerW - 6 : 0),
                    screenRect.y() + 3 + (option.bottom() ? screenRect.height() - markerH - 6 : 0), markerW, markerH);
                canvas.surface(ghost, Corners.uniform(2.5f), new Material(Material.Gradient.solid(0x0FFFFFFF), 1, 0, 0,
                    new Material.Border(0.5f, 0x40FFFFFF), Material.Shadow.NONE, 0));
            }
            if (ui.click(quadrant)) apply(s -> s.withHudCorner(option), now);
        }
        Rect marker = new Rect(screenRect.x() + 3 + fx * (screenRect.width() - markerW - 6),
            screenRect.y() + 3 + fy * (screenRect.height() - markerH - 6), markerW, markerH);
        canvas.surface(marker, Corners.uniform(2.5f), Theme.LENS);
        canvas.rectangle(new Rect(marker.x() + 3, marker.y() + 3, 6, 1.3f), Theme.INK_2);
        canvas.rectangle(new Rect(marker.x() + 3, marker.y() + 5.6f, 12.5f, 0.8f), Theme.SIGNAL_SOFT);
        y += 42;

        label(canvas, col, y, "Contents", "Frame rate is always shown");
        y += 22;
        String[] names = {"Graph", "Frame time", "Tick", "Memory"};
        boolean[] values = {settings.hudGraph(), settings.hudFrameTime(), settings.hudTick(), settings.hudMemory()};
        float x = col.x();
        for (int i = 0; i < names.length; i++) {
            float w = Theme.SMALL_STRONG.width(names[i]) + 18;
            if (x + w > col.right()) {
                x = col.x();
                y += 16;
            }
            if (ui.chip(metrics[i], new Rect(x, y, w, 12), names[i], values[i])) {
                int index = i;
                apply(s -> switch (index) {
                    case 0 -> s.withHudGraph(!s.hudGraph());
                    case 1 -> s.withHudFrameTime(!s.hudFrameTime());
                    case 2 -> s.withHudTick(!s.hudTick());
                    default -> s.withHudMemory(!s.hudMemory());
                }, now);
            }
            x += w + 5;
        }
        return y + 18;
    }

    private float shortcuts(Ui ui, Rect col) {
        var canvas = ui.canvas;
        float y = col.y();
        canvas.text(Theme.LABEL, "SHORTCUTS", col.x(), y + 5, Theme.INK_3, Canvas.Align.LEFT);
        y += 12;
        y = shortcut(canvas, col, y, "Open or close FilaScope", key(Interface.openKey));
        y = shortcut(canvas, col, y, "Show or hide the HUD", key(Interface.hudKey));
        y = shortcut(canvas, col, y, "Start or stop a capture", key(Interface.captureKey));
        y = shortcut(canvas, col, y, "Next or previous page", "Tab");
        y = shortcut(canvas, col, y, "Step frames, slow frames", "← →  Shift");
        y = shortcut(canvas, col, y, "Pause or resume recording", "Space");
        canvas.text(Theme.SMALL, "Rebind keys in Options, Controls, Key Binds.", col.x(), y + 7, Theme.INK_4, Canvas.Align.LEFT);
        return y + 10;
    }

    private static String key(KeyMapping mapping) {
        return mapping.isUnbound() ? "Not bound" : mapping.getTranslatedKeyMessage().getString();
    }

    private static float shortcut(Canvas canvas, Rect col, float y, String action, String keys) {
        float baseline = y + 7.5f;
        canvas.text(Theme.SMALL, action, col.x(), baseline, Theme.INK_2, Canvas.Align.LEFT);
        float width = Theme.SMALL_STRONG.width(keys) + 9;
        Rect cap = new Rect(col.right() - width, y + 1.5f, width, 10);
        canvas.surface(cap, Corners.uniform(3), Theme.control(0x1AFFFFFF, 0x0DFFFFFF, 0x2EFFFFFF, 0.8f));
        canvas.text(Theme.SMALL_STRONG, keys, cap.x() + 4.5f, Ui.baseline(cap, Theme.SMALL_STRONG), Theme.INK, Canvas.Align.LEFT);
        return y + 13;
    }

    private void label(Canvas canvas, Rect col, float y, String title, String detail) {
        canvas.text(Theme.BODY_STRONG, title, col.x(), y + 7, Theme.INK, Canvas.Align.LEFT);
        canvas.text(Theme.SMALL, detail, col.x(), y + 16, Theme.INK_3, Canvas.Align.LEFT);
    }

    private void configure(Profiler profiler, Profiler.Config next, double now) {
        try {
            profiler.configure(next);
            report("Saved", false, now);
        } catch (IOException failure) {
            report("Could not save profiling settings", true, now);
        }
    }

    private void apply(UnaryOperator<UiSettings> change, double now) {
        boolean saved = Interface.update(change.apply(Interface.settings()));
        report(saved ? "Saved" : "Applied, but not saved", !saved, now);
    }

    private void report(String message, boolean error, double now) {
        status = message;
        statusError = error;
        statusAt = now;
    }

    private static CharSequence[] labels(int[] presets, int current) {
        boolean custom = index(presets, current) < 0;
        var labels = new CharSequence[presets.length + (custom ? 1 : 0)];
        int i = 0;
        if (custom) labels[i++] = Fmt.appendGrouped(new StringBuilder(), current);
        for (int preset : presets) labels[i++] = Fmt.appendGrouped(new StringBuilder(), preset);
        return labels;
    }

    private static int selection(int[] presets, int current) {
        return Math.max(0, index(presets, current));
    }

    private static int index(int[] presets, int current) {
        for (int i = 0; i < presets.length; i++) if (presets[i] == current) return i;
        return -1;
    }

    private static int value(int[] presets, int current, int clicked) {
        boolean custom = index(presets, current) < 0;
        if (custom) return clicked == 0 ? current : presets[clicked - 1];
        return presets[clicked];
    }
}
