package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;

/**
 * One tooltip per interface. A short dwell precedes the first tooltip. Moving between targets while one is
 * visible swaps content immediately and glides to the new anchor.
 */
final class Tooltip {
    private static final double DWELL = 0.32;
    private static final double WARM = 0.35;
    private final Anim alpha = new Anim(0, Anim.Character.QUICK);
    private final Anim x = new Anim(0, Anim.Character.GLIDE);
    private final Anim y = new Anim(0, Anim.Character.GLIDE);
    private final StringBuilder title = new StringBuilder();
    private final StringBuilder detail = new StringBuilder();
    private final StringBuilder requestTitle = new StringBuilder();
    private final StringBuilder requestDetail = new StringBuilder();
    private Object owner;
    private Object requested;
    private float anchorX, anchorY;
    private double since;
    private double lastVisible = -10;
    private boolean placed;

    void begin() {
        requested = null;
    }

    /** Call while the target is hovered. Text is copied. */
    void request(Object target, float x, float y, CharSequence heading, CharSequence body) {
        requested = target;
        anchorX = x;
        anchorY = y;
        requestTitle.setLength(0);
        requestTitle.append(heading);
        requestDetail.setLength(0);
        if (body != null) requestDetail.append(body);
    }

    void draw(Canvas canvas, double now, Rect bounds) {
        if (requested != owner) {
            boolean warm = now - lastVisible < WARM;
            owner = requested;
            since = warm ? now - DWELL : now;
            if (!warm) placed = false;
        }
        boolean show = owner != null && now - since >= DWELL;
        if (show) {
            title.setLength(0);
            title.append(requestTitle);
            detail.setLength(0);
            detail.append(requestDetail);
        }
        float a = alpha.to(show ? 1 : 0, now).unit(now);
        if (a <= 0.01f) return;
        lastVisible = now;

        float padding = 5;
        float width = Math.max(Theme.SMALL_STRONG.width(title), detail.isEmpty() ? 0 : Theme.SMALL.width(detail)) + padding * 2;
        float height = detail.isEmpty() ? 13 : 21;
        float targetX = Math.clamp(anchorX - width / 2, bounds.x() + 2, bounds.right() - width - 2);
        float targetY = anchorY - height - 6;
        if (targetY < bounds.y() + 2) targetY = anchorY + 14;
        if (show && !placed) {
            placed = true;
            x.jump(targetX, now);
            y.jump(targetY + 3, now);
        }
        if (show) {
            x.to(targetX, now);
            y.to(targetY, now);
        }
        float px = (float) x.get(now);
        float py = (float) y.get(now);
        canvas.layer();
        try (var fade = canvas.transform(0, 0, 1, 1, a)) {
            Rect box = new Rect(px, py, width, height);
            canvas.surface(box, Corners.uniform(5), Theme.TOOLTIP);
            canvas.text(Theme.SMALL_STRONG, title, px + padding, py + 4 + Theme.SMALL_STRONG.capHeight(), Theme.INK, Canvas.Align.LEFT);
            if (!detail.isEmpty()) {
                canvas.text(Theme.SMALL, detail, px + padding, py + 12 + Theme.SMALL.capHeight(), Theme.INK_2, Canvas.Align.LEFT);
            }
        }
    }
}
