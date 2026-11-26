package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.animation.Colors;
import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filamcui.text.TextStyle;

/**
 * Per-interface immediate-mode helper. Input events are queued by the screen and consumed during the next
 * extraction, where the layout that the user saw is known. Widgets keep their motion in persistent {@link Widget}s.
 */
final class Ui {
    final Tooltip tooltip = new Tooltip();
    Canvas canvas;
    double now;
    private float mouseX = -1e6f, mouseY = -1e6f;
    private float offsetX, offsetY;
    private boolean interactive = true;
    private boolean down;
    private float downX, downY;
    private boolean release;
    private float releaseX, releaseY;
    private double scroll;
    private float scrollX, scrollY;
    private Object captured;

    static final class Widget {
        final Anim hover = new Anim(0, Anim.Character.QUICK);
        final Anim press = new Anim(0, Anim.Character.QUICK);
        final Anim value = new Anim(0, Anim.Character.GLIDE);
        final Anim position = new Anim(0, Anim.Character.GLIDE);
        final Anim size = new Anim(0, Anim.Character.GLIDE);
        boolean initialized;
    }

    enum Kind { QUIET, NORMAL, PRIMARY }

    // Screen input, in screen GUI coordinates.
    void moved(double x, double y) { mouseX = (float) x; mouseY = (float) y; }
    void pressed(double x, double y) { moved(x, y); down = true; downX = (float) x; downY = (float) y; captured = null; }
    void released(double x, double y) { moved(x, y); if (down) { release = true; releaseX = (float) x; releaseY = (float) y; } down = false; }
    void scrolled(double x, double y, double amount) { moved(x, y); scroll += amount; scrollX = (float) x; scrollY = (float) y; }
    void left() { mouseX = mouseY = -1e6f; down = false; }

    void begin(Canvas canvas, double now) {
        this.canvas = canvas;
        this.now = now;
        offsetX = offsetY = 0;
        interactive = true;
        tooltip.begin();
    }

    void end() {
        release = false;
        scroll = 0;
        if (!down) captured = null;
    }

    /** Shifts hit testing to match a canvas translation. Returns the previous offset for {@link #restore}. */
    long translate(float dx, float dy) {
        long previous = (long) Float.floatToRawIntBits(offsetX) << 32 | Integer.toUnsignedLong(Float.floatToRawIntBits(offsetY));
        offsetX += dx;
        offsetY += dy;
        return previous;
    }

    void restore(long previous) {
        offsetX = Float.intBitsToFloat((int) (previous >>> 32));
        offsetY = Float.intBitsToFloat((int) previous);
    }

    boolean interactive(boolean value) {
        boolean previous = interactive;
        interactive = value;
        return previous;
    }

    float screenX(float local) { return local + offsetX; }
    float screenY(float local) { return local + offsetY; }

    /** Requests the tooltip for a hovered target, anchored at a point in the current page coordinates. */
    void tip(Object target, float x, float y, CharSequence heading, CharSequence body) {
        tooltip.request(target, screenX(x), screenY(y), heading, body);
    }

    float mouseX() { return mouseX - offsetX; }
    float mouseY() { return mouseY - offsetY; }
    float downX() { return downX - offsetX; }
    float downY() { return downY - offsetY; }
    boolean mouseDown() { return down && interactive; }

    boolean hover(Rect r) {
        return interactive && inside(r, mouseX(), mouseY()) && (captured == null || !down);
    }

    boolean pressing(Rect r) {
        return down && interactive && inside(r, downX(), downY()) && inside(r, mouseX(), mouseY());
    }

    /** A completed press and release inside the rectangle. */
    boolean click(Rect r) {
        if (!release || !interactive) return false;
        if (inside(r, downX - offsetX, downY - offsetY) && inside(r, releaseX - offsetX, releaseY - offsetY)) {
            release = false;
            return true;
        }
        return false;
    }

    /** True while a drag that began inside the rectangle continues. The first claimant owns the drag. */
    boolean drag(Rect r, Object owner) {
        if (!down || !interactive) return captured == owner && down;
        if (captured == null && inside(r, downX(), downY())) captured = owner;
        return captured == owner;
    }

    /** Wheel notches over the rectangle, positive towards the top. */
    double scroll(Rect r) {
        if (scroll == 0 || !interactive || !inside(r, scrollX - offsetX, scrollY - offsetY)) return 0;
        double value = scroll;
        scroll = 0;
        return value;
    }

    static boolean inside(Rect r, float x, float y) {
        return x >= r.x() && y >= r.y() && x < r.right() && y < r.bottom();
    }

    // Widgets

    /** A text button. Returns true when clicked. */
    boolean button(Widget w, Rect r, CharSequence label, Kind kind, boolean enabled) {
        boolean hot = enabled && hover(r);
        float hover = w.hover.to(hot ? 1 : 0, now).unit(now);
        float press = w.press.to(enabled && pressing(r) ? 1 : 0, now).unit(now);
        int top, bottom, border;
        switch (kind) {
            case PRIMARY -> { top = 0x4D6DA7EC; bottom = 0x336DA7EC; border = 0x806DA7EC; }
            default -> { top = 0x1FFFFFFF; bottom = 0x0FFFFFFF; border = 0x29FFFFFF; }
        }
        float rest = kind == Kind.QUIET ? 0 : 1;
        float fill = enabled ? Math.max(rest, hover) : rest * 0.5f;
        if (fill > 0.01f) {
            float lift = 1 + hover * 0.6f - press * 0.5f;
            canvas.surface(r, Corners.uniform(r.height() / 2), Theme.control(scale(top, lift * fill), scale(bottom, lift * fill),
                scale(border, fill * (0.7f + hover * 0.3f)), 0.6f + hover * 0.4f));
        }
        int ink = !enabled ? Theme.INK_4 : Colors.interpolate(kind == Kind.QUIET ? Theme.INK_2 : Theme.INK, Theme.INK, hover);
        TextStyle style = Theme.BODY_STRONG;
        canvas.text(style, label, r.x() + r.width() / 2, baseline(r, style) + press * 0.35f, ink, Canvas.Align.CENTER);
        return enabled && click(r);
    }

    enum Icon { RECORD, STOP, PAUSE, PREVIOUS, NEXT, SPIKE_PREVIOUS, SPIKE_NEXT }

    /** A compact button with a drawn icon and an optional label. Returns true when clicked. */
    boolean iconButton(Widget w, Rect r, Icon icon, CharSequence label, Kind kind, boolean enabled) {
        CharSequence text = label == null ? "" : label;
        boolean clicked = button(w, r, "", kind, enabled);
        float press = (float) w.press.get(now);
        int ink = !enabled ? Theme.INK_4 : kind == Kind.QUIET ? Colors.interpolate(Theme.INK_2, Theme.INK, (float) w.hover.get(now)) : Theme.INK;
        float textWidth = text.isEmpty() ? 0 : Theme.BODY_STRONG.width(text);
        float iconSize = 5;
        float total = iconSize + (textWidth > 0 ? 4 + textWidth : 0);
        float x = r.x() + (r.width() - total) / 2;
        float cy = r.y() + r.height() / 2 + press * 0.35f;
        drawIcon(icon, x, cy, iconSize, enabled ? icon == Icon.RECORD ? Theme.RECORD : ink : Theme.INK_4);
        if (textWidth > 0) canvas.text(Theme.BODY_STRONG, text, x + iconSize + 4, baseline(r, Theme.BODY_STRONG) + press * 0.35f, ink, Canvas.Align.LEFT);
        return clicked;
    }

    void drawIcon(Icon icon, float x, float cy, float size, int color) {
        float h = size / 2;
        switch (icon) {
            case RECORD -> canvas.surface(new Rect(x, cy - h, size, size), Corners.uniform(h), Material.solid(color));
            case STOP -> canvas.surface(new Rect(x + 0.4f, cy - h + 0.4f, size - 0.8f, size - 0.8f), Corners.uniform(1), Material.solid(color));
            case PAUSE -> {
                canvas.surface(new Rect(x + 0.6f, cy - h, 1.5f, size), Corners.uniform(0.5f), Material.solid(color));
                canvas.surface(new Rect(x + size - 2.1f, cy - h, 1.5f, size), Corners.uniform(0.5f), Material.solid(color));
            }
            case PREVIOUS, SPIKE_PREVIOUS -> chevron(x + size * 0.65f, cy, -1, h, color, icon == Icon.SPIKE_PREVIOUS);
            case NEXT, SPIKE_NEXT -> chevron(x + size * 0.35f, cy, 1, h, color, icon == Icon.SPIKE_NEXT);
        }
    }

    private void chevron(float x, float cy, int direction, float h, int color, boolean doubled) {
        float w = h * 0.75f;
        float[] path = {x - direction * w * 0.5f, cy - h * 0.9f, x + direction * w * 0.5f, cy, x - direction * w * 0.5f, cy + h * 0.9f};
        canvas.polyline(path, 0.8f, color);
        if (doubled) {
            float o = direction * 2.2f;
            float[] second = {x - direction * w * 0.5f + o, cy - h * 0.9f, x + direction * w * 0.5f + o, cy, x - direction * w * 0.5f + o, cy + h * 0.9f};
            canvas.polyline(second, 0.8f, color);
        }
    }

    /** An icon-only control drawn by the caller. Returns hover progress in [0, 1]; click reported separately. */
    float plate(Widget w, Rect r, boolean enabled) {
        float hover = w.hover.to(enabled && hover(r) ? 1 : 0, now).unit(now);
        float press = w.press.to(enabled && pressing(r) ? 1 : 0, now).unit(now);
        if (hover > 0.01f) {
            canvas.surface(r, Corners.uniform(Math.min(r.width(), r.height()) / 2),
                Theme.control(scale(0x24FFFFFF, hover * (1 - press * 0.4f)), scale(0x0FFFFFFF, hover), scale(0x2EFFFFFF, hover), hover));
        }
        return hover;
    }

    /** A switch. Returns true when clicked. */
    boolean toggle(Widget w, Rect r, boolean on, boolean enabled) {
        if (!w.initialized) {
            w.initialized = true;
            w.value.jump(on ? 1 : 0, now);
        }
        float t = w.value.to(on ? 1 : 0, now).unit(now);
        float hover = w.hover.to(enabled && hover(r) ? 1 : 0, now).unit(now);
        float press = w.press.to(enabled && pressing(r) ? 1 : 0, now).unit(now);
        int track = Colors.interpolate(0x2BFFFFFF, 0xE65A9BE6, t);
        if (!enabled) track = Theme.alpha(track, 0.45f);
        canvas.surface(r, Corners.uniform(r.height() / 2), Theme.control(track, Colors.interpolate(0x1AFFFFFF, 0xCC4682D2, t),
            0x26FFFFFF, 0.7f));
        float inset = 1.1f;
        float knob = r.height() - inset * 2;
        float stretch = press * knob * 0.18f;
        float travel = r.width() - knob - inset * 2;
        float x = r.x() + inset + travel * t - stretch * t;
        var knobMaterial = new Material(new Material.Gradient(0xFFFFFFFF, 0xFFE3E9F0, 90), enabled ? 1 : 0.6f, 0, 0,
            new Material.Border(0.4f, 0x33000000), new Material.Shadow(2.5f + hover, 0, 0.7f, 0x59000000), 0.6f);
        canvas.surface(new Rect(x, r.y() + inset, knob + stretch, knob), Corners.uniform(knob / 2), knobMaterial);
        return enabled && click(r);
    }

    /** Equal-width segments with a gliding lens. Returns the clicked segment or -1. */
    int segmented(Widget w, Rect r, CharSequence[] labels, int selected, boolean enabled) {
        int n = labels.length;
        float segment = r.width() / n;
        if (!w.initialized) {
            w.initialized = true;
            w.position.jump(selected, now);
        }
        float position = (float) w.position.to(selected, now).get(now);
        canvas.surface(r, Corners.uniform(r.height() / 2), Theme.WELL);
        Rect lens = new Rect(r.x() + 1 + position * segment, r.y() + 1, segment - 2, r.height() - 2);
        canvas.surface(lens, Corners.uniform(lens.height() / 2), Theme.LENS);
        int clicked = -1;
        for (int i = 0; i < n; i++) {
            Rect cell = new Rect(r.x() + i * segment, r.y(), segment, r.height());
            float closeness = 1 - Math.min(1, Math.abs(position - i));
            boolean hot = enabled && hover(cell) && i != selected;
            int ink = Colors.interpolate(hot ? Theme.INK_2 : Theme.INK_3, Theme.INK, closeness);
            if (!enabled) ink = Theme.INK_4;
            canvas.text(Theme.SMALL_STRONG, labels[i], cell.x() + segment / 2, baseline(cell, Theme.SMALL_STRONG), ink, Canvas.Align.CENTER);
            if (enabled && click(cell)) clicked = i;
        }
        return clicked;
    }

    /** A filter chip. Returns true when clicked. */
    boolean chip(Widget w, Rect r, CharSequence label, boolean on) {
        if (!w.initialized) {
            w.initialized = true;
            w.value.jump(on ? 1 : 0, now);
        }
        float t = w.value.to(on ? 1 : 0, now).unit(now);
        float hover = w.hover.to(hover(r) ? 1 : 0, now).unit(now);
        canvas.surface(r, Corners.uniform(r.height() / 2), Theme.control(
            Colors.interpolate(scale(0x12FFFFFF, 1 + hover), 0x406DA7EC, t), Colors.interpolate(0x08FFFFFF, 0x296DA7EC, t),
            Colors.interpolate(0x24FFFFFF, 0x996DA7EC, t), 0.5f + 0.5f * t));
        float dot = 2.4f;
        float cx = r.x() + 6;
        float cy = r.y() + r.height() / 2;
        canvas.surface(new Rect(cx - dot / 2, cy - dot / 2, dot, dot), Corners.uniform(dot / 2),
            Material.solid(Colors.interpolate(Theme.INK_4, Theme.SIGNAL, t)));
        canvas.text(Theme.SMALL_STRONG, label, cx + 4.5f, baseline(r, Theme.SMALL_STRONG),
            Colors.interpolate(Theme.INK_3, Theme.INK, Math.max(t, hover * 0.5f)), Canvas.Align.LEFT);
        return click(r);
    }

    /** Baseline that centres a style's capitals vertically in a rectangle. */
    static float baseline(Rect r, TextStyle style) {
        return r.y() + (r.height() + style.capHeight()) / 2;
    }

    /** Multiplies the alpha channel, saturating at opaque. */
    static int scale(int argb, float factor) {
        return Math.round(Math.min(255, (argb >>> 24) * Math.max(0, factor))) << 24 | (argb & 0xFFFFFF);
    }
}
