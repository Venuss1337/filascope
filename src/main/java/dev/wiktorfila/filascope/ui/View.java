package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.geometry.Rect;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** One page of the profiler. Drawing happens in slab-local coordinates on the screen's shared clock. */
abstract class View {
    final ScopeScreen screen;

    View(ScopeScreen screen) {
        this.screen = screen;
    }

    abstract String title();

    /** Draws into the content rectangle. Called only while the page is visible or arriving. */
    abstract void draw(Ui ui, Rect area, boolean active);

    boolean keyPressed(KeyEvent event) { return false; }
    boolean charTyped(CharacterEvent event) { return false; }

    /** Called when navigation selects this page. */
    void selected(double now) {}
}
