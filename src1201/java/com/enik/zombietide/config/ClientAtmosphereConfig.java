package com.enik.zombietide.config;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import net.minecraftforge.fml.loading.FMLPaths;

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
 * {@code ModMessages} 的跨端 payload，风险大；这里用独立的配置文件（现随 client.toml 的 [atmosphere] 段），零协议改动。
 * <p>
 * 文件：{@code config/enik_zombietide-client.toml} 的 {@code [atmosphere]} 段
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

    /**
     * 【v0.2.187】从 {@code enik_zombietide-client.toml} 的 {@code [atmosphere]} 段读取。
     * <p>段不存在（首次升级）时：从旧的 {@code -atmosphere.properties} 读一次并写进 TOML，
     * 旧文件保留（不删，防止玩家改过的值丢失）。
     */
    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!ClientConfigStore.hasSection("atmosphere")) {
            loadLegacyProperties();
            save();          // 迁移落盘
            return;
        }
        java.util.Map<String, String> m = ClientConfigStore.values("atmosphere");
        atmosphereEnabled = TomlFile.bool(m, "atmosphereEnabled", true);
        fogEnabled = TomlFile.bool(m, "fogEnabled", true);
        cameraShakeEnabled = TomlFile.bool(m, "cameraShakeEnabled", true);
        flashEnabled = TomlFile.bool(m, "flashEnabled", true);
        borderEnabled = TomlFile.bool(m, "borderEnabled", true);
        bloodMoonEnabled = TomlFile.bool(m, "bloodMoonEnabled", true);
        intensity = TomlFile.flt(m, "intensity", 1.0F);
    }

    /** 旧 properties 读取（仅用于一次性迁移） */
    private static void loadLegacyProperties() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
        } catch (IOException e) {
            ModLog.warn("[Zombietide] 读取旧氛围配置失败，使用默认值: {}", e.toString());
            return;
        }
        atmosphereEnabled = bool(p, "atmosphereEnabled", atmosphereEnabled);
        fogEnabled = bool(p, "fogEnabled", fogEnabled);
        cameraShakeEnabled = bool(p, "cameraShakeEnabled", cameraShakeEnabled);
        flashEnabled = bool(p, "flashEnabled", flashEnabled);
        borderEnabled = bool(p, "borderEnabled", borderEnabled);
        bloodMoonEnabled = bool(p, "bloodMoonEnabled", bloodMoonEnabled);
        intensity = floatOf(p, "intensity", intensity);
    }

    /** 【v0.2.187】写进 {@code enik_zombietide-client.toml} 的 {@code [atmosphere]} 段（带中文注释） */
    private static void save() {
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add("# 氛围总开关：关闭后雾色/视距/镜头/闪烁/红边/血月全部不生效");
        lines.add("atmosphereEnabled = " + atmosphereEnabled);
        lines.add("# 雾色与视距（尸潮日天色偏冷、波次中压缩视距）");
        lines.add("fogEnabled = " + fogEnabled);
        lines.add("# 触发瞬间镜头轻微下沉（1 秒回位）");
        lines.add("cameraShakeEnabled = " + cameraShakeEnabled);
        lines.add("# 触发瞬间全屏暗红闪烁");
        lines.add("flashEnabled = " + flashEnabled);
        lines.add("# 常驻红边：屏幕四周泛红，附近僵尸越多越红");
        lines.add("borderEnabled = " + borderEnabled);
        lines.add("# 血月：尸潮夜天空与月亮泛暗红");
        lines.add("bloodMoonEnabled = " + bloodMoonEnabled);
        lines.add("# 氛围强度倍率（0.5~1.5，1.0 = 标准）");
        lines.add("intensity = " + intensity);
        ClientConfigStore.putSection("atmosphere", lines);
    }

    /**
     * 氛围配置的**草稿快照**：设置页打开时 {@link #snapshot()} 取一份，
     * 改动只改草稿，点「应用/完成」才 {@link #apply()} 落盘，点「放弃」则从 baseline 重新拷贝。
     * <p>原先 {@code set} / {@code setIntensity} / {@code setBloodMoon} 是 writer 里直接落盘，
     * 那样「放弃」撤销不了（盘已经写了）。
     */
    public record Draft(boolean atmosphere, boolean fog, boolean shake, boolean flash,
                        boolean border, boolean bloodMoon, float intensity) {

        /** 取当前真实配置（已落盘值）的快照 */
        public static Draft snapshot() {
            ensureLoaded();
            // 注意：Draft 的记录组件与外部类静态字段同名，在 record 内部必须用「类名.字段」
            // 显式限定，否则 intensity 会被解析成 record 组件（实例成员）导致编译错误。
            return new Draft(ClientAtmosphereConfig.atmosphereEnabled, ClientAtmosphereConfig.fogEnabled,
                    ClientAtmosphereConfig.cameraShakeEnabled, ClientAtmosphereConfig.flashEnabled,
                    ClientAtmosphereConfig.borderEnabled, ClientAtmosphereConfig.bloodMoonEnabled,
                    ClientAtmosphereConfig.intensity);
        }

        /** 一次性把整份草稿落盘（设置页「应用/完成」时调用） */
        public void apply() {
            set(atmosphere, fog, shake, flash, border);
            ClientAtmosphereConfig.bloodMoonEnabled = bloodMoon;
            ClientAtmosphereConfig.intensity = Math.max(0.5F, Math.min(1.5F, intensity));
            ClientAtmosphereConfig.save();
        }

        public Draft withAtmosphere(boolean v) { return new Draft(v, fog, shake, flash, border, bloodMoon, intensity); }
        public Draft withFog(boolean v) { return new Draft(atmosphere, v, shake, flash, border, bloodMoon, intensity); }
        public Draft withShake(boolean v) { return new Draft(atmosphere, fog, v, flash, border, bloodMoon, intensity); }
        public Draft withFlash(boolean v) { return new Draft(atmosphere, fog, shake, v, border, bloodMoon, intensity); }
        public Draft withBorder(boolean v) { return new Draft(atmosphere, fog, shake, flash, v, bloodMoon, intensity); }
        public Draft withBloodMoon(boolean v) { return new Draft(atmosphere, fog, shake, flash, border, v, intensity); }
        public Draft withIntensity(float v) {
            return new Draft(atmosphere, fog, shake, flash, border, bloodMoon,
                    Math.max(0.5F, Math.min(1.5F, v)));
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
