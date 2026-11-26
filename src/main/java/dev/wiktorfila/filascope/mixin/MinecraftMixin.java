package dev.wiktorfila.filascope.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.wiktorfila.filascope.profiling.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @WrapMethod(method = "tick()V")
    private void filascope$tick(Operation<Void> original) {
        var profiler = Profiler.inFrame();
        if (profiler == null) {
            original.call();
            return;
        }
        var section = Profiler.Section.CLIENT_TICK;
        long start = profiler.enter(section);
        boolean completed = false;
        try {
            original.call();
            completed = true;
        } finally {
            profiler.exit(section, start, completed);
        }
    }

    @WrapMethod(method = "runTick(Z)V")
    private void filascope$frame(boolean advance, Operation<Void> original) {
        var profiler = Profiler.active();
        if (profiler == null || !advance || !((Minecraft) (Object) this).isGameLoadFinished()
            || ((Minecraft) (Object) this).getWindow().isIconified()) {
            original.call(advance);
            return;
        }
        long start = System.nanoTime();
        if (!profiler.beginFrame(start, ((Minecraft) (Object) this).isPaused())) {
            original.call(advance);
            return;
        }
        boolean completed = false;
        try {
            original.call(advance);
            completed = true;
        } finally {
            long now = System.nanoTime();
            profiler.endFrame(now - start, now, completed);
        }
    }

    @Inject(method = "renderFrame(Z)V", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
    private void filascope$presented(boolean advance, CallbackInfo callback) {
        var profiler = Profiler.inFrame();
        if (profiler != null) profiler.presented();
    }
    @Inject(method = "updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V", at = @At("TAIL"))
    private void filascope$levelChanged(ClientLevel level, boolean stopSound, CallbackInfo callback) {
        Profiler.client().ifPresent(profiler -> profiler.session(level != null));
    }
}
