package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import com.mojang.serialization.DataResult;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * 持久化到世界级 SavedData（Level Data）的配置数据。
 * 不同存档独立，随存档存放。
 * <p>【v0.2.185】额外维护一份**人类可读的 JSON 镜像**：
 * {@code saves/<存档>/enik_zombietide_config.json}。
 * <ul>
 *   <li><b>保存</b>时：先按原样写 {@code .dat}（MC 存档机制不变），再同步把同一份配置写成缩进 JSON</li>
 *   <li><b>加载</b>时：**JSON 优先**——存在且能解析就用它，解析失败/不存在才回退 {@code .dat}</li>
 * </ul>
 * 这样玩家可以直接打开存档目录里的 JSON 改了再进游戏生效，而配置依然随存档走。
 * <p>{@code .dat} 仍是 MC 的标准存储（自动保存、随存档卸载），JSON 只是可读镜像 + 覆盖入口。
 */
public class ZombietideConfigData extends SavedData {

    public static final String ID = "enik_zombietide_config";
    public static final ResourceLocation ID_LOCATION = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
            "enik_zombietide", "config");

    /** SavedData 工厂，用于 computeIfAbsent */
    public static final SavedData.Factory<ZombietideConfigData> FACTORY = new SavedData.Factory<>(
            ZombietideConfigData::new,
            (tag, registries) -> {
                ZombietideConfigData data = new ZombietideConfigData();
                data.load(tag, registries);
                return data;
            }
    );

    /** 【v0.2.185】缩进 JSON：人可读，方便手改 */
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private ZombietideConfig config = ZombietideConfig.defaults();

    public ZombietideConfigData() {
    }

    public ZombietideConfigData(ZombietideConfig config) {
        this.config = config;
    }

    public ZombietideConfig getConfig() {
        return config;
    }

    public void setConfig(ZombietideConfig config) {
        this.config = config;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        // 使用 Codec 将配置编码到 NBT
        DataResult<Tag> result = ZombietideConfig.CODEC.encodeStart(NbtOps.INSTANCE, config);
        result.resultOrPartial(EnikZombietide.LOGGER::error).ifPresent(encoded -> {
            if (encoded instanceof CompoundTag compound) {
                for (String key : compound.getAllKeys()) {
                    tag.put(key, compound.get(key));
                }
            }
        });
        // 【v0.2.185】同步写一份可读 JSON 镜像（手改友好）
        writeJsonMirror();
        return tag;
    }

    /** 【v0.2.185】把当前配置写成缩进 JSON，放到存档根目录 */
    private void writeJsonMirror() {
        Path path = jsonMirrorPath();
        if (path == null) return;
        DataResult<com.google.gson.JsonElement> encoded =
                ZombietideConfig.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, config);
        encoded.result().ifPresent(el -> {
            try {
                Files.createDirectories(path.getParent());
                GSON.toJson(el, Files.newBufferedWriter(path, java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) {
                EnikZombietide.LOGGER.warn("[Zombietide] 写配置 JSON 镜像失败: {}", e.toString());
            }
        });
        encoded.error().ifPresent(err ->
                EnikZombietide.LOGGER.warn("[Zombietide] 配置编码为 JSON 失败: {}", err.message()));
    }

    /** JSON 镜像路径：{@code <存档根>/enik_zombietide_config.json}；拿不到服务器时返回 null */
    private static Path jsonMirrorPath() {
        net.minecraft.server.MinecraftServer server =
                net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;
        return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("enik_zombietide_config.json");
    }

    /** 【v0.2.185】尝试从 JSON 镜像读取配置；成功返回 true */
    private boolean tryLoadJsonMirror() {
        Path path = jsonMirrorPath();
        if (path == null || !Files.exists(path)) return false;
        try {
            String text = Files.readString(path, java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(text);
            DataResult<ZombietideConfig> parsed =
                    ZombietideConfig.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, el);
            var result = parsed.result();
            if (result.isPresent()) {
                this.config = result.get();
                EnikZombietide.LOGGER.info("[Zombietide] 已从 JSON 镜像加载世界配置: {}", path);
                return true;
            }
            EnikZombietide.LOGGER.warn("[Zombietide] JSON 镜像解析失败，回退到 .dat: {}",
                    parsed.error().map(e -> e.message()).orElse("unknown"));
        } catch (Exception e) {
            EnikZombietide.LOGGER.warn("[Zombietide] 读取 JSON 镜像失败，回退到 .dat: {}", e.toString());
        }
        return false;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        // 【v0.2.185】JSON 镜像优先：玩家可能直接改了存档目录里的 json
        if (tryLoadJsonMirror()) return;
        if (tag == null || tag.isEmpty()) {
            this.config = ZombietideConfig.defaults();
            return;
        }
        DataResult<ZombietideConfig> result = ZombietideConfig.CODEC.parse(NbtOps.INSTANCE, tag);
        result.resultOrPartial(EnikZombietide.LOGGER::error).ifPresent(config -> this.config = config);
    }
}