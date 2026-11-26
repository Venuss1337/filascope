package dev.wiktorfila.filascope.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.wiktorfila.filascope.profiling.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.gui.render.GuiRenderer;

@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
    @WrapMethod(method = "render()V")
    private void filascope$render(Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call();
            return;
        }
        var section = Profiler.Section.GUI_DRAW;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            original.call();
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
    }
}
