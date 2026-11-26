package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.animation.Spring;

/**
 * A retargetable presentation value on the owning interface's clock. FilaScope uses three motion characters:
 * quick for direct feedback, glide for moving selections and settle for values and scales that follow data.
 */
final class Anim {
    enum Character {
        QUICK(7, 1), GLIDE(3.6, 0.84), SETTLE(2.4, 1), FLOW(1.6, 1);

        final double frequency;
        final double damping;

        Character(double frequency, double damping) {
            this.frequency = frequency;
            this.damping = damping;
        }
    }

    /** Global presentation preference. Reduced motion snaps every value to its target. */
    static boolean reduced;

    private final Spring spring;
    private double target;

    Anim(double initial, Character character) {
        spring = new Spring(initial, character.frequency, character.damping, 0);
        target = initial;
    }

    /** Retargets only when the target changes, so calling it every frame keeps momentum. */
    Anim to(double next, double now) {
        if (next != target) {
            target = next;
            spring.target(next, now, reduced);
        }
        return this;
    }

    /** Places the value immediately, discarding momentum. */
    void jump(double value, double now) {
        target = value;
        spring.target(value, now, true);
    }

    double get(double now) {
        return spring.advance(now, reduced);
    }

    float unit(double now) {
        return (float) Math.clamp(get(now), 0, 1);
    }

    double target() {
        return target;
    }

    boolean active() {
        return spring.active();
    }
}
