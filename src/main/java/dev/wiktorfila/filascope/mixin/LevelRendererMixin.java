package dev.wiktorfila.filascope.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.wiktorfila.filascope.profiling.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.renderer.LevelRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @WrapMethod(method = "submitEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V")
    private void filascope$submitEntities(PoseStack pose, LevelRenderState state, SubmitNodeCollector output, Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call(pose, state, output);
            return;
        }
        var section = Profiler.Section.ENTITY_SUBMIT;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            profiler.submittedEntities(state.entityRenderStates.size());
            original.call(pose, state, output);
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
    }

    @WrapMethod(method = "compileSections(Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V")
    private void filascope$compileSections(CameraRenderState camera, Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call(camera);
            return;
        }
        var section = Profiler.Section.CHUNK_PREPARE;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            original.call(camera);
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
        if (profiler.recordsVanillaTerrain()) {
            var renderer = (LevelRenderer) (Object) this;
            var dispatcher = renderer.sectionRenderDispatcher();
            profiler.vanillaTerrain(renderer.visibleSections().size(), dispatcher == null ? -1 : dispatcher.getCompileQueueSize());
        }
    }
}
