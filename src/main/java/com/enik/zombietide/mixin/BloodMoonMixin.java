package com.enik.zombietide.mixin;

import com.enik.zombietide.client.ZombietideAtmosphere;
import net.minecraft.client.renderer.SkyRenderer;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 【v0.2.199 / 26.1 移植】血月：把<b>月亮本身</b>染成暗红（不只是天空泛红）。
 *
 * <p><b>注入点（26.x 重写后）</b>：{@code SkyRenderer.renderMoon(MoonPhase, float, PoseStack)} 里
 * {@code RenderSystem.getDynamicUniforms().writeTransform(modelView, colorModulator, offset, texMatrix)}
 * 的 <b>colorModulator</b>（第 2 参）—— 这就是 1.21.1 时代 {@code RenderSystem.setShaderColor(r,g,b,a)} 的等价物：
 * 它被写进 DynamicTransforms uniform 的 ColorModulator，乘到月亮贴图上。
 *
 * <p><b>为什么不用 @Inject</b>：颜色是方法内算出来的局部变量（{@code new Vector4f(1,1,1,rainBrightness)}），
 * 传参处改不了，只能 {@code @ModifyArg} 拦截实参。
 *
 * <p><b>为什么不会波及太阳/星星</b>：{@code renderMoon} 是独立私有方法，太阳走 {@code renderSun}、
 * 星星走 {@code renderStars}，各自有自己的 writeTransform 调用，互不影响。
 *
 * <p><b>alpha 语义</b>：第 4 分量原本就是 {@code rainBrightness}（1 - 雨量），保持原值不动 ——
 * 只压绿蓝通道，等价于 1.21.1 版本的 {@code setShaderColor(1, 1-0.82*s, 1-0.82*s, alpha)}。
 */
@Mixin(SkyRenderer.class)
public class BloodMoonMixin {

    private static boolean zombietide$logged = false;

    @ModifyArg(
            method = "renderMoon",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/DynamicUniforms;"
                            + "writeTransform(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)"
                            + "Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
            ),
            index = 1
    )
    private static Vector4fc zombietide$tintMoon(Vector4fc colorModulator) {
        // 【诊断】确认 mixin 真的被调用（首次打 info，之后 debug）
        if (!zombietide$logged) {
            zombietide$logged = true;
            com.enik.zombietide.ModLog.info("[血月] BloodMoonMixin 已生效（renderMoon 拦截成功），"
                    + "当前 strength={}", ZombietideAtmosphere.bloodMoonStrength());
        }
        float strength = ZombietideAtmosphere.bloodMoonStrength();
        if (strength <= 0.0F) return colorModulator;
        // 保留原 alpha（雨量亮度），只把绿/蓝通道压下去 → 月亮变红
        return new Vector4f(
                colorModulator.x(),
                colorModulator.y() * (1.0F - 0.82F * strength),
                colorModulator.z() * (1.0F - 0.82F * strength),
                colorModulator.w()
        );
    }
}
