package dev.wiktorfila.filascope.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.wiktorfila.filascope.profiling.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;

@Mixin(ParticlesRenderState.class)
abstract class ParticlesRenderStateMixin {
    @WrapMethod(method = "submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V")
    private void filascope$submit(SubmitNodeCollector output, CameraRenderState camera, Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call(output, camera);
            return;
        }
        var section = Profiler.Section.PARTICLE_SUBMIT;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            original.call(output, camera);
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
    }
}
