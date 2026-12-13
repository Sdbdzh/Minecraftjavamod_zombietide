package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * 尸潮刷怪进度世界级存储（SavedData，Level Data）。
 *
 * <p>刷怪引擎的运行时状态（{@code activeHordes}、{@code batchTimer} 等）是 JVM 内存，
 * 服务器重启即清空——尸潮生成期间重启会导致本应刷 60 只只刷了 24 只、剩余永远不刷。
 *
 * <p>本表只持久化一个数：<b>每个进行中的尸潮还有多少只没刷</b>。重启后
 * {@code HordeSpawner.update} 的恢复逻辑按表重建内存状态继续刷怪。
 *
 * <p><b>自愈约定</b>：部分结束路径（黎明 waveActive 重置、跨天对账）不逐一从本表 remove——
 * 恢复逻辑在下次 update 时校验目标是否仍处于当天波次中
 * （玩家 {@code waveActive && lastTriggerDay == today} / 村民调度表同条件），校验不过就 remove，
 * 因此残留条目最多存活到下一次 update tick。
 * <p>【v0.2.169 修 #395】但**强制清除（{@code forceClearAllHordes}）与四散（{@code scatterZombies}）
 * 是当 tick 就逐个 remove 的**，不属于自愈路径。
 *
 * <p><b>所有调用必须传主世界 Level</b>——SavedData 按 Level 归属。
 */
public class HordeProgressData extends SavedData {

    public static final String ID = "enik_zombietide_horde_progress";

    // 【26.1 迁移】SavedData.Factory 已移除，改用 SavedDataType + Codec（定义见类末尾）

    public record Entry(int remaining, boolean villager) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("remaining").forGetter(Entry::remaining),
                Codec.BOOL.fieldOf("villager").forGetter(Entry::villager)
        ).apply(instance, Entry::new));
    }

    /** 尸潮目标 UUID -> 剩余待刷数量 + 是否村民尸潮 */
    private final Map<UUID, Entry> entries = new HashMap<>();

    public HordeProgressData() {
    }

    public static HordeProgressData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }

    /** 记录/更新某目标的剩余待刷数（每个写方法末尾 setDirty） */
    public void setRemaining(UUID targetId, int remaining, boolean villager) {
        if (remaining <= 0) {
            remove(targetId);
            return;
        }
        entries.put(targetId, new Entry(remaining, villager));
        setDirty();
    }

    public Entry get(UUID targetId) {
        return entries.get(targetId);
    }

    public void remove(UUID targetId) {
        if (entries.remove(targetId) != null) {
            setDirty();
        }
    }

    /** 全部清空（{@code /zombietide debug clear} 使用） */
    public void clearAll() {
        if (!entries.isEmpty()) {
            entries.clear();
            setDirty();
        }
    }

    /** 返回内部可变 entries 映射（非只读视图）：调用方可在遍历中 remove 做自愈，改动后须自行 setDirty()。
     *  当前 {@code HordeSpawner.update()} 的重启恢复逻辑即如此使用。 */
    public Map<UUID, Entry> getAll() {
        return entries;
    }

    /** 【26.1 迁移】保存已由 CODEC 接管，本方法不再被 SavedData 调用，保留备查。 */
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag entriesTag = new CompoundTag();
        for (var e : entries.entrySet()) {
            DataResult<Tag> result = Entry.CODEC.encodeStart(NbtOps.INSTANCE, e.getValue());
            result.resultOrPartial(EnikZombietide.LOGGER::error).ifPresent(encoded -> {
                if (encoded instanceof CompoundTag compound) {
                    entriesTag.put(e.getKey().toString(), compound);
                }
            });
        }
        tag.put("entries", entriesTag);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        entries.clear();
        if (tag == null || tag.isEmpty()) {
            return;
        }
        CompoundTag entriesTag = tag.getCompoundOrEmpty("entries");
        for (String key : entriesTag.keySet()) {
            try {
                UUID uuid = UUID.fromString(key);
                DataResult<Entry> result = Entry.CODEC.parse(NbtOps.INSTANCE, entriesTag.getCompoundOrEmpty(key));
                result.resultOrPartial(EnikZombietide.LOGGER::error).ifPresent(e -> entries.put(uuid, e));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    // ==================== 26.1 持久化（Codec 驱动） ====================

    public static final Identifier ID_LOCATION =
            Identifier.fromNamespaceAndPath("enik_zombietide", "horde_progress");

    public static final Codec<HordeProgressData> CODEC = Codec.unboundedMap(
                    net.minecraft.core.UUIDUtil.STRING_CODEC, Entry.CODEC)
            .xmap(m -> {
                HordeProgressData d = new HordeProgressData();
                d.entries.putAll(m);
                return d;
            }, d -> Map.copyOf(d.entries));

    public static final SavedDataType<HordeProgressData> TYPE =
            new SavedDataType<>(ID_LOCATION, HordeProgressData::new, CODEC);

}
