package dev.wiktorfila.filascope.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.wiktorfila.filamcui.animation.Colors;
import dev.wiktorfila.filamcui.animation.Easing;
import dev.wiktorfila.filamcui.animation.MotionClock;
import dev.wiktorfila.filamcui.animation.Timeline;
import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The profiler. One glass slab holds a header with navigation and four pages. A single page spring drives the
 * navigation lens and the horizontal page transition, so both move together and stay interruptible.
 * The game keeps running underneath, and frames measured while this screen is open are flagged as such.
 */
public final class ScopeScreen extends Screen {
    private static final float MAX_WIDTH = 620;
    private static final float MAX_HEIGHT = 352;
    private static final float HEADER = 34;
    private static final Easing OPEN = Easing.cubicBezier(0.2, 0.9, 0.25, 1);
    private final @Nullable Screen parent;
    private final MotionClock clock = new MotionClock();
    private final Timeline presence = new Timeline(List.of(new Timeline.Keyframe(0, 0, Easing.LINEAR),
        new Timeline.Keyframe(0.34, 1, OPEN)));
    private final Anim page = new Anim(0, Anim.Character.GLIDE);
    private final Ui ui = new Ui();
    private final Ui.Widget[] tabs = {new Ui.Widget(), new Ui.Widget(), new Ui.Widget(), new Ui.Widget()};
    private final Ui.Widget status = new Ui.Widget();
    private final Ui.Widget closeButton = new Ui.Widget();
    final Fmt fmt = new Fmt();
    private View[] views;
    private int selected;
    private boolean started;
    private boolean closing;
    private boolean leaving;
    private double now;

    public ScopeScreen(@Nullable Screen parent) {
        super(Component.literal("FilaScope"));
        this.parent = parent;
        views = createViews();
    }

    private View[] createViews() {
        return new View[]{new LiveView(this), new CaptureView(this), new ModsView(this), new SettingsView(this)};
    }

    Optional<Profiler> profiler() {
        return Profiler.client();
    }

    double now() {
        return now;
    }

    int guiScale() {
        return Math.max(1, minecraft.getWindow().getGuiScale());
    }

    void select(int index) {
        if (views == null || index == selected || index < 0 || index >= views.length) return;
        selected = index;
        page.to(index, now);
        views[index].selected(now);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void added() {
        if (views == null) views = createViews();
        profiler().ifPresent(profiler -> profiler.interfaceOpen(true));
    }

    /**
     * Releases pages and their history buffers. Minecraft's mouse handler keeps the last clicked screen for
     * double-click detection until the next click, so a closed screen should hold as little as possible.
     */
    @Override
    public void removed() {
        profiler().ifPresent(profiler -> profiler.interfaceOpen(false));
        views = null;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (minecraft.level == null) extractPanorama(graphics, delta);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (views == null) return;
        now = clock.tick(System.nanoTime(), minecraft.isWindowActive());
        if (!started) {
            started = true;
            presence.play(now, 0, Anim.reduced);
            page.jump(selected, now);
        }
        double shown = presence.sample(now, Anim.reduced);
        if (closing && !presence.active() && shown <= 0.0001) {
            finishClosing();
            return;
        }
        float p = (float) shown;
        var canvas = new Canvas(graphics);
        var window = minecraft.getWindow();
        // Poll the pointer every frame so hover follows the cursor even without movement events.
        if (minecraft.isWindowActive()) ui.moved(minecraft.mouseHandler.getScaledXPos(window), minecraft.mouseHandler.getScaledYPos(window));
        ui.begin(canvas, now);
        boolean interactive = ui.interactive(!closing);

        canvas.surface(new Rect(0, 0, width, height), Corners.uniform(0), new Material(
            new Material.Gradient(Theme.alpha(0x7A05080D, p), Theme.alpha(0xA305070C, p), 90), 1, 0, 0,
            Material.Border.NONE, Material.Shadow.NONE, 0));

        float slabWidth = Math.min(width - 24, MAX_WIDTH);
        float slabHeight = Math.min(height - 20, MAX_HEIGHT);
        float inset = (1 - p) * 10;
        Rect slab = new Rect((width - slabWidth) / 2 + inset, (height - slabHeight) / 2 + inset * 0.6f + (1 - p) * 6,
            slabWidth - inset * 2, slabHeight - inset * 1.2f);
        var quality = Interface.settings().quality();
        canvas.surface(slab, Corners.uniform(18), Theme.slab(quality).withOpacity(Math.clamp(p * 1.15f, 0, 1)));

        float headerAlpha = stagger(p, 0);
        float navAlpha = stagger(p, 0.12f);
        float contentAlpha = stagger(p, 0.24f);
        float rise = (1 - contentAlpha) * 5;
        try (var header = canvas.transform(slab.x(), slab.y(), 1, 1, headerAlpha)) {
            long saved = ui.translate(slab.x(), slab.y());
            header(canvas, slab.width(), navAlpha);
            ui.restore(saved);
        }

        Rect content = new Rect(16, HEADER + 6, slab.width() - 32, slab.height() - HEADER - 18);
        canvas.line(slab.x() + 16, slab.y() + HEADER, slab.right() - 16, slab.y() + HEADER, 0.5f, Theme.alpha(Theme.HAIRLINE, headerAlpha));
        double position = page.get(now);
        try (var clip = canvas.clip(new Rect(slab.x() + 1, slab.y() + HEADER + 1, slab.width() - 2, slab.height() - HEADER - 2))) {
            for (int i = 0; i < views.length; i++) {
                double distance = i - position;
                if (Math.abs(distance) >= 0.98) continue;
                float alpha = (float) Math.clamp(1 - Math.abs(distance) * 1.35, 0, 1) * contentAlpha;
                if (alpha <= 0.01f) continue;
                float shift = (float) (distance * 34);
                try (var view = canvas.transform(slab.x() + shift, slab.y() + rise, 1, 1, alpha)) {
                    long saved = ui.translate(slab.x() + shift, slab.y() + rise);
                    boolean wasInteractive = ui.interactive(interactive && i == selected);
                    views[i].draw(ui, content, i == selected);
                    ui.interactive(wasInteractive);
                    ui.restore(saved);
                }
            }
        }
        ui.tooltip.draw(canvas, now, new Rect(0, 0, width, height));
        ui.end();
    }

    private static float stagger(float progress, float delay) {
        return (float) Easing.STANDARD.apply(Math.clamp((progress - delay) / (1 - delay), 0, 1));
    }

    private void header(Canvas canvas, float slabWidth, float navAlpha) {
        // Mark: a small lens with a lit rim, the product's only ornament.
        float markY = HEADER / 2;
        canvas.surface(new Rect(16, markY - 5.5f, 11, 11), Corners.uniform(5.5f), new Material(
            new Material.Gradient(0xFF8CC2F5, 0xFF3F6FB8, 120), 1, 0, 0.1f, new Material.Border(0.5f, 0x99FFFFFF),
            new Material.Shadow(4, 0, 1, 0x4D000000), 1));
        canvas.surface(new Rect(19.2f, markY - 2.3f, 4.6f, 4.6f), Corners.uniform(2.3f), Material.solid(0xE6F5F9FF));
        canvas.text(Theme.TITLE, "FilaScope", 32, markY + Theme.TITLE.capHeight() / 2, Theme.INK, Canvas.Align.LEFT);

        // Navigation: text tabs sharing one lens that follows the page spring.
        String[] names = {views[0].title(), views[1].title(), views[2].title(), views[3].title()};
        float[] widths = new float[names.length];
        float total = 0;
        for (int i = 0; i < names.length; i++) {
            widths[i] = Theme.BODY_STRONG.width(names[i]) + 18;
            total += widths[i];
        }
        float navX = (slabWidth - total) / 2;
        float navY = markY - 8;
        if (navX < 96) navX = Math.max(96, slabWidth - total - 120);
        try (var fade = canvas.transform(0, 0, 1, 1, navAlpha)) {
            double position = page.get(now);
            int low = (int) Math.floor(Math.clamp(position, 0, names.length - 1));
            int high = Math.min(names.length - 1, low + 1);
            float fraction = (float) Math.clamp(position - low, 0, 1);
            float lowX = navX;
            for (int i = 0; i < low; i++) lowX += widths[i];
            float highX = lowX + widths[low];
            float lensX = lowX + (highX - lowX) * fraction;
            float lensW = widths[low] + (widths[high] - widths[low]) * fraction;
            // Overshoot of the spring stretches the lens slightly, which reads as momentum.
            float stretch = (float) Math.min(6, Math.abs(position - page.target()) * 10);
            Rect lens = new Rect(lensX + 1 - stretch / 2, navY + 1, lensW - 2 + stretch, 14);
            canvas.surface(new Rect(navX, navY, total, 16), Corners.uniform(8), Theme.WELL);
            canvas.surface(lens, Corners.uniform(7), Theme.LENS);
            float x = navX;
            for (int i = 0; i < names.length; i++) {
                Rect tab = new Rect(x, navY, widths[i], 16);
                float closeness = (float) (1 - Math.min(1, Math.abs(position - i)));
                float hover = tabs[i].hover.to(ui.hover(tab) && i != selected ? 1 : 0, now).unit(now);
                int ink = Colors.interpolate(Colors.interpolate(Theme.INK_3, Theme.INK_2, hover), Theme.INK, closeness);
                canvas.text(Theme.BODY_STRONG, names[i], x + widths[i] / 2, Ui.baseline(tab, Theme.BODY_STRONG), ink, Canvas.Align.CENTER);
                if (ui.click(tab)) select(i);
                x += widths[i];
            }
        }

        // Capture status, which also navigates to the capture page.
        var profiler = profiler().orElse(null);
        Rect close = new Rect(slabWidth - 28, markY - 7, 14, 14);
        float closeHover = ui.plate(closeButton, close, true);
        float c = 2.6f;
        int closeInk = Colors.interpolate(Theme.INK_3, Theme.INK, closeHover);
        canvas.line(close.x() + 7 - c, markY - c, close.x() + 7 + c, markY + c, 0.8f, closeInk);
        canvas.line(close.x() + 7 - c, markY + c, close.x() + 7 + c, markY - c, 0.8f, closeInk);
        if (ui.click(close)) onClose();
        if (ui.hover(close)) ui.tip(closeButton, close.x() + 7, close.y(), "Close", "Esc");

        if (profiler == null) return;
        var state = profiler.captureState();
        int frames = profiler.recordedCount();
        var label = fmt.clear();
        int dotColor;
        switch (state) {
            case RECORDING -> { label.append("Recording · "); Fmt.appendGrouped(label, frames); dotColor = Theme.RECORD; }
            case PAUSED -> { label.append("Paused · "); Fmt.appendGrouped(label, frames); dotColor = Theme.SLOW; }
            default -> {
                if (frames > 0) { label.append("Captured · "); Fmt.appendGrouped(label, frames); }
                else label.append("No capture");
                dotColor = Theme.INK_4;
            }
        }
        float labelWidth = Theme.SMALL_STRONG.width(label);
        Rect pill = new Rect(close.x() - 8 - labelWidth - 17, markY - 7, labelWidth + 17, 14);
        float hover = ui.plate(status, pill, true);
        float pulse = state == Profiler.CaptureState.RECORDING && !Anim.reduced ? (float) (0.7 + 0.3 * Math.cos(now * Math.PI * 1.1)) : 1;
        canvas.surface(new Rect(pill.x() + 6, markY - 1.6f, 3.2f, 3.2f), Corners.uniform(1.6f), Material.solid(Theme.alpha(dotColor, pulse)));
        canvas.text(Theme.SMALL_STRONG, label, pill.x() + 12, markY + Theme.SMALL_STRONG.capHeight() / 2,
            Colors.interpolate(Theme.INK_2, Theme.INK, hover), Canvas.Align.LEFT);
        if (ui.click(pill)) select(1);
    }

    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        if (Anim.reduced || !started) {
            finishClosing();
        } else {
            presence.reverse(now, false);
        }
    }

    private void reopen() {
        if (!closing || leaving) return;
        closing = false;
        presence.reverse(now, Anim.reduced);
    }

    private void finishClosing() {
        if (leaving) return;
        leaving = true;
        // Screen changes during extraction would replace the screen mid-frame. Defer to the client queue.
        minecraft.schedule(() -> {
            if (minecraft.gui.screen() == this) minecraft.gui.setScreen(parent);
        });
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (Interface.openKey.matches(event)) {
            if (closing) reopen();
            else onClose();
            return true;
        }
        if (closing || views == null) return event.isEscape() || super.keyPressed(event);
        if (views[selected].keyPressed(event)) return true;
        if (Interface.captureKey.matches(event)) {
            Interface.toggleCapture();
            return true;
        }
        if (event.isCycleFocus()) {
            select(Math.floorMod(selected + (event.hasShiftDown() ? -1 : 1), views.length));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return !closing && views != null && views[selected].charTyped(event);
    }

    @Override
    public void mouseMoved(double x, double y) {
        ui.moved(x, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) ui.pressed(event.x(), event.y());
        // Clicks are queued for the next frame. Reporting them as unconsumed keeps Minecraft's double-click
        // tracker from holding this screen after it closes. Nothing else handles an unconsumed screen click.
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) ui.released(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        ui.moved(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        ui.scrolled(x, y, scrollY != 0 ? scrollY : -scrollX);
        return true;
    }

}
