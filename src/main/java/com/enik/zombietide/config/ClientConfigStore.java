package com.enik.zombietide.config;

import com.enik.zombietide.ModLog;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 【v0.2.187】客户端配置的**单一 TOML 文件**：{@code config/enik_zombietide-client.toml}。
 * <p>把原先两个 properties（{@code -hud.properties} / {@code -atmosphere.properties}）合并：
 * <pre>{@code
 * [hud]
 * # DAY X 左上角 X 坐标
 * hudX = 5
 *
 * [atmosphere]
 * # 总开关
 * atmosphereEnabled = true
 * }</pre>
 * <p>TOML 原生支持 {@code #} 注释，每项上方都有中文说明。
 * <p><b>为什么不能和世界配置合并</b>：世界配置跟随存档（每存档一套、OP 共享），
 * 客户端配置是全机全局（每个玩家自己的偏好，换存档仍保留）。
 * <p>写入方式：按 {@code [section]} 切段，替换目标段后整份重写，因此改 hud 不会动 atmosphere。
 * <p>旧 properties 会在首次读取时自动迁移（迁移后不删除，留作备份）。
 */
public final class ClientConfigStore {

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("enik_zombietide-client.toml");

    /** 段名 -> 段内原始行（含注释，不含 [section] 标题） */
    private static LinkedHashMap<String, List<String>> cache;

    private ClientConfigStore() {
    }

    /** 某段的原始行；不存在返回空列表 */
    public static synchronized List<String> section(String name) {
        load();
        return cache.getOrDefault(name, List.of());
    }

    /** 段是否存在（用于判断是否需要从旧 properties 迁移） */
    public static synchronized boolean hasSection(String name) {
        return !section(name).isEmpty();
    }

    /** 写入某段（保留其它段），立即落盘 */
    public static synchronized void putSection(String name, List<String> lines) {
        load();
        cache.put(name, new ArrayList<>(lines));
        flush();
    }

    /** 把某段解析成扁平键值表（交给 {@link TomlFile} 处理语法） */
    public static synchronized Map<String, String> values(String name) {
        List<String> lines = section(name);
        if (lines.isEmpty()) return Map.of();
        StringBuilder sb = new StringBuilder("[").append(name).append("]\n");
        for (String line : lines) sb.append(line).append('\n');
        Map<String, String> parsed = TomlFile.parse(sb.toString());
        // 【v0.2.200 修 #491】TomlFile.parse 会把段名拼进键（"hud.hudEnabled"），
        // 而本方法的语义是「取某段内的键值」，调用方（ClientHudConfig / ClientAtmosphereConfig）
        // 都是按段内裸键（"hudEnabled"）取值。这里统一剥掉 "段名." 前缀，
        // 否则取值全部落空、静默回退默认值 —— 表现为玩家改的设置不生效。
        String prefix = name + ".";
        Map<String, String> out = new HashMap<>(parsed.size());
        for (Map.Entry<String, String> e : parsed.entrySet()) {
            String k = e.getKey();
            out.put(k.startsWith(prefix) ? k.substring(prefix.length()) : k, e.getValue());
        }
        return out;
    }

    private static void load() {
        if (cache != null) return;
        cache = new LinkedHashMap<>();
        if (!Files.exists(FILE)) return;
        try {
            String cur = "";
            List<String> buf = new ArrayList<>();
            for (String raw : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                String t = raw.trim();
                if (t.startsWith("[") && t.endsWith("]")) {
                    if (!cur.isEmpty()) cache.put(cur, buf);
                    cur = t.substring(1, t.length() - 1).trim();
                    buf = new ArrayList<>();
                } else if (!cur.isEmpty()) {
                    buf.add(raw);
                }
            }
            if (!cur.isEmpty()) cache.put(cur, buf);
        } catch (Exception e) {
            ModLog.warn("[Zombietide] 读取客户端配置失败，将重建: {}", e.toString());
            cache = new LinkedHashMap<>();
        }
    }

    private static void flush() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Zombietide 本机配置（TOML）\n");
        sb.append("# 只影响本机显示，不随存档变化；可直接改，重进游戏生效。\n");
        sb.append("# 删掉某个键 = 使用默认值。\n\n");
        for (Map.Entry<String, List<String>> e : cache.entrySet()) {
            sb.append('[').append(e.getKey()).append("]\n");
            for (String line : e.getValue()) sb.append(line).append('\n');
            sb.append('\n');
        }
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ModLog.warn("[Zombietide] 保存客户端配置失败: {}", e.toString());
        }
    }
}
