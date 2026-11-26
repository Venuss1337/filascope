package dev.wiktorfila.filascope.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.wiktorfila.filamcui.geometry.Rect;
import org.junit.jupiter.api.Test;

final class UiInputTest {
    @Test
    void clicksResolveInTranslatedPageCoordinates() {
        var ui = new Ui();
        ui.pressed(130, 70);
        ui.released(131, 70);
        ui.begin(null, 0);
        long saved = ui.translate(100, 50);
        Rect local = new Rect(20, 10, 20, 20);
        assertTrue(ui.hover(local));
        assertTrue(ui.click(local));
        assertFalse(ui.click(local), "A click is consumed once");
        ui.restore(saved);
        ui.end();
    }

    @Test
    void releaseOutsideThePressedTargetIsNotAClick() {
        var ui = new Ui();
        ui.pressed(10, 10);
        ui.released(80, 10);
        ui.begin(null, 0);
        assertFalse(ui.click(new Rect(0, 0, 20, 20)));
        ui.end();
        ui.begin(null, 0);
        assertFalse(ui.click(new Rect(60, 0, 40, 20)), "Unclaimed releases expire with the frame");
        ui.end();
    }

    @Test
    void inactivePagesIgnoreInputAndDragsStayWithTheirOwner() {
        var ui = new Ui();
        ui.pressed(5, 5);
        ui.begin(null, 0);
        Object first = new Object();
        Object second = new Object();
        assertTrue(ui.drag(new Rect(0, 0, 10, 10), first));
        assertFalse(ui.drag(new Rect(0, 0, 10, 10), second));
        boolean previous = ui.interactive(false);
        assertFalse(ui.hover(new Rect(0, 0, 10, 10)));
        ui.interactive(previous);
        ui.end();
        ui.moved(50, 50);
        ui.begin(null, 0);
        assertTrue(ui.drag(new Rect(0, 0, 10, 10), first), "A drag continues outside its starting rectangle");
        ui.end();
    }

    @Test
    void tooltipAnchorsFollowPageTranslation() {
        var ui = new Ui();
        ui.begin(null, 0);
        long saved = ui.translate(40, 25);
        assertEquals(45, ui.screenX(5));
        assertEquals(27, ui.screenY(2));
        ui.restore(saved);
        assertEquals(5, ui.screenX(5));
        ui.end();
    }
}
