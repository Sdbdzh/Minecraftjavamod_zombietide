package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import com.mojang.serialization.DataResult;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.file.Files;
import java.nio.file.Path;
import com.mojang.serialization.Codec;
import net.minecraft.world.level.saveddata.SavedDataType;


/**
 * 持久化到世界级 SavedData（Level Data）的配置数据。
 * 不同存档独立，随存档存放。
 * <p>【v0.2.187】额外维护一份**人类可读的 TOML 镜像**（可从 {@code .dat} 之前的 JSON 版本升级）：
 * {@code saves/<存档>/enik_zombietide_config.toml}。
 * <ul>
 *   <li><b>保存</b>时：先按原样写 {@code .dat}（MC 存档机制不变），再同步把同一份配置写成
 *       带中文注释的 TOML</li>
 *   <li><b>加载</b>时：**TOML 优先**——存在且能解析就用它，解析失败/不存在才回退 {@code .dat}；
 *       v0.2.186 短暂使用过的 JSON 镜像只在 {@code tryMigrateLegacyJson()} 里作为**一次性迁移源**</li>
 * </ul>
 * TOML 原生支持 {@code #} 注释，每个字段上方都有中文说明，方便手改。
 * <p>{@code .dat} 仍是 MC 的标准存储（自动保存、随存档卸载），TOML 只是可读镜像 + 覆盖入口。
 */
public class ZombietideConfigData extends SavedData {

    public static final String ID = "enik_zombietide_config";
    public static final Identifier ID_LOCATION = net.minecraft.resources.Identifier.fromNamespaceAndPath(
            "enik_zombietide", "config");

    /** SavedData 工厂，用于 computeIfAbsent */
    // 【26.1 迁移】SavedData.Factory 已移除，改用 SavedDataType + Codec（定义见类末尾）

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

    /** 【26.1 迁移】保存已由 CODEC 接管，本方法不再被 SavedData 调用，保留备查。 */
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        // 使用 Codec 将配置编码到 NBT
        DataResult<Tag> result = ZombietideConfig.CODEC.encodeStart(NbtOps.INSTANCE, config);
        result.resultOrPartial(EnikZombietide.LOGGER::error).ifPresent(encoded -> {
            if (encoded instanceof CompoundTag compound) {
                for (String key : compound.keySet()) {
                    tag.put(key, compound.get(key));
                }
            }
        });
        // 【v0.2.187】同步写一份带注释的 TOML（手改友好）
        writeTomlMirror();
        return tag;
    }

    /** 【v0.2.187】把当前配置写成带注释的 TOML，放到存档根目录 */
    private void writeTomlMirror() {
        Path path = tomlMirrorPath();
        if (path == null) return;
        try {
            Files.createDirectories(path.getParent());
            ZombietideConfigToml.write(path, config);
        } catch (Exception e) {
            EnikZombietide.LOGGER.warn("[Zombietide] 写配置 TOML 失败: {}", e.toString());
        }
    }

    /**
     * 【v0.2.188】服务器实例来源。
     * <p>优先用 {@code ConfigManager} 注入的 {@code level::getServer}——它一定非空；
     * 兜底才用 {@code ServerLifecycleHooks}（在某些初始化时机可能为 null，
     * 那会导致「刚进存档找不到 toml」）。
     */
    private static java.util.function.Supplier<net.minecraft.server.MinecraftServer> serverSupplier =
            net.neoforged.neoforge.server.ServerLifecycleHooks::getCurrentServer;

    /** 【v0.2.188】由 {@code ConfigManager} 在首次取配置时注入（保证拿到非空 Server） */
    public static void setServerSupplier(
            java.util.function.Supplier<net.minecraft.server.MinecraftServer> supplier) {
        if (supplier != null) serverSupplier = supplier;
    }

    /** TOML 镜像路径：{@code <存档根>/enik_zombietide_config.toml}；拿不到服务器时返回 null */
    private static Path tomlMirrorPath() {
        net.minecraft.server.MinecraftServer server = serverSupplier == null ? null : serverSupplier.get();
        if (server == null) return null;
        return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("enik_zombietide_config.toml");
    }

    /**
     * 【v0.2.187】兼容 v0.2.186 的 JSON 镜像：读出来写到 TOML 并返回 true。
     * <p>只在新 TOML 不存在时调用一次；迁移成功后 JSON 不再被读取（保留不动，作为备份）。
     */
    private boolean tryMigrateLegacyJson() {
        Path toml = tomlMirrorPath();
        if (toml == null) return false;
        Path json = toml.resolveSibling("enik_zombietide_config.json");
        if (!Files.exists(json)) return false;
        try {
            String text = Files.readString(json, java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(text);
            var parsed = ZombietideConfig.CODEC.parse(
                    com.mojang.serialization.JsonOps.INSTANCE, el);
            if (parsed.result().isPresent()) {
                this.config = parsed.result().get();
                writeTomlMirror();
                EnikZombietide.LOGGER.info("[Zombietide] 已把旧 JSON 配置迁移为 TOML: {}", toml);
                return true;
            }
        } catch (Exception e) {
            EnikZombietide.LOGGER.warn("[Zombietide] 旧 JSON 迁移失败，忽略: {}", e.toString());
        }
        return false;
    }

    /** 【v0.2.187】尝试从 TOML 读取配置；成功返回 true */
    private boolean tryLoadTomlMirror() {
        Path path = tomlMirrorPath();
        if (path == null || !Files.exists(path)) return false;
        try {
            this.config = ZombietideConfigToml.read(path);
            EnikZombietide.LOGGER.info("[Zombietide] 已从 TOML 加载世界配置: {}", path);
            return true;
        } catch (Exception e) {
            EnikZombietide.LOGGER.warn("[Zombietide] 读取 TOML 失败，回退到 .dat: {}", e.toString());
        }
        return false;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        // 【v0.2.187】TOML 优先：玩家可能直接改了存档目录里的 toml
        if (tryLoadTomlMirror()) return;
        // 兼容 v0.2.186 的 JSON 镜像：存在则迁移成 TOML（避免手改值丢失）
        if (tryMigrateLegacyJson()) return;

        if (tag == null || tag.isEmpty()) {
            this.config = ZombietideConfig.defaults();
        } else {
            DataResult<ZombietideConfig> result = ZombietideConfig.CODEC.parse(NbtOps.INSTANCE, tag);
            result.resultOrPartial(EnikZombietide.LOGGER::error)
                    .ifPresent(config -> this.config = config);
        }
        // 【v0.2.188】关键修复：从 .dat / 默认值加载后**立刻生成 TOML**。
        // 原先只在 save() 里写，而 save() 要等 MC 自动保存（默认 5 分钟）或退出存档，
        // 玩家刚进存档时根本找不到文件。
        // 注意：若服务器实例尚未就绪（tomlMirrorPath 返回 null），这里会跳过，
        // 后续 save() 仍会补写，不影响正确性。
        writeTomlMirror();
    }

    // ==================== 26.1 持久化（Codec 驱动） ====================

    public static final Codec<ZombietideConfigData> CODEC =
            ZombietideConfig.CODEC.xmap(ZombietideConfigData::new, ZombietideConfigData::getConfig);

    public static final SavedDataType<ZombietideConfigData> TYPE =
            new SavedDataType<>(ID_LOCATION, ZombietideConfigData::new, CODEC);

}