package com.enik.zombietide.config;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 客户端氛围效果开关（v0.2.70）。
 * <p>
 * 独立于 {@link ClientHudConfig}、也**不参与网络同步**——这些是纯客户端视觉表现，
 * 每个玩家敏感度不同，不该由服务端强制。改 {@code HudConfig} record 会牵动
 * {@code ModMessages} 的跨端 payload，风险大；这里用独立的 properties 文件，零协议改动。
 * <p>
 * 文件：{@code config/enik_zombietide-atmosphere.properties}
 */
public final class ClientAtmosphereConfig {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("enik_zombietide-atmosphere.properties");

    /** 氛围效果总开关：关掉后雾、抖动全部不生效 */
    private static boolean atmosphereEnabled = true;
    /** 尸潮日/波次中的雾色与视距变化 */
    private static boolean fogEnabled = true;
    /** 触发瞬间的镜头轻微下沉（【v0.2.171】默认开：幅度仅 4 度、1 秒回位；晕动敏感玩家可在设置页关） */
    private static boolean cameraShakeEnabled = true;
    /** 【v0.2.121】触发瞬间的全屏暗红闪烁 */
    private static boolean flashEnabled = true;
    /** 【v0.2.121】波次中常驻的红色边框 */
    private static boolean borderEnabled = true;
    /** 【v0.2.172 阶段 4】氛围强度倍率（0.5~1.5，默认 1.0）：统一缩放雾色深度与视距压缩量 */
    private static float intensity = 1.0F;
    /** 【v0.2.172 阶段 3】血月：尸潮夜天空泛暗红（默认开） */
    private static boolean bloodMoonEnabled = true;

    private static boolean loaded = false;

    private ClientAtmosphereConfig() {
    }

    public static boolean atmosphereEnabled() {
        ensureLoaded();
        return atmosphereEnabled;
    }

    public static boolean fogEnabled() {
        ensureLoaded();
        return atmosphereEnabled && fogEnabled;
    }

    public static boolean cameraShakeEnabled() {
        ensureLoaded();
        return atmosphereEnabled && cameraShakeEnabled;
    }

    /** 【v0.2.121】暗红闪烁是否启用（含总开关） */
    public static boolean flashEnabled() {
        ensureLoaded();
        return atmosphereEnabled && flashEnabled;
    }

    /** 【v0.2.121】常驻红边是否启用（含总开关） */
    public static boolean borderEnabled() {
        ensureLoaded();
        return atmosphereEnabled && borderEnabled;
    }

    /** 【v0.2.172 阶段 4】氛围强度倍率（0.5~1.5）；总开关关闭时不影响（效果本就不生效） */
    public static float intensity() {
        ensureLoaded();
        return intensity;
    }

    /** 【v0.2.172 阶段 3】血月是否启用（含总开关） */
    public static boolean bloodMoonEnabled() {
        ensureLoaded();
        return atmosphereEnabled && bloodMoonEnabled;
    }

    /** 见 {@link #rawFogEnabled()}：设置界面保存用的原始值 */
    public static boolean rawBloodMoonEnabled() {
        ensureLoaded();
        return bloodMoonEnabled;
    }

    /** 【v0.2.172 阶段 4】设置界面改氛围强度（钳到 0.5~1.5 后落盘，其余开关保持不变） */
    public static synchronized void setIntensity(float value) {
        ensureLoaded();
        intensity = Math.max(0.5F, Math.min(1.5F, value));
        save();
    }

    /** 【v0.2.172 阶段 3】设置界面改血月开关（其余开关保持不变） */
    public static synchronized void setBloodMoon(boolean value) {
        ensureLoaded();
        bloodMoonEnabled = value;
        save();
    }

    /**
     * 【设置界面专用】返回原始存储值，**不带总开关 AND**。
     * <p>v0.2.74 修复：设置页总开关回调若用 {@link #fogEnabled()} 这类派生 getter，
     * 在总开关关闭期间取值会全是 false，重新开启总开关时会把子项全部写成 false 并落盘。
     * 设置界面保存 5 个开关时必须用这 5 个 raw getter。
     */
    public static boolean rawFogEnabled() {
        ensureLoaded();
        return fogEnabled;
    }

    /** 见 {@link #rawFogEnabled()}：设置界面保存用的原始值 */
    public static boolean rawCameraShakeEnabled() {
        ensureLoaded();
        return cameraShakeEnabled;
    }

    /** 见 {@link #rawFogEnabled()}：设置界面保存用的原始值 */
    public static boolean rawFlashEnabled() {
        ensureLoaded();
        return flashEnabled;
    }

    /** 见 {@link #rawFogEnabled()}：设置界面保存用的原始值 */
    public static boolean rawBorderEnabled() {
        ensureLoaded();
        return borderEnabled;
    }

    public static synchronized void set(boolean atmosphere, boolean fog, boolean shake, boolean flash, boolean border) {
        ensureLoaded();
        atmosphereEnabled = atmosphere;
        fogEnabled = fog;
        cameraShakeEnabled = shake;
        flashEnabled = flash;
        borderEnabled = border;
        save();
    }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) {
            save();
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
        } catch (IOException e) {
            ModLog.warn("[Zombietide] 读取氛围配置失败，使用默认值: {}", e.toString());
            return;
        }
        atmosphereEnabled = bool(p, "atmosphereEnabled", true);
        fogEnabled = bool(p, "fogEnabled", true);
        cameraShakeEnabled = bool(p, "cameraShakeEnabled", true);
        flashEnabled = bool(p, "flashEnabled", true);
        borderEnabled = bool(p, "borderEnabled", true);
        bloodMoonEnabled = bool(p, "bloodMoonEnabled", true);
        intensity = floatOf(p, "intensity", 1.0F);
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("atmosphereEnabled", String.valueOf(atmosphereEnabled));
        p.setProperty("fogEnabled", String.valueOf(fogEnabled));
        p.setProperty("cameraShakeEnabled", String.valueOf(cameraShakeEnabled));
        p.setProperty("flashEnabled", String.valueOf(flashEnabled));
        p.setProperty("borderEnabled", String.valueOf(borderEnabled));
        p.setProperty("bloodMoonEnabled", String.valueOf(bloodMoonEnabled));
        p.setProperty("intensity", String.valueOf(intensity));
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(out, "Zombietide client atmosphere settings (global, not per-world)");
            }
        } catch (IOException e) {
            ModLog.warn("[Zombietide] 保存氛围配置失败: {}", e.toString());
        }
    }

    private static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    /** 【v0.2.172】读浮点配置；非法值回落默认值并钳到 0.5~1.5 */
    private static float floatOf(Properties p, String key, float def) {
        String v = p.getProperty(key);
        if (v == null) return def;
        try {
            return Math.max(0.5F, Math.min(1.5F, Float.parseFloat(v.trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
