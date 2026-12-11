package com.enik.zombietide.config;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.google.gson.JsonObject;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 客户端全局 HUD 配置（不随存档保存，所有存档/服务器通用）。
 * <p>
 * HUD 的位置、缩放、粗体、村民列表等纯客户端展示项与玩法无关，
 * 没必要每个存档独立配置，因此单独存放在 {@code config/enik_zombietide-hud.properties}。
 * 玩法参数（间隔、数量、上限等）仍由存档级 {@link ZombietideConfig} 控制。
 */
public final class ClientHudConfig {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("enik_zombietide-hud.properties");

    private static ZombietideConfig.HudConfig cached = null;

    /** 【v0.2.91】DAY X 是否按「距下次尸潮预兆期」渐进变红。默认开；关闭回退旧的二态（尸潮日红/其余白）。
     *  <p>独立于 {@link ZombietideConfig.HudConfig}：纯本机显示偏好，不进网络协议、不动 Codec。 */
    private static boolean dayGradientRed = true;

    /** 【v0.2.138】DAY X 次行是否显示血债（默认开；纯本机，不进协议） */
    private static boolean showDebt = true;
    /** 【v0.2.138】DAY X 次行是否显示存活尸潮僵尸数（默认开；纯本机，不进协议） */
    private static boolean showAliveCount = true;

    private ClientHudConfig() {
    }

    /** DAY X 渐进红开关（默认 true）。 */
    public static synchronized boolean dayGradientRed() {
        get();   // 确保已从磁盘加载
        return dayGradientRed;
    }

    /** 设置并持久化 DAY X 渐进红开关。 */
    public static synchronized void setDayGradientRed(boolean v) {
        get();               // 先确保已从磁盘加载，否则 load() 会把刚设的值冲掉
        dayGradientRed = v;
        save(cached);
    }

    /** DAY X 次行：显示血债（默认 true）。 */
    public static synchronized boolean showDebt() {
        get();
        return showDebt;
    }

    public static synchronized void setShowDebt(boolean v) {
        get();
        showDebt = v;
        save(cached);
    }

    /** DAY X 次行：显示存活尸潮僵尸数（默认 true）。 */
    public static synchronized boolean showAliveCount() {
        get();
        return showAliveCount;
    }

    public static synchronized void setShowAliveCount(boolean v) {
        get();
        showAliveCount = v;
        save(cached);
    }

    /** 获取本机 HUD 配置（首次访问时从磁盘加载，之后走内存缓存）。 */
    public static synchronized ZombietideConfig.HudConfig get() {
        if (cached == null) {
            cached = load();
        }
        return cached;
    }

    /** 写入并立即持久化到本机配置文件。 */
    public static synchronized void set(ZombietideConfig.HudConfig hud) {
        if (hud == null) return;
        cached = hud;
        save(hud);
    }

    /**
     * 【v0.2.176】只改内存缓存，**不写盘**。
     * <p>HUD 拖拽编辑时每帧都会改坐标，若走 {@link #set} 会每帧写一次 properties 文件。
     * 拖动过程用本方法，点「保存」时再 {@link #flush()}。
     */
    public static synchronized void setInMemory(ZombietideConfig.HudConfig hud) {
        if (hud == null) return;
        cached = hud;
    }

    /** 【v0.2.176】把当前内存缓存落盘（拖拽编辑「保存」用；「取消」应改用 {@link #set} 恢复） */
    public static synchronized void flush() {
        if (cached != null) save(cached);
    }

    /**
     * 【v0.2.186】从 {@code enik_zombietide-client.json} 的 {@code hud} 段读取。
     * <p>段不存在（首次升级）时：从旧的 {@code -hud.properties} 读一次并写进 JSON，
     * 旧文件保留（不删，防止玩家改过的值丢失）。
     */
    private static ZombietideConfig.HudConfig load() {
        ZombietideConfig.HudConfig d = ZombietideConfig.HudConfig.defaults();
        JsonObject o = ClientConfigStore.section("hud");
        if (o.size() == 0) {
            ZombietideConfig.HudConfig migrated = loadLegacyProperties();
            save(migrated);   // 迁移落盘
            return migrated;
        }
        return new ZombietideConfig.HudConfig(
                ClientConfigStore.bool(o, "hudEnabled", d.hudEnabled()),
                ClientConfigStore.bool(o, "showVillagerHorde", d.showVillagerHorde()),
                ClientConfigStore.str(o, "hudPosition", d.hudPosition()),
                ClientConfigStore.integer(o, "hudX", d.hudX()),
                ClientConfigStore.integer(o, "hudY", d.hudY()),
                ClientConfigStore.integer(o, "villagerHordeX", d.villagerHordeX()),
                ClientConfigStore.integer(o, "villagerHordeY", d.villagerHordeY()),
                ClientConfigStore.flt(o, "hudScale", d.hudScale()),
                ClientConfigStore.flt(o, "villagerHordeScale", d.villagerHordeScale()),
                ClientConfigStore.bool(o, "hudBold", d.hudBold()),
                ClientConfigStore.bool(o, "villagerHordeBold", d.villagerHordeBold()),
                ClientConfigStore.integer(o, "villagerHordeDisplayRange", d.villagerHordeDisplayRange()),
                ClientConfigStore.integer(o, "villagerHordeMaxEntries", d.villagerHordeMaxEntries()),
                ClientConfigStore.integer(o, "zombieFaceX", d.zombieFaceX()),
                ClientConfigStore.integer(o, "zombieFaceY", d.zombieFaceY()),
                ClientConfigStore.integer(o, "zombieFaceSize", d.zombieFaceSize())
        );
    }

    /** 旧 properties 读取（仅用于一次性迁移） */
    private static ZombietideConfig.HudConfig loadLegacyProperties() {
        ZombietideConfig.HudConfig d = ZombietideConfig.HudConfig.defaults();
        Path legacy = FMLPaths.CONFIGDIR.get().resolve("enik_zombietide-hud.properties");
        if (!Files.exists(legacy)) return d;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(legacy)) {
            p.load(in);
        } catch (IOException e) {
            ModLog.warn("[Zombietide] 读取旧 HUD 配置失败，使用默认值: {}", e.toString());
            return d;
        }
        return new ZombietideConfig.HudConfig(
                bool(p, "hudEnabled", d.hudEnabled()),
                bool(p, "showVillagerHorde", d.showVillagerHorde()),
                str(p, "hudPosition", d.hudPosition()),
                intVal(p, "hudX", d.hudX()),
                intVal(p, "hudY", d.hudY()),
                intVal(p, "villagerHordeX", d.villagerHordeX()),
                intVal(p, "villagerHordeY", d.villagerHordeY()),
                floatVal(p, "hudScale", d.hudScale()),
                floatVal(p, "villagerHordeScale", d.villagerHordeScale()),
                bool(p, "hudBold", d.hudBold()),
                bool(p, "villagerHordeBold", d.villagerHordeBold()),
                intVal(p, "villagerHordeDisplayRange", d.villagerHordeDisplayRange()),
                intVal(p, "villagerHordeMaxEntries", d.villagerHordeMaxEntries()),
                intVal(p, "zombieFaceX", d.zombieFaceX()),
                intVal(p, "zombieFaceY", d.zombieFaceY()),
                intVal(p, "zombieFaceSize", d.zombieFaceSize())
        );
    }

    /** 【v0.2.186】写进 {@code enik_zombietide-client.json} 的 {@code hud} 段 */
    private static void save(ZombietideConfig.HudConfig hud) {
        JsonObject o = new JsonObject();
        o.addProperty("hudEnabled", hud.hudEnabled());
        o.addProperty("showVillagerHorde", hud.showVillagerHorde());
        o.addProperty("hudPosition", hud.hudPosition());
        o.addProperty("hudX", hud.hudX());
        o.addProperty("hudY", hud.hudY());
        o.addProperty("villagerHordeX", hud.villagerHordeX());
        o.addProperty("villagerHordeY", hud.villagerHordeY());
        o.addProperty("hudScale", hud.hudScale());
        o.addProperty("villagerHordeScale", hud.villagerHordeScale());
        o.addProperty("hudBold", hud.hudBold());
        o.addProperty("villagerHordeBold", hud.villagerHordeBold());
        o.addProperty("villagerHordeDisplayRange", hud.villagerHordeDisplayRange());
        o.addProperty("villagerHordeMaxEntries", hud.villagerHordeMaxEntries());
        o.addProperty("zombieFaceX", hud.zombieFaceX());
        o.addProperty("zombieFaceY", hud.zombieFaceY());
        o.addProperty("zombieFaceSize", hud.zombieFaceSize());
        ClientConfigStore.putSection("hud", o);
    }

    private static String str(Properties p, String key, String def) {
        String v = p.getProperty(key);
        return v == null ? def : v.trim();
    }

    private static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    private static int intVal(Properties p, String key, int def) {
        String v = p.getProperty(key);
        if (v == null) return def;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float floatVal(Properties p, String key, float def) {
        String v = p.getProperty(key);
        if (v == null) return def;
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
