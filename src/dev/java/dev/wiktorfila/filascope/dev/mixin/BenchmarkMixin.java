package dev.wiktorfila.filascope.dev.mixin;

import dev.wiktorfila.filascope.dev.Benchmark;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class BenchmarkMixin {
    @Inject(method = "renderFrame(Z)V", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
    private void filascope$sample(boolean advance, CallbackInfo callback) {
        Benchmark.frame();
    }
}
