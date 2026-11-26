package dev.wiktorfila.filascope.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.wiktorfila.filascope.profiling.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.DeltaTracker;

@Mixin(Gui.class)
abstract class GuiMixin {
    @WrapMethod(method = "extractRenderState(Lnet/minecraft/client/DeltaTracker;ZZ)V")
    private void filascope$extractRenderState(DeltaTracker delta, boolean world, boolean loaded, Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call(delta, world, loaded);
            return;
        }
        var section = Profiler.Section.GUI_EXTRACT;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            original.call(delta, world, loaded);
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
    }
}
