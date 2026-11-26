package dev.wiktorfila.filascope.dev;

import com.mojang.blaze3d.platform.InputConstants;
import dev.wiktorfila.filamcui.internal.Backdrop;
import dev.wiktorfila.filamcui.internal.Fonts;
import dev.wiktorfila.filamcui.internal.GlyphAtlas;
import dev.wiktorfila.filascope.profiling.Profiler;
import dev.wiktorfila.filascope.ui.ScopeScreen;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Drives the production interface in a local world with real input. Screenshots cover each page at several
 * window sizes and GUI scales. Lifecycle checks cover reopening, resizing, scale changes, resource reload and
 * disconnecting with the profiler open.
 */
final class InterfaceTest {
    private final ClientGameTestContext context;
    private final StringBuilder report = new StringBuilder();
    private final List<WeakReference<Screen>> retired = new ArrayList<>();
    private int shot;

    private InterfaceTest(ClientGameTestContext context) {
        this.context = context;
    }

    static void run(ClientGameTestContext context) throws IOException, ReflectiveOperationException {
        new InterfaceTest(context).execute();
    }

    private void execute() throws IOException, ReflectiveOperationException {
        var profiler = Profiler.client().orElseThrow();
        context.runOnClient(client -> {
            profiler.configure(new Profiler.Config(true, 1200, 2400, true));
            client.options.guiScale().set(3);
        });
        context.getInput().resizeWindow(1920, 1080);
        var world = context.worldBuilder().create();
        var save = world.getWorldSave();
        world.getConnection().waitForChunksRender();
        context.waitTicks(40);
        line("window=%s", context.<String, RuntimeException>computeOnClient(client -> client.getWindow().getWidth() + "x" + client.getWindow().getHeight()
            + " guiScale=" + client.getWindow().getGuiScale()));
        screenshot("hud-gameplay");
        isolateRetention();

        // Record a capture during ordinary gameplay with the capture key binding's action.
        context.runOnClient(client -> profiler.startCapture());
        context.waitTicks(60);
        context.runOnClient(client -> profiler.pauseCapture());

        open();
        context.waitTicks(1);
        screenshot("open-mid-animation");
        context.waitTicks(12);
        screenshot("live");
        press(InputConstants.KEY_TAB);
        context.waitTicks(2);
        screenshot("navigate-mid-transition");
        context.waitTicks(10);
        screenshot("capture-overview");
        press(InputConstants.KEY_RIGHT);
        context.waitTicks(6);
        context.getInput().holdShift();
        press(InputConstants.KEY_RIGHT);
        context.getInput().releaseShift();
        context.waitTicks(12);
        screenshot("capture-selected");
        long before = selectedFrame();
        hoverDetail();
        context.waitTicks(14);
        long after = selectedFrame();
        line("mouse selection: before=%d after=%d", before, after);
        if (after == before || after < 0) throw new AssertionError("A left click on a frame bar did not select it");
        context.getInput().moveCursor(3, 0);
        context.waitTicks(10);
        screenshot("capture-hover");
        press(InputConstants.KEY_TAB);
        context.waitTicks(14);
        screenshot("mods");
        context.getInput().typeChars("fab");
        context.waitTicks(10);
        screenshot("mods-filtered");
        press(InputConstants.KEY_ESCAPE);
        press(InputConstants.KEY_TAB);
        context.waitTicks(14);
        screenshot("settings");

        // Edge states: an empty capture page and profiling turned off, then restored.
        context.runOnClient(client -> profiler.resetCapture());
        press(InputConstants.KEY_TAB);
        press(InputConstants.KEY_TAB);
        context.waitTicks(14);
        screenshot("capture-empty");
        context.runOnClient(client -> profiler.configure(new Profiler.Config(false, 1200, 2400, true)));
        context.getInput().holdShift();
        press(InputConstants.KEY_TAB);
        context.getInput().releaseShift();
        context.waitTicks(14);
        screenshot("live-profiling-off");
        context.runOnClient(client -> {
            profiler.configure(new Profiler.Config(true, 1200, 2400, true));
            profiler.startCapture();
        });
        context.waitTicks(40);
        context.runOnClient(client -> profiler.pauseCapture());
        press(InputConstants.KEY_TAB);
        press(InputConstants.KEY_TAB);
        press(InputConstants.KEY_TAB);

        // The same pages at a small and a large logical size.
        for (int scale : new int[]{4, 2}) {
            context.runOnClient(client -> {
                client.options.guiScale().set(scale);
                client.resizeGui();
            });
            context.waitTicks(4);
            for (int page = 0; page < 4; page++) {
                press(InputConstants.KEY_TAB);
                context.waitTicks(12);
                screenshot("scale" + scale + "-page" + ((page + 1) % 4));
            }
        }
        context.runOnClient(client -> {
            client.options.guiScale().set(3);
            client.resizeGui();
        });
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
        screenshot("small-window");
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(6);

        // Resource reload with the screen open releases glyphs and faces, which reload on the next frame.
        context.runOnClient(client -> client.reloadResourcePacks());
        context.waitFor(client -> client.gui.overlay() == null, 1200);
        context.waitTicks(6);
        line("after reload: fonts=%d glyphPages=%d backdropBytes=%d", context.computeOnClient(client -> Fonts.loaded()),
            context.computeOnClient(client -> GlyphAtlas.pages()), context.computeOnClient(client -> Backdrop.estimatedBytes()));
        screenshot("after-reload");

        close();
        context.waitTicks(4);
        line("closed: backdropBytes=%d", context.<Long, RuntimeException>computeOnClient(client -> Backdrop.estimatedBytes()));
        if (context.computeOnClient(client -> Backdrop.estimatedBytes()) != 0) throw new AssertionError("Backdrop survived closing");
        boolean flagged = context.computeOnClient(client -> {
            var buffer = new Profiler.FrameBuffer(1);
            profiler.readHistory(buffer);
            return buffer.size() == 1 && (buffer.flags(0) & Profiler.FLAG_INTERFACE) != 0;
        });
        if (flagged) throw new AssertionError("Frames after closing are still marked as measured with the interface open");

        // Reopen and close repeatedly, mixing Escape with the open key.
        for (int i = 0; i < 12; i++) {
            open();
            context.waitTicks(3);
            if (i % 2 == 0) press(InputConstants.KEY_ESCAPE);
            else press(InputConstants.KEY_F6);
            context.waitFor(client -> !(client.gui.screen() instanceof ScopeScreen), 200);
        }
        // Interrupt a close by pressing the open key again while it animates out.
        open();
        context.waitTicks(6);
        press(InputConstants.KEY_ESCAPE);
        press(InputConstants.KEY_F6);
        context.waitTicks(10);
        if (!context.computeOnClient(client -> client.gui.screen() instanceof ScopeScreen)) throw new AssertionError("Close was not interruptible");
        screenshot("reopened-after-interrupt");

        // HUD in each corner while playing.
        close();
        context.waitTicks(4);
        line("capture state after closing=%s frames=%d", context.computeOnClient(client -> profiler.captureState()),
            context.computeOnClient(client -> profiler.recordedCount()));

        // Disconnect with the profiler open. The screen must be released and frames no longer flagged.
        open();
        context.waitTicks(10);
        world.close();
        context.waitFor(client -> client.level == null, 1200);
        context.waitTicks(10);
        line("after disconnect: screen=%s backdropBytes=%d", context.computeOnClient(client -> String.valueOf(client.gui.screen())),
            context.computeOnClient(client -> Backdrop.estimatedBytes()));

        // Menus are profiled too. Open over the title screen to check the panorama background.
        open();
        context.waitTicks(14);
        screenshot("title-screen");
        close();

        try (var again = save.open()) {
            again.getConnection().waitForChunksRender();
            context.waitTicks(20);
            screenshot("hud-rejoined");
            // Preferences: every HUD reading in the bottom-right corner on clear glass, then solid, then reduced motion.
            prefer("withHudCorner", enumConstant("dev.wiktorfila.filascope.ui.UiSettings$Corner", "BOTTOM_RIGHT"));
            prefer("withHudTick", true);
            prefer("withHudMemory", true);
            prefer("withQuality", enumConstant("dev.wiktorfila.filascope.ui.Theme$Quality", "CLEAR"));
            context.waitTicks(20);
            screenshot("hud-bottom-right-all-readings");
            open();
            context.waitTicks(14);
            screenshot("clear-glass");
            close();
            prefer("withQuality", enumConstant("dev.wiktorfila.filascope.ui.Theme$Quality", "SOLID"));
            open();
            context.waitTicks(14);
            screenshot("solid-glass");
            close();
            prefer("withQuality", enumConstant("dev.wiktorfila.filascope.ui.Theme$Quality", "FROSTED"));
            prefer("withReducedMotion", true);
            open();
            context.waitTick();
            screenshot("reduced-motion-first-frame");
            close();
            prefer("withReducedMotion", false);
            prefer("withHudCorner", enumConstant("dev.wiktorfila.filascope.ui.UiSettings$Corner", "TOP_LEFT"));
            prefer("withHudTick", false);
            prefer("withHudMemory", false);
        }
        context.waitFor(client -> client.level == null, 1200);

        // Minecraft keeps the last clicked screen for double-click detection until the next click.
        // Click an empty corner of the title screen so the check measures FilaScope's own references.
        context.getInput().setCursorPos(2, 2);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
        int surviving = 0;
        for (int i = 0; i < 3; i++) {
            context.runOnClient(client -> System.gc());
            context.waitTicks(5);
        }
        var survivors = new StringBuilder();
        for (int i = 0; i < retired.size(); i++) {
            if (retired.get(i).get() != null) {
                surviving++;
                survivors.append(i).append(' ');
            }
        }
        line("surviving indices: %s current=%s", survivors, context.<String, RuntimeException>computeOnClient(client -> String.valueOf(client.gui.screen())));
        line("retired screens=%d surviving=%d glyphPages=%d glyphBytes=%d rasterized=%d", retired.size(), surviving,
            context.computeOnClient(client -> GlyphAtlas.pages()), context.computeOnClient(client -> GlyphAtlas.estimatedBytes()),
            context.computeOnClient(client -> GlyphAtlas.rasterizedGlyphs()));
        Files.writeString(Path.of("filascope-interface.txt"), report);
        if (surviving > 0) throw new AssertionError(surviving + " closed screens are still reachable");
    }

    /** Opens and closes the screen around one lifecycle event at a time, reporting any screen left reachable. */
    private void isolateRetention() {
        String[] names = {"plain", "typing", "gui-scale", "window-resize", "resource-reload", "pages"};
        for (String name : names) {
            var reference = context.<WeakReference<Screen>, RuntimeException>computeOnClient(client -> {
                var screen = new ScopeScreen(client.gui.screen());
                client.gui.setScreen(screen);
                return new WeakReference<>(screen);
            });
            context.waitTicks(6);
            switch (name) {
                case "typing" -> {
                    press(InputConstants.KEY_TAB);
                    press(InputConstants.KEY_TAB);
                    context.getInput().typeChars("fa");
                    press(InputConstants.KEY_ESCAPE);
                }
                case "gui-scale" -> context.runOnClient(client -> {
                    client.options.guiScale().set(4);
                    client.resizeGui();
                    client.options.guiScale().set(2);
                    client.resizeGui();
                });
                case "window-resize" -> {
                    context.getInput().resizeWindow(1280, 720);
                    context.waitTicks(3);
                    context.getInput().resizeWindow(1920, 1080);
                }
                case "resource-reload" -> {
                    context.runOnClient(client -> client.reloadResourcePacks());
                    context.waitFor(client -> client.gui.overlay() == null, 1200);
                }
                case "pages" -> {
                    for (int i = 0; i < 4; i++) {
                        press(InputConstants.KEY_TAB);
                        context.waitTicks(4);
                    }
                }
                default -> { }
            }
            context.waitTicks(4);
            close();
            context.waitTicks(4);
            for (int i = 0; i < 3; i++) {
                context.runOnClient(client -> System.gc());
                context.waitTicks(2);
            }
            line("isolated %s: reachable after close=%s", name, reference.get() != null);
        }
    }

    /** Applies one presentation preference through the interface's own update path. Development harness only. */
    private void prefer(String method, Object value) throws ReflectiveOperationException {
        context.<ReflectiveOperationException>runOnClient(client -> {
            Class<?> owner = Class.forName("dev.wiktorfila.filascope.ui.Interface");
            var settings = owner.getDeclaredMethod("settings");
            settings.setAccessible(true);
            Object current = settings.invoke(null);
            java.lang.reflect.Method with = null;
            for (var candidate : current.getClass().getDeclaredMethods()) if (candidate.getName().equals(method)) with = candidate;
            with.setAccessible(true);
            Object next = with.invoke(current, value);
            var update = owner.getDeclaredMethod("update", current.getClass());
            update.setAccessible(true);
            update.invoke(null, next);
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumConstant(String type, String name) {
        try {
            return Enum.valueOf((Class) Class.forName(type), name);
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void open() {
        context.runOnClient(client -> {
            var screen = new ScopeScreen(client.gui.screen());
            retired.add(new WeakReference<>(screen));
            client.gui.setScreen(screen);
        });
        context.waitForScreen(ScopeScreen.class);
    }

    private void close() {
        press(InputConstants.KEY_ESCAPE);
        context.waitFor(client -> !(client.gui.screen() instanceof ScopeScreen), 200);
    }

    private void press(int key) {
        context.getInput().pressKey(key);
        context.waitTick();
    }

    /** Reads the capture page's selection. Reflection is confined to this development harness. */
    private long selectedFrame() throws ReflectiveOperationException {
        return context.<Long, ReflectiveOperationException>computeOnClient(client -> {
            var screen = client.gui.screen();
            var views = ScopeScreen.class.getDeclaredField("views");
            views.setAccessible(true);
            Object capture = ((Object[]) views.get(screen))[1];
            var selected = capture.getClass().getDeclaredField("selectedId");
            selected.setAccessible(true);
            return selected.getLong(capture);
        });
    }

    private void hoverDetail() {
        double[] point = context.computeOnClient(client -> {
            var window = client.getWindow();
            double scale = window.getGuiScale();
            double width = window.getGuiScaledWidth();
            double height = window.getGuiScaledHeight();
            double slabWidth = Math.min(width - 24, 620);
            double slabHeight = Math.min(height - 20, 352);
            double x = (width - slabWidth) / 2 + 16 + (slabWidth - 32) * 0.45;
            double y = (height - slabHeight) / 2 + 40 + 24 + 16 + 8 + 20;
            return new double[]{x * scale, y * scale};
        });
        context.getInput().setCursorPos(point[0], point[1]);
        context.waitTicks(2);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    private void screenshot(String name) {
        context.takeScreenshot(String.format("%02d-%s", shot++, name));
    }

    private void line(String format, Object... arguments) {
        report.append(String.format(format, arguments)).append('\n');
    }
}
