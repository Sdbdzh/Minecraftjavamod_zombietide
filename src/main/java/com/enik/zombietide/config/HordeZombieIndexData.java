package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 【v0.2.165 修 #322】尸潮僵尸索引（SavedData，Level Data）：僵尸 UUID → 尸潮目标 UUID。
 *
 * <p><b>为什么需要它</b>：{@code HordeSpawner} 的 {@code hordeZombieUuids} 只是内存集合，
 * 且 {@code scatterZombies} 依赖 {@code level.getEntity(uuid)} 读取僵尸 NBT 里的 targetId。
 * 区块未加载时实体拿不到 → 这些僵尸既不进 {@code scatterTargets}（23460 不结算）、
 * 也不进 {@code pendingDespawnZombies}（区块加载时不清理），会以 {@code state=0} 活到白天。
 *
 * <p><b>语义</b>：条目在僵尸<b>生成时写入</b>、<b>死亡/转化/清除时移除</b>。
 * 因此「索引里还有、但实体当前未加载」等价于**仍存活**——僵尸只有在区块加载时才会被玩家杀死。
 * {@code settleDebtAtBurnTime} 用它补计未加载区块的存活数。
 *
 * <p><b>兼容性</b>：老存档没有本表 → 索引为空 → 相关路径退回旧行为（跳过未加载僵尸），不会报错。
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

    /** 僵尸 UUID → 尸潮目标 UUID */
    private final Map<UUID, UUID> zombieToTarget = new HashMap<>();

    public HordeZombieIndexData() {
    }

    public static HordeZombieIndexData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(FACTORY, ID);
    }

    /** 生成僵尸时登记；target 为 null 直接忽略（防御） */
    public void put(UUID zombieId, UUID targetId) {
        if (zombieId == null || targetId == null) return;
        UUID old = zombieToTarget.put(zombieId, targetId);
        if (!targetId.equals(old)) {
            setDirty();
        }
    }

    /** 死亡 / 转化（旧 UUID） / 清除时移除 */
    public void remove(UUID zombieId) {
        if (zombieId != null && zombieToTarget.remove(zombieId) != null) {
            setDirty();
        }
    }

    /** 取该僵尸对应的目标；无记录返回 null（老存档 / 已移除） */
    public UUID getTarget(UUID zombieId) {
        return zombieToTarget.get(zombieId);
    }

    /** 按目标清理（清场 / 结算完成后用） */
    public void removeByTarget(UUID targetId) {
        if (targetId != null && zombieToTarget.values().removeIf(targetId::equals)) {
            setDirty();
        }
    }

    /** 全部清空（{@code /zombietide debug clear} 与时间跳变强清） */
    public void clearAll() {
        if (!zombieToTarget.isEmpty()) {
            zombieToTarget.clear();
            setDirty();
        }
    }

    /** 快照（遍历时用，避免并发修改） */
    public Map<UUID, UUID> snapshot() {
        return new HashMap<>(zombieToTarget);
    }

    public int size() {
        return zombieToTarget.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag entriesTag = new CompoundTag();
        for (var e : zombieToTarget.entrySet()) {
            entriesTag.putString(e.getKey().toString(), e.getValue().toString());
        }
        tag.put("entries", entriesTag);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        zombieToTarget.clear();
        if (tag == null || tag.isEmpty()) {
            return;
        }
        CompoundTag entriesTag = tag.getCompound("entries");
        for (String key : entriesTag.getAllKeys()) {
            try {
                UUID zombieId = UUID.fromString(key);
                UUID targetId = UUID.fromString(entriesTag.getString(key));
                zombieToTarget.put(zombieId, targetId);
            } catch (IllegalArgumentException ignored) {
                // 损坏条目：跳过（自愈）
            }
        }
    }
}
