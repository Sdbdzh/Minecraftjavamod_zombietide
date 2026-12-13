package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * 玩家血债世界级存储（SavedData，Level Data）。
 *
 * <p>以下三点是 v0.1.5x 之前「血债存在 attachment 里」时代的历史问题，仅作背景保留：
 * 现行已改为世界级 SavedData，且只有 23460 一个结算点。
 * <p>血债原本存在 {@code PlayerHordeData} attachment 里，而 attachment 必须拿到在线
 * {@code ServerPlayer} 实例才能读写。这导致三个问题：
 * <ul>
 *   <li>23460 起火结算时离线玩家 {@code findTarget} 返回 null 被跳过，血债没写</li>
 *   <li>次日黎明结算时僵尸已清除、{@code count == 0}，触发「全灭清零」把血债归零</li>
 *   <li>{@code lastDebtSettledDay} 与 {@code pendingDebtSettle} 是内存结构，重启即丢</li>
 * </ul>
 *
 * <p>改为世界级持久化后，结算不再依赖实体是否在线；结算日与待结算表也一并持久化。
 *
 * <p><b>所有调用必须传主世界 Level</b>——SavedData 按 Level 归属，传错维度会读到另一份数据。
 */
public class PlayerDebtData extends SavedData {

    public static final String ID = "enik_zombietide_player_debt";

    // 【26.1 迁移】SavedData.Factory 已移除，改用 SavedDataType + Codec（定义见类末尾）

    /**
     * @param settledWave 【v0.2.147 起启用】最近一次触发/结算的波次序号。
     *                    <p>原本是 v0.1.55 的「按波次去重」标记，v0.1.56 后闲置；
     *                    v0.2.147 复用它存放「当前波次」，让血债结算在<b>玩家离线时</b>
     *                    也能拿到波次号（附件读不到，SavedData 可读）。
     *                    <p>-1 = 从未触发。Codec 键名保留 {@code settledWave} 以兼容老存档。
     */
    public record Entry(int debt, long lastSettledDay, int settledWave) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("debt").forGetter(Entry::debt),
                // lastSettledDay 必须保留为必填字段：删掉会让老存档 Entry 解析失败，
                // resultOrPartial 会静默丢弃整张表 → 血债全部归 0。
                Codec.LONG.fieldOf("lastSettledDay").forGetter(Entry::lastSettledDay),
                // 【v0.2.147 起启用】存放「当前波次号」，由 setWaveSeq 写入、getWaveSeq 读取，
                // 供 last_only 血债模式按波次过滤僵尸（SavedData，玩家离线也可读）。
                // 默认 -1：若默认 0 会让首次结算被误判「已结算」。
                Codec.INT.optionalFieldOf("settledWave", -1).forGetter(Entry::settledWave)
        ).apply(instance, Entry::new));

        public Entry(int debt, long lastSettledDay) {
            this(debt, lastSettledDay, -1);
        }

        public static Entry empty() {
            return new Entry(0, Long.MIN_VALUE, -1);
        }
    }

    /** 玩家 UUID -> 血债条目（Entry：血债 / 最后结算日 / 已结算波次序号） */
    private final Map<UUID, Entry> entries = new HashMap<>();
    /** 待血债结算的目标（只含玩家，村民在入表前已被 isKnown 过滤） */
    private final Set<UUID> pending = new HashSet<>();

    public PlayerDebtData() {
    }

    public static PlayerDebtData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }

    /**
     * 注册玩家（触发尸潮时调用）。
     *
     * <p>同时充当「已知玩家」标记：离线玩家实体为 null，无法再用
     * {@code instanceof ServerPlayer} 区分玩家与村民，因此以本表是否有记录为准。
     * <b>触发路径必须调用，否则该玩家的血债永远记不上。</b>
     */
    public void register(UUID uuid) {
        if (entries.putIfAbsent(uuid, Entry.empty()) == null) {
            setDirty();
        }
    }

    public boolean isKnown(UUID uuid) {
        return entries.containsKey(uuid);
    }

    public int getDebt(UUID uuid) {
        Entry e = entries.get(uuid);
        return e == null ? 0 : e.debt();
    }

    /**
     * 【v0.2.147】写入当前波次序号（触发尸潮时调用）。
     * <p>存进 {@code settledWave} 字段——SavedData 持久化，玩家离线后仍可读取，
     * 解决「离线时 currentWaveSeq 返回 0 → last_only 统计不到」的问题。
     */
    public void setWaveSeq(UUID uuid, int waveSeq) {
        Entry e = entries.get(uuid);
        int debt = e == null ? 0 : e.debt();
        long day = e == null ? Long.MIN_VALUE : e.lastSettledDay();
        entries.put(uuid, new Entry(debt, day, waveSeq));
        setDirty();
    }

    /** 【v0.2.147】读取当前波次序号（离线可读）；无记录返回 -1 */
    public int getWaveSeq(UUID uuid) {
        Entry e = entries.get(uuid);
        return e == null ? -1 : e.settledWave();
    }

    public void setDebt(UUID uuid, int debt) {
        Entry e = entries.get(uuid);
        long day = e == null ? Long.MIN_VALUE : e.lastSettledDay();
        int settled = e == null ? -1 : e.settledWave();   // 保留波次标记，不能丢
        entries.put(uuid, new Entry(Math.max(0, debt), day, settled));
        setDirty();
    }

    /**
     * 【当前无调用点，保留备查；⚠️ v0.2.147 起语义已变更，勿直接使用】
     * <p>{@code settledWave} 现在存放的是「当前波次号」（由 {@link #setWaveSeq} 写入），
     * 不再是「已结算波次」。调用本方法会把当前波次误判为「已结算」。
     * <p>该目标的这一波是否已经结算过血债。
     * <p>v0.1.55 引入「按波次去重」，v0.1.56 改为结算点唯一（只有 23460 起火结算）后不再需要判断。
     * 保留以便将来若加回第二个结算点时直接复用。
     * <p>{@code waveSeq <= 0} 表示波次未分配（初始态 / 重置后），<b>永不判为已结算</b>——
     * 否则重置路径用 4 参构造写入的 waveSeq=0 会被 settledWave=0 误挡。
     */
    public boolean isWaveSettled(UUID uuid, int waveSeq) {
        if (waveSeq <= 0) return false;
        Entry e = entries.get(uuid);
        return e != null && e.settledWave() == waveSeq;
    }

    /**
     * 【当前无调用点，保留备查；⚠️ v0.2.147 起语义已变更，勿直接使用】
     * <p>会把 {@code settledWave} 覆盖成「已结算波次」，破坏 {@link #getWaveSeq} 的当前波次语义。
     */
    public void markWaveSettled(UUID uuid, int waveSeq) {
        Entry e = entries.get(uuid);
        int debt = e == null ? 0 : e.debt();
        long day = e == null ? Long.MIN_VALUE : e.lastSettledDay();
        entries.put(uuid, new Entry(debt, day, waveSeq));
        setDirty();
    }

    /** 【当前无调用点，保留备查】按天判断是否已结算（v0.1.55 前的机制）。 */
    public boolean isSettled(UUID uuid, long day) {
        Entry e = entries.get(uuid);
        return e != null && e.lastSettledDay() == day;
    }

    /** 【当前无调用点，保留备查】按天标记已结算（v0.1.55 前的机制）。 */
    public void markSettled(UUID uuid, long day) {
        Entry e = entries.get(uuid);
        int debt = e == null ? 0 : e.debt();
        int settled = e == null ? -1 : e.settledWave();   // 保留波次标记
        entries.put(uuid, new Entry(debt, day, settled));
        setDirty();
    }

    public void markPending(UUID uuid) {
        if (pending.add(uuid)) {
            setDirty();
        }
    }

    public void clearPending(UUID uuid) {
        if (pending.remove(uuid)) {
            setDirty();
        }
    }

    /** 取出全部待结算目标并清空（调用方负责逐个结算） */
    public List<UUID> drainPending() {
        List<UUID> out = new ArrayList<>(pending);
        if (!pending.isEmpty()) {
            pending.clear();
            setDirty();
        }
        return out;
    }

    /**
     * 【v0.2.169 修 #384】【v0.2.170 修 #404】清理陈旧条目：血债为 0、{@code lastSettledDay}
     * 早于 {@code currentDay - keepDays}、**且不在保护集合里**的玩家。
     * <p>原先没有任何清理机制——{@code register()} 在每次玩家进入世界时都会调用，
     * 每一个进过服的玩家 UUID 都会在 SavedData 里永久留一条 Entry。
     *
     * <p><b>⚠️ 为什么必须有 {@code activeTargets}（v0.2.170 修 #404）</b>：
     * {@code lastSettledDay} 实际上**不可靠**——{@code register()} 写的是 {@code Entry.empty()}
     * （{@code Long.MIN_VALUE}），{@code setDebt()} 不刷新它，唯一会写真实日期的
     * {@code markSettled()} 全仓库无调用点。于是「血债为 0」的条目条件恒成立，
     * 清理器每 40 tick 会把**刚注册**的玩家条目删掉 → {@code isKnown} 返回 false →
     * {@code settleDebtForTarget} / 23460 结算 / 跳变强清全部跳过，**血债结算整体失效**。
     * <p>因此调用方必须传入「绝不能清理」的目标集合（在线玩家 / 待结算 / 活跃波次 / 场上还有僵尸）。
     *
     * @param activeTargets 保护集合：这些 UUID 的条目一律跳过（可为 null）
     */
    public int pruneStaleEntries(long currentDay, int keepDays, java.util.Set<UUID> activeTargets) {
        int removed = 0;
        var it = entries.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            UUID uuid = entry.getKey();
            var e = entry.getValue();
            if (pending.contains(uuid)) continue;                                  // 待结算
            if (activeTargets != null && activeTargets.contains(uuid)) continue;   // 活跃 / 在线
            if (e.debt() == 0 && e.lastSettledDay() < currentDay - keepDays) {
                it.remove();
                removed++;
            }
        }
        if (removed > 0) setDirty();
        return removed;
    }

    /** 清空全部玩家血债与待结算表（{@code /zombietide debug clear} 使用） */
    public void clearAll() {
        entries.clear();
        pending.clear();
        setDirty();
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

        ListTag pendingTag = new ListTag();
        for (UUID uuid : pending) {
            pendingTag.add(StringTag.valueOf(uuid.toString()));
        }
        tag.put("pending", pendingTag);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        entries.clear();
        pending.clear();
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

        ListTag pendingTag = tag.getList("pending").orElseGet(net.minecraft.nbt.ListTag::new);
        for (int i = 0; i < pendingTag.size(); i++) {
            try {
                pending.add(UUID.fromString(pendingTag.getStringOr(i, "")));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    // ==================== 26.1 持久化（Codec 驱动） ====================

    public static final Identifier ID_LOCATION =
            Identifier.fromNamespaceAndPath("enik_zombietide", "player_debt");

    public static final Codec<PlayerDebtData> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.unboundedMap(net.minecraft.core.UUIDUtil.STRING_CODEC, Entry.CODEC)
                            .fieldOf("entries").forGetter(d -> Map.copyOf(d.entries)),
                    Codec.list(net.minecraft.core.UUIDUtil.STRING_CODEC)
                            .fieldOf("pending").forGetter(d -> List.copyOf(d.pending)))
            .apply(i, (entries, pending) -> {
                PlayerDebtData d = new PlayerDebtData();
                d.entries.putAll(entries);
                d.pending.addAll(pending);
                return d;
            }));

    public static final SavedDataType<PlayerDebtData> TYPE =
            new SavedDataType<>(ID_LOCATION, PlayerDebtData::new, CODEC);

}
