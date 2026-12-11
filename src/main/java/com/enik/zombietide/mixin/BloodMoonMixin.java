package com.enik.zombietide.mixin;

import com.enik.zombietide.client.ZombietideAtmosphere;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 【v0.2.173】血月：把**月亮本身**染成暗红（不只是天空泛红）。
 * <p>注入点：`LevelRenderer.renderSky` 里 `RenderSystem.setShaderTexture(0, MOON_LOCATION)` 之后。
 * 该方法内 {@code setShaderTexture} 只有两次调用（ordinal 0 = 太阳、1 = 月亮），
 * 太阳在此之前已画完，星星随后会自己 {@code setShaderColor}，方法末尾也会恢复白色——
 * **所以这里改完不需要手动还原**。
 * <p>颜色：白 (1,1,1) → 红 (1, 0.18, 0.18)（强度满时）；alpha 保持原值（1 - 雨量）。
 */
@Mixin(LevelRenderer.class)
public class BloodMoonMixin {

    @Shadow
    private ClientLevel level;

    @Inject(
            method = "renderSky",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V",
                    ordinal = 1,
                    shift = At.Shift.AFTER
            )
    )
    private void zombietide$tintMoon(Matrix4f skyMatrix, Matrix4f projection, float partialTick,
                                     Camera camera, boolean foggy, Runnable fogSetup, CallbackInfo ci) {
        float strength = ZombietideAtmosphere.bloodMoonStrength();
        if (strength <= 0.0F) return;
        // 保留原代码的 alpha（1 - 雨量），只把绿蓝通道压下去 → 月亮变红
        float alpha = this.level != null ? 1.0F - this.level.getRainLevel(partialTick) : 1.0F;
        RenderSystem.setShaderColor(1.0F, 1.0F - 0.82F * strength, 1.0F - 0.82F * strength, alpha);
    }
}
