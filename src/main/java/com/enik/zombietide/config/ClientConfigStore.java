package com.enik.zombietide.config;

import com.enik.zombietide.ModLog;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 【v0.2.186】客户端配置的**单一 JSON 文件**：{@code config/enik_zombietide-client.json}。
 * <p>把原先两个 properties（{@code -hud.properties} / {@code -atmosphere.properties}）合并，
 * 结构如下：
 * <pre>{@code
 * {
 *   "hud": { "hudEnabled": true, "hudX": 5, ... },
 *   "atmosphere": { "atmosphereEnabled": true, "intensity": 1.0, ... }
 * }
 * }</pre>
 * <p><b>为什么不能和世界配置合并成一个文件</b>：世界配置跟随存档（每个存档一套、OP 共享），
 * 客户端配置是全机全局（每个玩家自己的偏好，换存档仍保留）。两者生命周期不同，
 * 合并会导致「换存档 HUD 位置被重置」或「复制存档丢失世界配置」。
 * <p>写入采用「读-改-写整份」：改一个段时保留另一个段，避免互相覆盖。
 * <p>旧 properties 会在首次读取时自动迁移（迁移后不删除，留作备份）。
 */
public final class ClientConfigStore {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("enik_zombietide-client.json");

    /** 整份 JSON 的内存缓存 */
    private static JsonObject cache;

    private ClientConfigStore() {
    }

    /** 读某个段；不存在时返回空对象（调用方据此判断需要迁移） */
    public static synchronized JsonObject section(String name) {
        JsonObject root = root();
        if (root.has(name) && root.get(name).isJsonObject()) {
            return root.getAsJsonObject(name).deepCopy();
        }
        return new JsonObject();
    }

    /** 写入某个段（保留其它段），立即落盘 */
    public static synchronized void putSection(String name, JsonObject data) {
        JsonObject root = root();
        root.add(name, data);
        write(root);
    }

    private static JsonObject root() {
        if (cache != null) return cache;
        if (Files.exists(FILE)) {
            try {
                String text = Files.readString(FILE, StandardCharsets.UTF_8);
                var parsed = JsonParser.parseString(text);
                if (parsed.isJsonObject()) {
                    cache = parsed.getAsJsonObject();
                    return cache;
                }
            } catch (Exception e) {
                ModLog.warn("[Zombietide] 读取客户端配置失败，将重建: {}", e.toString());
            }
        }
        cache = new JsonObject();
        return cache;
    }

    private static void write(JsonObject root) {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) {
            ModLog.warn("[Zombietide] 保存客户端配置失败: {}", e.toString());
        }
    }

    // ---------- 取值辅助：缺失或类型不符时回退默认 ----------

    public static boolean bool(JsonObject o, String key, boolean def) {
        try {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        } catch (Exception e) {
            return def;
        }
    }

    public static int integer(JsonObject o, String key, int def) {
        try {
            return o.has(key) ? o.get(key).getAsInt() : def;
        } catch (Exception e) {
            return def;
        }
    }

    public static float flt(JsonObject o, String key, float def) {
        try {
            return o.has(key) ? o.get(key).getAsFloat() : def;
        } catch (Exception e) {
            return def;
        }
    }

    public static String str(JsonObject o, String key, String def) {
        try {
            return o.has(key) ? o.get(key).getAsString() : def;
        } catch (Exception e) {
            return def;
        }
    }
}
