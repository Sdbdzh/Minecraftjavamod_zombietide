package com.enik.zombietide.config;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 【v0.2.165 修 #322】尸潮僵尸索引（SavedData，Level Data）：僵尸 UUID → (尸潮目标 UUID, 波次序号)。
 *
 * <p><b>为什么需要它</b>：{@code HordeSpawner} 的 {@code hordeZombieUuids} 只是内存集合，
 * 且 {@code scatterZombies} 依赖 {@code level.getEntity(uuid)} 读取僵尸 NBT 里的 targetId / wave_id。
 * 区块未加载时实体拿不到 → 这些僵尸既不进 {@code scatterTargets}（23460 不结算）、
 * 也不进 {@code pendingDespawnZombies}（区块加载时不清理），会以 {@code state=0} 活到白天。
 *
 * <p><b>语义</b>：条目在僵尸<b>生成时写入</b>、<b>死亡/转化/清除时移除</b>。
 * 因此「索引里还有、但实体当前未加载」等价于**仍存活**——僵尸只有在区块加载时才会被玩家杀死。
 * 结算时用它补计未加载区块的存活数；{@code waveSeq} 让 {@code last_only} 模式也能只数本波。
 *
 * <p><b>兼容性</b>：老存档没有本表 → 索引为空 → 相关路径退回旧行为（跳过未加载僵尸），不会报错。
 * v0.2.165 首版的索引只存 target（字符串值），v0.2.166 起 NBT 改为复合标签并带 wave；
 * 读到旧格式（值为字符串而非复合标签）时该条目按「target 有、wave=0」容错加载。
 *
 * <p><b>所有调用必须传主世界 Level</b>——SavedData 按 Level 归属，尸潮只生成在主世界。
 */
public class HordeZombieIndexData extends SavedData {

    public static final String ID = "enik_zombietide_horde_zombie_index";

    public static final SavedData.Factory<HordeZombieIndexData> FACTORY = new SavedData.Factory<>(
            HordeZombieIndexData::new,
            (tag, registries) -> {
                HordeZombieIndexData data = new HordeZombieIndexData();
                data.load(tag, registries);
                return data;
            }
    );

    /** @param targetId 尸潮目标；@param waveSeq 生成时的波次序号（与僵尸 NBT {@code zombietide_wave_id} 一致） */
    public record Entry(UUID targetId, int waveSeq) {
    }

    /** 僵尸 UUID → 目标 + 波次 */
    private final Map<UUID, Entry> entries = new HashMap<>();

    public HordeZombieIndexData() {
    }

    public static HordeZombieIndexData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(FACTORY, ID);
    }

    /** 生成僵尸时登记 */
    public void put(UUID zombieId, UUID targetId, int waveSeq) {
        if (zombieId == null || targetId == null) return;
        entries.put(zombieId, new Entry(targetId, waveSeq));
        setDirty();
    }

    /** 死亡 / 转化（旧 UUID） / 清除时移除 */
    public void remove(UUID zombieId) {
        if (zombieId != null && entries.remove(zombieId) != null) {
            setDirty();
        }
    }

    /** 取该僵尸的索引条目；无记录返回 null（老存档 / 已移除） */
    public Entry get(UUID zombieId) {
        return entries.get(zombieId);
    }

    /** 全部清空（{@code /zombietide debug clear} 与时间跳变强清） */
    public void clearAll() {
        if (!entries.isEmpty()) {
            entries.clear();
            setDirty();
        }
    }

    /** 快照（遍历时用，避免并发修改） */
    public Map<UUID, Entry> snapshot() {
        return new HashMap<>(entries);
    }

    public int size() {
        return entries.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag entriesTag = new CompoundTag();
        for (var e : entries.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putString("target", e.getValue().targetId().toString());
            item.putInt("wave", e.getValue().waveSeq());
            entriesTag.put(e.getKey().toString(), item);
        }
        tag.put("entries", entriesTag);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        entries.clear();
        if (tag == null || tag.isEmpty()) {
            return;
        }
        CompoundTag entriesTag = tag.getCompound("entries");
        for (String key : entriesTag.getAllKeys()) {
            try {
                UUID zombieId = UUID.fromString(key);
                String targetText;
                int wave;
                if (entriesTag.get(key) instanceof CompoundTag item) {
                    targetText = item.getString("target");
                    wave = item.getInt("wave");
                } else {
                    // v0.2.165 首版格式：值直接是 target 的字符串
                    targetText = entriesTag.getString(key);
                    wave = 0;
                }
                UUID targetId = UUID.fromString(targetText);
                entries.put(zombieId, new Entry(targetId, wave));
            } catch (IllegalArgumentException ignored) {
                // 损坏条目：跳过（自愈）
            }
        }
    }
}
