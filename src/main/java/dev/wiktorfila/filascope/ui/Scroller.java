package dev.wiktorfila.filascope.ui;

/**
 * Inertial scrolling on the interface clock. Wheel notches add velocity, which decays exponentially.
 * Beyond the content the position is pulled back with a stiff, critically damped response.
 */
final class Scroller {
    private static final double NOTCH_VELOCITY = 240;
    private static final double FRICTION = 5.2;
    private static final double RETURN = 16;
    private static final double MAX_OVERSCROLL = 28;
    private double position;
    private double velocity;
    private double last = Double.NaN;

    void wheel(double notches, double now) {
        if (notches == 0) return;
        update(now, Double.MAX_VALUE);
        double impulse = -notches * NOTCH_VELOCITY;
        if (Anim.reduced) {
            position += -notches * 24;
            velocity = 0;
            return;
        }
        if (Math.signum(impulse) != Math.signum(velocity)) velocity = 0;
        velocity = Math.clamp(velocity + impulse, -2600, 2600);
    }

    /** Places content so the given range is visible. */
    void reveal(double top, double bottom, double viewport, double now) {
        update(now, Double.MAX_VALUE);
        if (top < position) velocity = (top - position) * 8;
        else if (bottom > position + viewport) velocity = (bottom - viewport - position) * 8;
        if (Anim.reduced) {
            position += velocity / 8;
            velocity = 0;
        }
    }

    double update(double now, double max) {
        max = Math.max(0, max);
        double dt = Double.isNaN(last) ? 0 : Math.clamp(now - last, 0, 0.1);
        last = now;
        if (Anim.reduced) {
            velocity = 0;
            position = Math.clamp(position, 0, max);
            return position;
        }
        if (dt > 0) {
            position += velocity * (1 - Math.exp(-FRICTION * dt)) / FRICTION;
            velocity *= Math.exp(-FRICTION * dt);
            double bound = position < 0 ? 0 : Math.min(position, max);
            if (position != bound) {
                double excess = Math.clamp(position - bound, -MAX_OVERSCROLL, MAX_OVERSCROLL);
                velocity *= Math.exp(-RETURN * 1.5 * dt);
                position = bound + excess * Math.exp(-RETURN * dt);
                if (Math.abs(position - bound) < 0.05) position = bound;
            }
            if (Math.abs(velocity) < 2) velocity = 0;
        }
        return position;
    }

    /** Places the content directly, as when following a dragged pointer. */
    void place(double value, double now) {
        update(now, Double.MAX_VALUE);
        position = value;
        velocity = 0;
    }

    void reset() {
        position = 0;
        velocity = 0;
    }
}
