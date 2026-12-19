package com.enik.zombietide.horde;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.VillagerScheduleData;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.network.ModMessages;
import com.enik.zombietide.sound.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.Random;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.ArrayList;

/**
 * 尸潮刷怪引擎：负责尸潮僵尸的分批生成、目标锁定、全局上限协调、血债结算与黎明清理。
 */
public class HordeSpawner {

    private static final Random RANDOM = new Random();

    // 尸潮僵尸标签键（用于识别属于哪场尸潮的僵尸）
    /** 【v0.2.190】公开：debug glow 无参模式需要在命令侧用同一口径筛实体 */
    public static final String HORDE_TARGET_UUID_KEY = "zombietide_horde_target";
    private static final String HORDE_WAVE_ID_KEY = "zombietide_wave_id";
    private static final String HORDE_STATE_KEY = "zombietide_state"; // 0=active, 1=scattering, 2=despawned（预留，当前无任何写入点，分支不可达）
    /** 【v0.2.90】僵尸出生点（BlockPos.asLong），四散时直接走回这里，取代 Marker 诱饵 */
    public static final String HORDE_SPAWN_POS_KEY = "zombietide_spawn_pos";
    /** 【v0.2.161 修 #296】采样次数硬上限，设置页滑块也用它，避免「显示值 ≠ 生效值」 */
    public static final int MAX_SPAWN_ATTEMPTS = 500;
    // 正在进行的尸潮：target UUID -> 剩余需刷怪数量
    private static final Map<UUID, Integer> activeHordes = new HashMap<>();
    // 批次计时器
    private static final Map<UUID, Integer> batchTimer = new HashMap<>();

    // 村民尸潮半径存储
    private static final Map<UUID, Double> villagerHordeRadii = new HashMap<>();

    // 【v0.1.62 修复 #168】四散僵尸集合：UUID -> 到 23460 的名义倒计时。
    // 注意：该倒计时值当前**不被读取**（v0.2.90 起四散改走 NBT 出生点导航、Marker 诱饵已删除；
    // 23460 由 settleDebtAtBurnTime 统一清除）；这里主要作为"已处于四散态"的标记集合使用。
    private static final Map<UUID, Integer> scatteringZombies = new ConcurrentHashMap<>();

    // 所有活跃的尸潮僵尸 UUID 集合（用于四散时快速遍历，避免全实体扫描）
    private static final Set<UUID> hordeZombieUuids = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    // 【v0.1.63 修复 #179】23460 结算时所在区块未加载、拿不到实体对象的四散僵尸 UUID。
    // 服务端此时既不能 discard 也不能写 NBT，只能记在这里，待区块加载（onEntityJoinLevel）时立即清除。
    // 该集合是纯运行时状态，服务器重启即丢；重启兜底靠僵尸自带的 state==1 + 四散窗口判定。
    private static final Set<UUID> pendingDespawnZombies = ConcurrentHashMap.newKeySet();

    // 【v0.1.63 修复 #179】zombieUuid -> targetId 旁路索引：转入四散 / 重启重注册时写入。
    // 用途：23460 清除时即使实体未加载，也能补全 clearedTargets，保证 clearPending /
    // 相关收尾动作一个不漏。
    private static final Map<UUID, UUID> scatterZombieTarget = new ConcurrentHashMap<>();
    /**
     * 【v0.2.146】本波次序号缓存：targetId -> waveSeq。
     * <p>刷怪时写进僵尸 NBT（{@code zombietide_wave_id}），结算时用于区分「本波新增」与「上波残留」。
     * 由 startHorde 写入、clearInternalState 清理。
     */
    private static final Map<UUID, Integer> currentWaveSeqCache = new ConcurrentHashMap<>();

    // 本次 JVM 进程内已触发/恢复过的尸潮目标。进程重启即清空，因此可用于判断
    // 恢复日志的原因：首次见到 = 进度来自存档（服务器重启），已见过 = 目标重新上线/加载。
    private static final Set<UUID> seenHordesThisSession = ConcurrentHashMap.newKeySet();

    // 夜前警告已发送的模组天数记录：target UUID -> 已警告的 modDay（避免重复触发）
    // 现用于清晨提醒防重复
    private static final Map<UUID, Integer> warnedNightBefore = new ConcurrentHashMap<>();

    /**
     * 重置所有静态状态（服务器启动时调用，v0.1.61 修复 #140）。
     * <p>单机「退出存档 → 进另一个存档」不重启 JVM，这些静态 Map/Set 会残留
     * 上个世界的僵尸 UUID / 活跃波次 / 四散倒计时，导致新存档出现幽灵数据。
     * <p>只在**进程级**（{@code onServerStarted}）清；玩家登录/换维度不清。
     * 存档里的真实进度由 {@code HordeProgressData}（SavedData）持有，重启后
     * 由 {@code update()} 自行恢复，清的只是内存索引。
     */
    public static void resetState() {
        activeHordes.clear();
        batchTimer.clear();
        villagerHordeRadii.clear();
        scatteringZombies.clear();
        hordeZombieUuids.clear();
        pendingDespawnZombies.clear();
        scatterZombieTarget.clear();
        seenHordesThisSession.clear();
        warnedNightBefore.clear();
        // 【v0.2.149 修 #286】v0.2.146 新增的波次缓存也要清：
        // 单机换存档不重启 JVM 时残留条目会让恢复路径 putIfAbsent 沿用旧波次号。
        currentWaveSeqCache.clear();
        // 【v0.2.161 修 #304】出生大叫的全局冷却也要复位：
        // 单机换存档不重启 JVM 时，旧存档的 LAST_SPAWN_CALL_TICK 可能是几十万，
        // 新存档 gameTime 从 0 起 → now - 旧值 长期为负 → 大叫静默数小时。
        LAST_SPAWN_CALL_TICK = -1000L;
    }

    /**
     * 随机尸潮数量：对 min/max 做容错（配置可能被改成 min > max）。
     * 直接 {@code nextInt(max-min+1)} 在 max&lt;min 时会抛 IllegalArgumentException 导致服务端崩溃。
     */
    public static int rollHordeSize(int min, int max) {
        int lo = Math.min(min, max);
        int hi = Math.max(min, max);
        return lo + RANDOM.nextInt(hi - lo + 1);
    }

    /**
     * 启动一场尸潮。
     * @param level 服务器端世界
     * @param targetId 触发尸潮的目标 UUID
     * @param target 主目标实体
     * @param total 本波总僵尸数
     * @param config 配置
     * @param isVillager 是否为村民尸潮
     * @param radius 生成半径
     */
    public static void startHorde(ServerLevel level, UUID targetId, LivingEntity target, int total, ZombietideConfig config, boolean isVillager, double radius) {
        // 防御：若已有未刷完的批次，覆盖会丢弃前一波剩余。调用方（trigger 命令）已拦截，
        // 这里保留 warn 以便其它调用路径出问题时能从日志发现。
        int previous = getActiveRemaining(targetId);
        if (previous > 0) {
            ModLog.warn("尸潮 {} 仍在生成中（剩余 {} 只），本次 startHorde 将覆盖并丢弃该进度", targetId, previous);
        }
        seenHordesThisSession.add(targetId);
        // 【v0.2.146】缓存本波序号：spawnZombie 会把它写进每只僵尸的 NBT
        currentWaveSeqCache.put(targetId, waveSeqOf(level, targetId));
        activeHordes.put(targetId, total);
        // 保护：第1批延迟 batchTick 才生成，避免同一 tick 瞬间全部刷完
        batchTimer.put(targetId, Math.max(1, config.batchTick()));
        // 存储是否为村民尸潮和半径信息（用于后续刷怪）
        if (isVillager) {
            villagerHordeRadii.put(targetId, radius);
        } else {
            villagerHordeRadii.remove(targetId);
        }

        // 持久化剩余待刷数：服务器重启后由 update() 的恢复逻辑继续刷
        com.enik.zombietide.config.HordeProgressData.get(level).setRemaining(targetId, total, isVillager);

        ModLog.info("尸潮触发：目标 {}，数量 {}，类型 {}", targetId, total, isVillager ? "村民" : "玩家");

        // 根据目标所在生物群系预测僵尸变种分布
        String variantInfo = predictVariantDistribution(level, target.blockPosition());

        // 触发通知（仅一次，包含详细信息：触发者、UUID、数量、半径、类型、变种）。
        // 【v0.2.169 修 #380】实际只发给**全服非生存/非冒险玩家**（创造/旁观），见下方 v0.2.144 实现；
        // 生存/冒险的触发者靠标题与旁白感知，不刷聊天栏。
        net.minecraft.network.chat.Component targetUuidComp = net.minecraft.network.chat.Component.literal(targetId.toString())
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.ChatFormatting.AQUA)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND, targetId.toString()))
                        .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                                net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                                net.minecraft.network.chat.Component.literal("点击填入 UUID"))));
        net.minecraft.network.chat.Component hordeMsg = net.minecraft.network.chat.Component.literal("[尸潮已触发] ")
                .append(net.minecraft.network.chat.Component.literal("触发者=")
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)))
                .append(targetUuidComp)
                .append(net.minecraft.network.chat.Component.literal(" 类型=")
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)))
                .append(net.minecraft.network.chat.Component.literal(isVillager ? "村民" : "玩家")
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(isVillager ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.YELLOW)))
                .append(net.minecraft.network.chat.Component.literal(" 数量=" + total)
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)))
                .append(net.minecraft.network.chat.Component.literal(" 半径=" + (int) radius)
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)))
                .append(net.minecraft.network.chat.Component.literal(" 变种=" + variantInfo)
                        .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.LIGHT_PURPLE)));

        // 【v0.2.144】触发通知改为全服非生存/非冒险玩家（创造、旁观）可见——
        // 与血债结算/四散通知口径一致；生存玩家靠标题与旁白感知，不刷聊天栏。
        for (ServerPlayer p : level.getPlayers(pl -> pl.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
                && pl.gameMode.getGameModeForPlayer() != GameType.ADVENTURE)) {
            p.sendSystemMessage(hordeMsg);
        }
    }

    /** 兼容旧调用：默认玩家尸潮，使用配置中的 playerRadius */
    public static void startHorde(ServerLevel level, UUID targetId, LivingEntity target, int total, ZombietideConfig config) {
        startHorde(level, targetId, target, total, config, false, config.playerRadius());
    }

    /** 每 tick 更新尸潮刷怪状态（分批生成）+ 更新四散僵尸计时器 */
    public static void update(ServerLevel level, ZombietideConfig config) {
        // 【重启恢复】按 HordeProgressData 重建被重启清空的刷怪状态。
        // 校验目标仍处于当天波次中才恢复；校验不过（波次已结束/跨天）则 remove 自愈。
        var progress = com.enik.zombietide.config.HordeProgressData.get(level);
        if (!progress.getAll().isEmpty()) {
            long today = level.getDayTime() / 24000L;
            for (var it = progress.getAll().entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                UUID targetId = e.getKey();
                var entry = e.getValue();
                if (activeHordes.containsKey(targetId)) continue;
                if (entry.remaining() <= 0) {
                    it.remove(); progress.setDirty(); continue;
                }
                boolean stillActive;
                if (entry.villager()) {
                    var sched = level.getDataStorage().computeIfAbsent(
                            com.enik.zombietide.config.VillagerScheduleData.FACTORY,
                            com.enik.zombietide.config.VillagerScheduleData.ID).getScheduleOrNull(targetId);
                    stillActive = sched != null && sched.waveActive() && sched.lastTriggerDay() == (int) today;
                } else {
                    var player = level.getServer().getPlayerList().getPlayer(targetId);
                    if (player == null) continue;   // 离线玩家：保留进度，等上线后再恢复
                    var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                    stillActive = data.waveActive() && data.lastTriggerDay() == (int) today;
                }
                if (!stillActive) {
                    it.remove(); progress.setDirty(); continue;
                }
                // 目标实体未加载 / 不在主世界：保留进度，等实体加载后再恢复。
                // 否则 spawnZombie 找不到目标会「生成失败仍递减 remaining」，把剩余数量空刷掉。
                // 用 findTarget 而非裸 getEntity：ServerLevel 的 UUID 索引对已加载村民不可靠，
                // 裸查会把「已加载的村民」误判为「未加载」，导致村民尸潮重启后永不恢复。
                if (findTarget(level, targetId) == null) continue;
                activeHordes.put(targetId, entry.remaining());
                batchTimer.put(targetId, Math.max(1, config.batchTick()));
                // 【v0.2.146】恢复路径不经过 startHorde，必须在这里补填波次缓存，
                // 否则续刷的僵尸 wave_id 写成 0，与真实 waveSeq 不匹配 → last_only 统计为 0。
                currentWaveSeqCache.putIfAbsent(targetId, waveSeqOf(level, targetId));
                if (entry.villager()) {
                    villagerHordeRadii.put(targetId, (double) config.villagerRadius());
                }
                // add() 返回 true 表示本次进程首次见到该目标 -> 进度来自存档（服务器重启）；
                // 返回 false 表示本进程内已触发过 -> 只是目标重新上线 / 重新加载，并非重启。
                boolean firstSeen = seenHordesThisSession.add(targetId);
                String reason = firstSeen ? "服务器重启" : "目标重新上线/加载";
                ModLog.info("尸潮进度恢复（{}）：目标 {} 剩余 {} 只继续生成（类型 {}）",
                        reason, targetId, entry.remaining(), entry.villager() ? "村民" : "玩家");
            }
        }

        if (activeHordes.isEmpty() && scatteringZombies.isEmpty()) return;

        // 1. 更新正在进行的尸潮刷怪
        if (!activeHordes.isEmpty()) {
            java.util.List<UUID> targets = new java.util.ArrayList<>(activeHordes.keySet());

            for (UUID targetId : targets) {
                Integer remaining = activeHordes.get(targetId);
                if (remaining == null || remaining <= 0) {
                    // 所有僵尸已生成完毕，但尸潮仍在进行中（僵尸存活追逐中），
                    // waveActive 仅在黎明四散/结算时重置，不在此处重置
                    activeHordes.remove(targetId);
                    batchTimer.remove(targetId);
                    continue;
                }

                // 【兜底】已进入四散窗口：本波不再生成。
                // scatterZombies 每 20 tick 可重扫一次，若它已执行过，本函数不应再产出新僵尸
                // （新僵尸不会被 23460 的 scatteringZombies 清除，却仍会被 settleDebtAtBurnTime
                // 计入血债并活到白天；血债唯一结算点是 23460，onDawn 只重置 waveActive，不会二次结算）。
                long phaseNow = level.getDayTime() % 24000L;
                if (phaseNow >= 23460L - config.despawnSeconds() * 20L) {
                    activeHordes.remove(targetId);
                    batchTimer.remove(targetId);
                    com.enik.zombietide.config.HordeProgressData.get(level).remove(targetId);
                    ModLog.info("尸潮 {} 处于四散窗口，停止生成并作废剩余批次", targetId);
                    continue;
                }

                // 批次计时
                Integer timer = batchTimer.get(targetId);
                if (timer != null && timer > 0) {
                    batchTimer.put(targetId, timer - 1);
                    continue;
                }

                // 根据尸潮类型决定本批刷多少
                boolean isVillager = villagerHordeRadii.containsKey(targetId);
                // 【v0.2.197 修 #472】钳制下限为 1：batchSize 来自 Codec.INT 无范围校验，
                // 配成 0 会让 toSpawn=0 → 循环不跑 → else 分支 remaining-0 不变 → 整波永不刷出；
                // 配成负数则 remaining 反而增长。
                int batchSize = Math.max(1, isVillager ? config.villagerBatchSize() : config.batchSize());
                int toSpawn = Math.min(batchSize, remaining);

                // 全局上限协调：当前已存活的尸潮僵尸数
                int currentHordeZombies = countHordeZombies(level);
                int availableSlots = Math.max(0, config.globalCap() - currentHordeZombies);
                if (availableSlots == 0) {
                    // 已达上限，挂起本批次，等待僵尸死亡释放名额
                    ModLog.debug("尸潮 {} 已达全局上限 {}，挂起本批次", targetId, config.globalCap());
                    // 【v0.2.168 修 #399】与本文件其余 3 处写点一致，必须有下限保护：
                    // batchTick 的 Codec 无钳制，配成 <=0 时这里会退化成「每 tick 重试」狂刷日志。
                    batchTimer.put(targetId, Math.max(1, config.batchTick()));
                    continue;
                }
                toSpawn = Math.min(toSpawn, availableSlots);

                ModLog.debug("尸潮 {} 开始生成批次：目标生成={}, 剩余={}, 当前存活尸潮僵尸={}, 全局上限={}", 
                    targetId, toSpawn, remaining, currentHordeZombies, config.globalCap());

                // 刷出僵尸 - 只有成功生成才计数
                int actuallySpawned = 0;
                for (int i = 0; i < toSpawn; i++) {
                    if (spawnZombie(level, targetId, config, isVillager)) {
                        actuallySpawned++;
                    }
                }

                if (actuallySpawned > 0) {
                    activeHordes.put(targetId, remaining - actuallySpawned);
                    ModLog.info("尸潮 {} 本批次成功生成 {} 只，剩余 {}", targetId, actuallySpawned, remaining - actuallySpawned);
                } else {
                    // 生成完全失败：仍需递减 remaining，避免尸潮永远重试
                    activeHordes.put(targetId, remaining - toSpawn);
                    ModLog.warn("尸潮 {} 本批次生成失败（{} 只），剩余已递减至 {}，跳过本批次", targetId, toSpawn, remaining - toSpawn);
                }
                // 同步持久化进度（<=0 时自动 remove）
                var progressData = com.enik.zombietide.config.HordeProgressData.get(level);
                Integer newRemaining = activeHordes.get(targetId);
                progressData.setRemaining(targetId, newRemaining == null ? 0 : newRemaining, isVillager);

                // 设置下一批次计时（保护：batchTick 不能为0，否则会瞬间全部生成）
                batchTimer.put(targetId, Math.max(1, config.batchTick()));
            }
        }

        // 2. 四散僵尸不再在此逐 tick 倒计时；改由 settleDebtAtBurnTime 在 23460 起火时刻一次性清除
        // 这里仅保留空块以保持结构，实际清除逻辑移至 settleDebtAtBurnTime
        if (!scatteringZombies.isEmpty()) {
            // 故意留空：四散僵尸在 23460 统一清除，避免各自倒计时不同步
        }
    }

    // ============ 【v0.2.110】供 ZombieConversionMixin 使用的辅助方法 ============

    /** 尸潮目标 UUID 的 NBT 键（mixin 需要读取） */
    public static String targetKeyForMixin() { return HORDE_TARGET_UUID_KEY; }

    /** 需要复制的尸潮 NBT 键列表 */
    public static String[] hordeKeysForMixin() {
        return new String[]{HORDE_TARGET_UUID_KEY, HORDE_WAVE_ID_KEY, HORDE_STATE_KEY,
                HORDE_SPAWN_POS_KEY};
    }

    /**
     * 【v0.2.165 修 #322】尸潮僵尸死亡：从内存集合与持久化索引中移除。
     * <p>索引必须及时清——`settleDebtAtBurnTime` 会把「索引里有、实体未加载」当作仍存活，
     * 若死亡的僵尸残留在索引里，血债会被虚高。
     * <p>由 {@code ZombietideServerEvents.onLivingDeath} 调用（仅服务端）。
     */
    public static void onHordeZombieDeath(net.minecraft.world.entity.LivingEntity entity) {
        if (entity == null) return;
        if (!(entity.level() instanceof ServerLevel level)) return;
        CompoundTag tag = entity.getPersistentData();
        if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) return;
        UUID uuid = entity.getUUID();
        hordeZombieUuids.remove(uuid);
        scatteringZombies.remove(uuid);
        pendingDespawnZombies.remove(uuid);
        scatterZombieTarget.remove(uuid);
        var server = level.getServer();
        ServerLevel overworld = server != null ? server.overworld() : level;
        com.enik.zombietide.config.HordeZombieIndexData.get(overworld).remove(uuid);
    }

    /**
     * 【v0.2.166 修复查A】区块加载时发现是「应被清除的残留」（pendingDespawn / 过窗口 state=1）：
     * 取消加入前同步移除持久化索引。残留条目会被结算当成「未加载存活」虚高血债。
     */
    public static void removeZombieIndex(UUID zombieUuid, ServerLevel level) {
        var server = level.getServer();
        ServerLevel overworld = server != null ? server.overworld() : level;
        com.enik.zombietide.config.HordeZombieIndexData.get(overworld).remove(zombieUuid);
    }

    /**
     * 【v0.2.168 修 #393】把「索引里还在、但实体当前未加载」的尸潮僵尸登记到 pendingDespawnZombies。
     * <p>{@code /zombietide debug clear} 会先清空全部跟踪（含索引）再 discard 已加载实体，
     * 未加载区块的僵尸既没被 discard 也失去了跟踪 → 区块加载后会带着 NBT 重新追杀玩家。
     * 调用方需在 {@code clearActiveHordes} 之后调用本方法（它会清空 pending 集合）。
     */
    public static java.util.List<UUID> collectUnloadedHordeZombies(ServerLevel level) {
        java.util.List<UUID> unloaded = new java.util.ArrayList<>();
        for (UUID zombieUuid : com.enik.zombietide.config.HordeZombieIndexData.get(level)
                .snapshot().keySet()) {
            if (level.getEntity(zombieUuid) == null) unloaded.add(zombieUuid);
        }
        return unloaded;
    }

    /** 【v0.2.168 修 #393】登记到 pendingDespawnZombies：区块加载时由 onEntityJoinLevel 立即清除 */
    public static void requeuePendingDespawn(java.util.Collection<UUID> zombieUuids) {
        if (zombieUuids == null || zombieUuids.isEmpty()) return;
        pendingDespawnZombies.addAll(zombieUuids);
    }

    /** 转化后的新僵尸重新纳入追踪（旧 UUID 移除） */
    public static void retrackConvertedZombie(ServerLevel level, UUID newUuid, UUID oldUuid) {
        hordeZombieUuids.remove(oldUuid);
        hordeZombieUuids.add(newUuid);
        // 【v0.2.165 修 #322】索引迁移：旧 UUID 的 targetId 转给新实体，否则转化后新僵尸
        // 在区块卸载时查不到目标（且旧条目会成为幽灵「存活」）。
        // 【v0.2.168 修 #392】索引是主世界 SavedData，必须用 overworld：
        // mixin 传进来的是「实体所在维度」，异维度会读到/写到另一张表，删不到主世界那条。
        var indexLevel = level.getServer() != null ? level.getServer().overworld() : level;
        var zombieIndex = com.enik.zombietide.config.HordeZombieIndexData.get(indexLevel);
        var convertedEntry = zombieIndex.get(oldUuid);
        zombieIndex.remove(oldUuid);
        if (convertedEntry != null) {
            zombieIndex.put(newUuid, convertedEntry.targetId(), convertedEntry.waveSeq());
        }
        // 【v0.2.143 修 #267】转化时 mixin 会把 state 等 NBT 原样复制给新实体。
        // 若转化发生在四散窗口内（旧实体 state==1），必须把新 UUID 也登记进
        // scatteringZombies / pendingDespawnZombies / scatterZombieTarget——
        // 否则 settleDebtAtBurnTime 只遍历 scatteringZombies.keySet()，新僵尸永远不会被
        // 23460 discard()，会带着 state=1 永久游荡，还占 globalCap 与 HUD 计数。
        Integer scatterStart = scatteringZombies.remove(oldUuid);
        if (scatterStart != null) {
            scatteringZombies.put(newUuid, scatterStart);
        }
        if (pendingDespawnZombies.remove(oldUuid)) {
            pendingDespawnZombies.add(newUuid);
        }
        UUID indexedTarget = scatterZombieTarget.remove(oldUuid);
        if (indexedTarget != null) {
            scatterZombieTarget.put(newUuid, indexedTarget);
        }
    }

    /**
     * 【v0.2.217】该落点是否在水上/水中。
     * <p>findSpawnPos 的高度图是 MOTION_BLOCKING_NO_LEAVES：水（流体）也算「阻挡」，
     * 于是水面正上方那格空气会成为合法落点。脚下方是水（水源/流动水都是 {@code Blocks.WATER}）
     * 即视为水上生成；脚部/头部格本身是水的情况也兜底算上。
     */
    private static boolean isWaterSpawn(ServerLevel level, BlockPos feetPos) {
        return level.getBlockState(feetPos.below()).is(net.minecraft.world.level.block.Blocks.WATER)
                || level.getBlockState(feetPos).is(net.minecraft.world.level.block.Blocks.WATER)
                || level.getBlockState(feetPos.above()).is(net.minecraft.world.level.block.Blocks.WATER);
    }

    /** 在目标周围的安全地表点刷出一只僵尸，返回是否成功。绝不因找不到刷点而放弃。 */
    private static boolean spawnZombie(ServerLevel level, UUID targetId, ZombietideConfig config, boolean isVillager) {
        net.minecraft.world.entity.Entity target = findTarget(level, targetId);
        if (target == null || !target.isAlive()) {
            ModLog.warn("尸潮刷怪失败：目标 {} 不存在或已死亡，无法生成僵尸", targetId);
            return false;
        }

        // 玩家尸潮半径直接取配置；villagerHordeRadii 只保存村民尸潮的临时覆盖值
        double radius = isVillager ? villagerHordeRadii.getOrDefault(targetId, (double) config.villagerRadius())
                                   : config.playerRadius();
        // findSpawnPos 已保证绝不返回 null：全圆环按权重评分取最高，最终兜底目标脚下地表
        SpawnDecision choice = findSpawnPos(level, target, radius, config);
        BlockPos spawnPos = choice.pos();

        // 【v0.1.60 修复 #121】findSpawnPos 返回的 spawnPos **已经是第一格空气**
        // （高度图 = 最高阻挡方块 y + 1）。v0.1.59 只改了 findSpawnPos 里的净空检查，
        // 这里仍 .above() → 僵尸仍生成在离地 1 格处下坠，且净空检查也查错了位置。
        BlockPos feetPos = spawnPos;              // 僵尸脚部位置 = 地表方块上方 1 格
        BlockPos headPos = feetPos.above();       // 僵尸头部位置（脚部再上 1 格）

        if (!level.getBlockState(feetPos).isAir() || !level.getBlockState(headPos).canBeReplaced()) {
            ModLog.warn("尸潮刷怪失败：target={} 位置={} 生成空间不足（脚部={} 头部={}），放弃本次生成", 
                targetId, spawnPos, level.getBlockState(feetPos), level.getBlockState(headPos));
            return false;
        }

        // 【设计变更】按生物群系选择僵尸类型，并应用原版自然生成逻辑（含困难模式装备）
        // 【v0.2.217】落在水面上/水中的僵尸强制为溺尸（不看生物群系、不看概率、不看 spawnByBiome 开关）；
        // 选型必须放在 findSpawnPos 之后，否则拿不到落点、无法判断是不是水。
        boolean inWater = isWaterSpawn(level, feetPos);
        Mob mob;
        if (inWater) {
            mob = new Drowned(EntityType.DROWNED, level);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(target.blockPosition()), MobSpawnType.NATURAL, null);
        } else if (config.spawnByBiome()) {
            mob = createBiomeZombie(level, target.blockPosition());
            if (mob == null) {
                // 非主世界不生成尸潮
                return false;
            }
        } else {
            mob = new Zombie(EntityType.ZOMBIE, level);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(target.blockPosition()), MobSpawnType.NATURAL, null);
        }

        mob.moveTo(feetPos.getX() + 0.5, feetPos.getY(), feetPos.getZ() + 0.5, 0, 0);

        // 标记该僵尸属于这场尸潮（用于黎明清理与血债结算）
        CompoundTag tag = mob.getPersistentData();
        tag.putUUID(HORDE_TARGET_UUID_KEY, targetId);
        // 【v0.2.146】波次 ID 改为真正的波次序号（每波自增、唯一）。
        // 旧实现写的是 totalCount（本波总数量），不同波可能撞车（都是 20 只），
        // 导致 last_only 无法区分「本波新增」与「上波残留」。
        tag.putInt(HORDE_WAVE_ID_KEY, currentWaveSeqCache.getOrDefault(targetId, 0));
        // 状态：0 = 活跃尸潮中
        tag.putInt(HORDE_STATE_KEY, 0);
        // 【v0.2.90】记录出生点：四散时直接走回这里（不用 Marker 诱饵，性能更好）
        tag.putLong(HORDE_SPAWN_POS_KEY, feetPos.asLong());

        // 注入尸潮僵尸行为：主目标锁定 Goal + 永不消失（破门功能已移除）
        HordeZombieBehavior.apply(mob, targetId, config);

        boolean added = level.addFreshEntity(mob);
        if (!added) {
            ModLog.warn("尸潮刷怪失败：target={} 位置={} addFreshEntity 返回 false，僵尸未加入世界", targetId, spawnPos);
            return false;
        }
        hordeZombieUuids.add(mob.getUUID());
        // 【v0.2.165 修 #322】写入持久化索引：区块卸载后实体读不到 NBT，
        // scatterZombies / 23460 结算靠它拿 targetId（详见 HordeZombieIndexData）。
        com.enik.zombietide.config.HordeZombieIndexData.get(level).put(mob.getUUID(), targetId,
                currentWaveSeqCache.getOrDefault(targetId, 0));

        // 【v0.2.82】出生大叫：50% 概率从僵尸生成位置广播，所有玩家都能听到、可判断方位。
        // 带 3 秒全局冷却：一波几百只时不会刷屏成"整晚都在叫"。
        maybePlaySpawnCall(level, mob, config);

        // 刷怪提醒：记录日志（不再每只僵尸发聊天消息，避免大波次刷屏；波次详情已在 startHorde() 中一次性发送）
        ModLog.debug("尸潮僵尸生成：目标={} 位置={} 维度={} 半径={}", targetId, spawnPos, level.dimension().location(), radius);

        // 【v0.2.218】选点决策明细（仅「日志总开关 + DEBUG」都开时输出，即 ModLog.isDebugEnabled()）：
        // 采样次数、最高分候选坐标与分项（距离分/暗度分/光照值）、是否水面、最终变种
        if (ModLog.isDebugEnabled()) {
            String variant = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
            if (choice.fallback()) {
                ModLog.debug("尸潮选点决策：目标={} 采样={} 最高分候选=无（兜底） 落点={} 光照={} 水面={} 变种={}",
                        targetId, choice.attempts(), spawnPos, choice.light(), inWater ? "是" : "否", variant);
            } else {
                ModLog.debug("尸潮选点决策：目标={} 采样={} 最高分候选={} 落点={} 距离分={} 暗度分={} 光照={} 总分={} 水面={} 变种={}",
                        targetId, choice.attempts(), choice.bestPos(), spawnPos,
                        fmt3(choice.distancePart()), fmt3(choice.darkPart()), choice.light(), fmt3(choice.score()),
                        inWater ? "是" : "否", variant);
            }
        }

        return true;
    }

    /**
     * 【v0.2.82】僵尸出生大叫：50% 概率在生成位置发出，**范围随配置的生成半径**。
     * <p>范围不用音效注册值决定（那是 512 的技术上限），而是服务端按
     * {@code max(playerRadius, villagerRadius)} 逐个玩家过滤——配置改大改小，可听范围跟着变。
     * volume 固定 1.0：远近衰减交给客户端 `sounds.json` 的 `attenuation_distance`（512），
     * 服务端只做半径过滤、不做音量缩放。
     * <p>3 秒全局冷却：避免一波几百只僵尸时每只都叫、把氛围变成噪音。
     */
    private static void maybePlaySpawnCall(ServerLevel level, net.minecraft.world.entity.Mob mob,
                                           ZombietideConfig config) {
        // 【v0.2.202 修 #507】「启用警告」是总开关：关闭后所有警告音效（含出生叫声）都不应播放
        if (!config.warningEnabled()) return;
        // 【v0.2.142】独立开关：出生叫声不再挂在「尸潮背景音乐」下
        if (!config.spawnCallSound()) return;
        long now = level.getGameTime();
        if (now - LAST_SPAWN_CALL_TICK < SPAWN_CALL_COOLDOWN_TICKS) return;
        if (RANDOM.nextFloat() >= SPAWN_CALL_CHANCE) return;
        LAST_SPAWN_CALL_TICK = now;

        // 业务范围 = 当前配置的最大生成半径（随配置变化）
        double radius = Math.max(config.playerRadius(), config.villagerRadius());
        double radiusSq = radius * radius;
        int sent = 0;
        for (ServerPlayer player : level.getPlayers(p -> true)) {
            if (player.distanceToSqr(mob) > radiusSq) continue;   // 超出本次生成半径，不发给该玩家
            // volume 统一 1.0：距离衰减交给引擎（sounds.json 的 attenuation_distance=512 线性衰减），
            // 150 格处约 0.71，清晰可闻；自己再乘一层会双重衰减、边缘听不到。
            com.enik.zombietide.sound.ModSounds.playAtPosition(player,
                    com.enik.zombietide.sound.ModSounds.HORDE_CALL,
                    mob.getX(), mob.getY(), mob.getZ(),
                    net.minecraft.sounds.SoundSource.HOSTILE, 1.0F, 1.0F);
            sent++;
        }
        // 【v0.2.144】降为 debug：冷却 3 秒、一波几十只，info 会持续刷屏
        ModLog.debug("[出生大叫] 僵尸@{} 半径={} 已发给 {} 名玩家", mob.blockPosition(), (int) radius, sent);
    }

    /** 出生大叫触发概率 */
    private static final float SPAWN_CALL_CHANCE = 0.5F;
    /** 出生大叫全局冷却（tick）：3 秒，防止大波次刷屏 */
    private static final int SPAWN_CALL_COOLDOWN_TICKS = 60;
    /** 上次出生大叫的游戏 tick（静态，仅运行时） */
    private static long LAST_SPAWN_CALL_TICK = -1000L;

    /**
     * 黎明收尾：把所有目标的 {@code waveActive} 重置为 false。
     * <p><b>【v0.1.56 起不结算血债</b>——唯一结算点是 23460 起火时刻的
     * {@link #settleDebtAtBurnTime}。旧实现在黎明又算一遍并带「全灭清零」，
     * 而 23460 已把僵尸清完 → 黎明扫到 count=0 会把刚算好的血债清零。
     * <p>【BUG9 修复】不只依赖世界中的 Zombie 实体收集目标：
     * 若某场尸潮的僵尸全被杀死，世界中就找不到对应 Zombie，
     * allHordeTargets 为空 → waveActive 永远卡在 true。因此也遍历在线玩家与村民的附件。
     * <p>【R43-009 high】同游戏日内多次夜→晨跳变：调用方（HordeTimer）用 lastDawnDay 去重，
     * 本方法自身不判重。四散动作由 {@link #scatterZombies} 在 {@code 23460 - despawnSeconds*20} 触发，不在这里做。
     * @param level 服务端世界
     * @param config 配置
     */
    public static void onDawn(ServerLevel level, ZombietideConfig config) {
        // 收集每个目标的存活尸潮僵尸数（仅统计未进入四散的活尸潮僵尸；v0.1.56 起不用于血债结算）
        Map<UUID, Integer> survivorCount = new HashMap<>();
        // 收集所有尸潮目标 UUID：既包括世界中的尸潮僵尸，也包括附件中 waveActive=true 的玩家/村民
        Set<UUID> allHordeTargets = new HashSet<>();

        // 1. 从世界中的尸潮僵尸收集目标（用于 waveActive 重置与幸存者统计）
        // 尸潮实体包括：Zombie、ZombieVillager、Husk、Drowned、Stray（均带有 horde 标记）
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie ||
                  entity instanceof net.minecraft.world.entity.monster.ZombieVillager ||
                  entity instanceof net.minecraft.world.entity.monster.Husk ||
                  entity instanceof net.minecraft.world.entity.monster.Drowned ||
                  entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;

            UUID targetId = tag.getUUID(HORDE_TARGET_UUID_KEY);
            allHordeTargets.add(targetId);

            if (!entity.isAlive()) continue;

            // 已进入四散状态（state==1）的僵尸由 23460 的 settleDebtAtBurnTime 统一清除；
            // 黎明这里只做 waveActive 重置，不做存活统计与血债结算（此处不发送任何消息）
            if (tag.getInt(HORDE_STATE_KEY) == 1) continue;

            survivorCount.merge(targetId, 1, Integer::sum);
        }

        // 2. 【BUG9 修复】遍历所有在线玩家，收集 waveActive=true 的玩家目标
        for (ServerPlayer player : level.getPlayers(p -> true)) {
            if (player.level().dimension() != Level.OVERWORLD) continue;
            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            if (data.waveActive()) {
                allHordeTargets.add(player.getUUID());
            }
        }

        // 3. 【BUG9 修复】遍历所有村民，收集 waveActive=true 的村民目标
        java.util.List<net.minecraft.world.entity.npc.Villager> villagers = new java.util.ArrayList<>();
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (entity instanceof net.minecraft.world.entity.npc.Villager v) {
                villagers.add(v);
            }
        }
        for (net.minecraft.world.entity.npc.Villager villager : villagers) {
            var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
            if (vData.waveActive()) {
                allHordeTargets.add(villager.getUUID());
            }
        }

        // 【v0.1.56】黎明不再累加血债，只重置 waveActive（唯一结算点是 23460）
        // 【当前未使用，保留备查】v0.1.63 议题 #180：此局部变量声明后无读取，保留原行。
        long today = level.getDayTime() / 24000L;
        com.enik.zombietide.config.PlayerDebtData debtData =
                com.enik.zombietide.config.PlayerDebtData.get(level);
        // 村民尸潮：按设计不累加血债，只重置 waveActive 并同步 HUD（血债表里没有村民，isKnown=false）
        // 【v0.2.169 修 #403】复用上面已收集的 villagers 列表建映射，避免 O(村民数 × 实体数)
        Map<UUID, net.minecraft.world.entity.npc.Villager> dawnVillagerMap = new HashMap<>();
        for (var v : villagers) {
            dawnVillagerMap.put(v.getUUID(), v);
        }
        for (UUID targetId : allHordeTargets) {
            if (debtData.isKnown(targetId)) continue;
            // 【v0.2.170 修 #405】改用 findTargetFast：v0.2.169 建了 dawnVillagerMap 却没在这里用，
            // 村民目标仍会走 findTarget 的全实体表兜底，#403 的优化在 onDawn 里等于没生效。
            if (!(findTargetFast(level, targetId, dawnVillagerMap)
                    instanceof net.minecraft.world.entity.npc.Villager villager)) continue;
            int count = survivorCount.getOrDefault(targetId, 0);
            var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
            villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                    new com.enik.zombietide.attachments.VillagerHordeData(
                            vData.modDay(), vData.lastTriggerDay(), vData.waveCount(), false, vData.waveSeq()
                    ));
            ModLog.debug("村民 {} 尸潮结束，存活僵尸 {}，waveActive 已重置为 false", targetId, count);
            // 【BUG3 修复】waveActive 重置后立即同步村民模组天数给附近玩家，HUD 实时反映状态变化
            // 【v0.2.202 修 #510】改用 getPlayers 谓词直接按玩家过滤，不再对每个村民遍历全实体表
            for (ServerPlayer p : level.getPlayers(pl -> pl.distanceToSqr(villager) <= 128.0 * 128.0)) {
                ModMessages.sendVillagerModDay(p, villager.getUUID(),
                        ModMessages.extractVillagerRegistryKey(villager),
                        vData.modDay(),
                        villager.getX(), villager.getY(), villager.getZ(), false,
                        HordeTimer.isHordeDay(villager.getUUID(), vData.modDay(), vData.lastTriggerDay(), config, true, level.getDayTime()),
                        HordeTimer.hordeProgress(villager.getUUID(), vData.modDay(), vData.lastTriggerDay(), config, true, level.getDayTime()),
                        HordeTimer.isHordeDay(villager.getUUID(), vData.modDay(), vData.lastTriggerDay(), config, true));
            }
        }

        // 【v0.1.56】黎明**不再结算血债**。
        // 血债只在 23460 起火时刻由 settleDebtAtBurnTime 结算一次，这里只负责重置 waveActive，
        // 否则尸潮会永远显示「进行中」。旧实现在黎明又算一遍并带「全灭清零」，
        // 会把 23460 刚结算好的血债直接清零。
        for (UUID targetId : allHordeTargets) {
            if (!debtData.isKnown(targetId)) continue;
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(targetId);
            if (player == null) continue;   // 离线玩家：附件读不到，留待下次登录时由对账处理
            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            if (!data.waveActive()) continue;
            player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                    new com.enik.zombietide.attachments.PlayerHordeData(
                            data.modDay(), data.lastTriggerDay(), data.waveCount(), false));
        }

        // 【修复】黎明兜底：调度表是权威数据源，必须无条件把 waveActive 写回 false。
        // 之前只在「实体已消失/跨维度」时重置调度表，已加载村民的调度条目会一直是 true；
        // 区块重新加载时 onEntityJoinLevel 会把 true 再抄回实体附件 → 白天仍显示「尸潮进行中」。
        com.enik.zombietide.config.VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                com.enik.zombietide.config.VillagerScheduleData.FACTORY, com.enik.zombietide.config.VillagerScheduleData.ID);
        for (var entry : schedule.getAllSchedules().entrySet()) {
            com.enik.zombietide.config.VillagerScheduleData.ScheduleEntry sched = entry.getValue();
            if (sched.waveActive()) {
                // 【v0.2.192 修 #408】用 6 参构造显式继承 lastSeenDay / waveSeq：
                // 4 参兼容构造会把 waveSeq 归零（put() 只继承 lastSeenDay，不继承 waveSeq）。
                schedule.put(entry.getKey(), new com.enik.zombietide.config.VillagerScheduleData.ScheduleEntry(
                        sched.modDay(), sched.lastTriggerDay(), sched.waveCount(), false,
                        sched.lastSeenDay(), sched.waveSeq()
                ));
                ModLog.debug("村民 {} 黎明重置调度表 waveActive=false", entry.getKey());
            }
        }

    }

    /**
     * 尸潮僵尸四散（日出前 despawnSeconds 秒开始，精确到 23460 起火时刻一次性清除）。
     * 所有四散僵尸共享同一个截止时间 = 23460，避免每只僵尸各自倒计时导致不同步。
     *
     * @param level  服务端世界
     * @param config 配置
     * @param dayTime 世界时间原始值（**未取模**，方法内部自行 `% 24000`）
     */
    public static void scatterZombies(ServerLevel level, ZombietideConfig config, long dayTime) {
        long dayPhase = dayTime % 24000;
        // 触发时机：日出前 despawnSeconds 秒（23460 刻开始燃烧），窗口延伸到日结束（24000）
        long scatterStartTick = 23460L - config.despawnSeconds() * 20L;
        // 【v0.1.63】「开始四散」日志只在确有新僵尸转入时打一次：
        // scatterZombies 每 20 tick 被 HordeTimer 重扫一次，原先把 INFO 放在方法开头会每秒刷一条。
        // 具体输出移到下方 newlyScattered > 0 分支，通知/音效/waveActive 逻辑一律不动。
        if (dayPhase < scatterStartTick) return;

        // 【停止刷怪】四散开始后不得再生成新批次。scatterZombies 每 20 tick 可重扫一次（v0.1.55 起）
        // （HordeTimer 的 lastScatterTick 20 tick 节流，每轮都会重扫），错过本次快照的僵尸会在四散之后才出现：
        //   1) state=0，不在 scatteringZombies 里 —— 23460 起火时刻不会被清除；
        //   2) 却被 settleDebtAtBurnTime 的存活统计计入血债；
        //   3) 血债只在 23460 结算一次；onDawn 只重置 waveActive，不存在「次日黎明二次结算」；
        //   4) 白天继续锁定追击玩家。
        // 因此这里直接作废所有进行中波次的剩余量。
        if (!activeHordes.isEmpty()) {
            var progressData = com.enik.zombietide.config.HordeProgressData.get(level);
            for (UUID targetId : new java.util.ArrayList<>(activeHordes.keySet())) {
                int left = activeHordes.getOrDefault(targetId, 0);
                if (left > 0) {
                    ModLog.info("尸潮 {} 四散开始，作废剩余 {} 只未生成批次（不再刷出）", targetId, left);
                }
                clearInternalState(level, targetId);
                progressData.remove(targetId);
            }
        }

        // 仅遍历尸潮僵尸 UUID 集合，避免每 tick 全实体扫描（O(P×V) → O(尸潮僵尸数)）
        java.util.List<UUID> toProcess = new java.util.ArrayList<>(hordeZombieUuids);
        // 【v0.2.165 修 #322】并入持久化索引里「内存集合没有」的条目：
        // 服务器重启后未加载区块的僵尸不会被 onEntityJoinLevel 重注册，
        // 只遍历 hordeZombieUuids 会让整波在 scatter 阶段被彻底漏掉。
        var zombieIndexScan = com.enik.zombietide.config.HordeZombieIndexData.get(level);
        for (UUID indexedZombie : zombieIndexScan.snapshot().keySet()) {
            if (!hordeZombieUuids.contains(indexedZombie)) {
                toProcess.add(indexedZombie);
            }
        }
        java.util.Set<UUID> scatterTargets = new java.util.HashSet<>();
        // 记录每个目标进入四散的僵尸数量，用于汇总提醒（避免每只僵尸一条消息刷屏）
        java.util.Map<UUID, Integer> scatterCountByTarget = new java.util.HashMap<>();
        // 本次实际转入四散的僵尸数：为 0 说明全是早已 state==1 的存量，
        // 此时不发通知，否则 20 tick 重扫会反复刷「四散开始」
        int newlyScattered = 0;
        // v0.2.90 起四散改走 NBT 出生点，不再需要 Marker 缓存（旧 markerCache 已删除）
        for (UUID zombieUuid : toProcess) {
            var entity = level.getEntity(zombieUuid);
            // 【v0.2.165 修 #322】区块未加载：旧实现直接 continue，导致该僵尸
            //   ① 不进 scatterTargets → 不 markPending → 23460 完全不结算；
            //   ② 不进 pendingDespawnZombies → 区块加载时也不会被清除；
            //   ③ 以 state=0 活到白天继续追人（daylightBurn=false 时永久存活）。
            // 现在从持久化索引取 targetId，补 markPending 与 23460 清除链路。
            // 注意：这里**不进** pendingDespawnZombies——与已加载僵尸一致，四散期间的
            // 未加载僵尸应活到 23460 并计入血债；只有 23460 清除时仍拿不到实体
            // （区块仍未加载）才交给 pending 集合，在区块加载时清除。
            if (entity == null) {
                var indexedEntry = com.enik.zombietide.config.HordeZombieIndexData.get(level)
                        .get(zombieUuid);
                if (indexedEntry == null) continue;   // 老存档无索引 / 已被移除：退回旧行为
                scatterZombieTarget.put(zombieUuid, indexedEntry.targetId());
                int exactUnloaded = (int) (23460 - dayPhase);
                if (exactUnloaded < 1) exactUnloaded = 1;
                // 【v0.2.168 修 #339/#365】未加载僵尸写不了 NBT state，无法靠 state==1 去重，
                // 20 tick 重扫时每一轮都会被当成「新转入」→ 四散音效反复播放、通知数量虚高。
                // 改用 scatteringZombies 是否已登记来判断「本轮首次」，与已加载僵尸口径一致。
                boolean firstTime = !scatteringZombies.containsKey(zombieUuid);
                scatteringZombies.put(zombieUuid, exactUnloaded);
                if (firstTime) {
                    scatterTargets.add(indexedEntry.targetId());
                    scatterCountByTarget.merge(indexedEntry.targetId(), 1, Integer::sum);
                    newlyScattered++;
                }
                ModLog.debug("尸潮实体 {} 区块未加载，按索引登记待清除（目标={}）", zombieUuid, indexedEntry.targetId());
                continue;
            }
            // 尸潮实体包括：Zombie、ZombieVillager、Husk、Drowned、Stray（均带有 horde 标记）
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie ||
                  entity instanceof net.minecraft.world.entity.monster.ZombieVillager ||
                  entity instanceof net.minecraft.world.entity.monster.Husk ||
                  entity instanceof net.minecraft.world.entity.monster.Drowned ||
                  entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            if (!entity.isAlive()) continue;

            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;

            UUID targetId = tag.getUUID(HORDE_TARGET_UUID_KEY);

            // v0.2.90：四散改走各自出生点（NBT），不再需要 Marker 诱饵。
            // 已经进入四散状态的僵尸：只需跳过「转入四散」的动作（通知/状态/scatteringZombies）。
            // newlyScattered 仍只统计新转入的，防止通知刷屏。
            if (tag.getInt(HORDE_STATE_KEY) == 1) continue;

            scatterTargets.add(targetId);
            scatterCountByTarget.merge(targetId, 1, Integer::sum);
            newlyScattered++;
            if (entity instanceof Mob mob) {
                mob.setTarget(null); // 清空攻击目标，停止攻击
            }
            tag.putInt(HORDE_STATE_KEY, 1); // 标记为四散状态

            // 【v0.2.74】灰烬粒子在这里发：entity 就是"本轮刚转入四散"的实体，
            // 天然不会重复撒到之前轮次已转入的老僵尸。用 instanceof 覆盖
            // Zombie/Husk/Drowned/ZombieVillager/Stray 全部变体（旧的 getType() 精确比较
            // 会漏掉 Husk/Drowned，导致沙漠/沼泽群系灰烬完全不显示）。
            if (config.warningEnabled()) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.ASH,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(), 4, 0.35, 0.5, 0.35, 0.02);
            }

            // 关键修改：四散倒计时精确到 23460（起火时刻），而不是配置的固定秒数
            // 这样所有四散僵尸在同一 tick (23460) 被一次性清除
            int exactDespawnTicks = (int)(23460 - dayPhase);
            if (exactDespawnTicks < 1) exactDespawnTicks = 1;
            scatteringZombies.put(entity.getUUID(), exactDespawnTicks);
            // 【v0.1.63 修复 #179】登记 targetId 旁路索引，并撤销上一轮可能误留的清除标记。
            scatterZombieTarget.put(entity.getUUID(), targetId);
            pendingDespawnZombies.remove(entity.getUUID());

            // 四散导航由 HordeZombieGoal 的 state==1 分支统一驱动（v0.1.54 起）。
            // 这里不再设置导航：盲传 moveTo(x, y, z, speed) 在 createPath 失败时会把 path 置 null，
            // 而 4 倍外推的目标点往往超出寻路范围 → 僵尸「走一段停一下」。

            ModLog.debug("尸潮实体 {} 进入四散状态，目标={} {} 秒后移除", entity.getUUID(), targetId, config.despawnSeconds());
        }

        // 四散开始：将目标标记为待血债结算（在 23460 起火时刻按实时存活数结算）
        com.enik.zombietide.config.PlayerDebtData debtData =
                com.enik.zombietide.config.PlayerDebtData.get(level);
        for (UUID targetId : scatterTargets) {
            if (debtData.isKnown(targetId)) debtData.markPending(targetId);
        }

        // 向目标玩家（或村民周围玩家）发送一条汇总四散提醒，避免每只僵尸一条消息刷屏
        if (newlyScattered > 0) {
            ModLog.info("尸潮僵尸开始四散：日出前 {} 秒，本轮新转入 {} 只",
                    config.despawnSeconds(), newlyScattered);
            notifyScatterTargetsWithCount(level, config, scatterTargets, scatterCountByTarget);

        }

        // 定制音频：四散音效只发给玩家尸潮触发者（村民尸潮不播放）
        // 【v0.2.168 修 #339】加 newlyScattered 守卫：20 tick 重扫时 scatterTargets 可能再次非空
        // （未加载僵尸每轮都会重新登记），无守卫会让同一波反复响四散音效。
        if (newlyScattered > 0 && config.warningEnabled() && config.scatterSound()) {
            for (UUID targetId : scatterTargets) {
                var target = findTarget(level, targetId);
                if (target instanceof ServerPlayer player) {
                    ModSounds.playToPlayer(player, ModSounds.HORDE_SCATTER, SoundSource.HOSTILE, 0.8F, 1.0F);
                }
            }
        }

        // 【t37 修复】四散开始时重置目标 waveActive=false，避免 debug info 始终显示“进行中”。
        // 调用时刻不是固定的 23260：由 HordeTimer 按 `23460 - despawnSeconds*20` 触发（默认 10 秒 → 23260）。
        // 【v0.2.169 修 #403】先建一次村民映射，避免每个 target 都兜底扫全实体表
        Map<UUID, net.minecraft.world.entity.npc.Villager> scatterVillagerMap = buildLoadedVillagerMap(level);
        for (UUID targetId : scatterTargets) {
            var target = findTargetFast(level, targetId, scatterVillagerMap);
            if (target instanceof ServerPlayer player) {
                var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                if (data.waveActive()) {
                    player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                            new com.enik.zombietide.attachments.PlayerHordeData(
                                    data.modDay(), data.lastTriggerDay(), data.waveCount(), false
                            ));
                    ModLog.debug("玩家 {} waveActive 已重置为 false（波次结束·进入四散）", targetId);
                }
            } else if (target instanceof net.minecraft.world.entity.npc.Villager villager) {
                var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
                if (vData.waveActive()) {
                    villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                            new com.enik.zombietide.attachments.VillagerHordeData(
                                    vData.modDay(), vData.lastTriggerDay(), vData.waveCount(), false, vData.waveSeq()
                            ));
                    ModLog.debug("村民 {} waveActive 已重置为 false（波次结束·进入四散）", targetId);
                }
            }
        }

        // 【关键修复】扫描 VillagerScheduleData，无条件把 waveActive 写回 false（权威数据源）。
        // 之前实体存在时只重置附件、不写调度表，导致调度表一直 true；
        // 区块重载时 onEntityJoinLevel 会把 true 抄回附件，白天仍显示「尸潮进行中」。
        VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData.FACTORY, VillagerScheduleData.ID
        );
        for (var entry : schedule.getAllSchedules().entrySet()) {
            UUID villagerUuid = entry.getKey();
            var sched = entry.getValue();
            if (sched.waveActive()) {
                // 1) 权威调度表置 false
                // 【v0.2.192 修 #408】保留 lastSeenDay / waveSeq（见 #408 说明）
                schedule.put(villagerUuid, new com.enik.zombietide.config.VillagerScheduleData.ScheduleEntry(
                        sched.modDay(), sched.lastTriggerDay(), sched.waveCount(), false,
                        sched.lastSeenDay(), sched.waveSeq()
                ));
                // 2) 若实体已加载，同步重置附件（【v0.2.202 修 #510】复用上方已建好的村民映射，避免逐条全实体扫描）
                var villagerEntity = findTargetFast(level, villagerUuid, scatterVillagerMap);
                if (villagerEntity instanceof net.minecraft.world.entity.npc.Villager villager) {
                    var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
                    if (vData.waveActive()) {
                        villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                                new com.enik.zombietide.attachments.VillagerHordeData(
                                        vData.modDay(), vData.lastTriggerDay(), vData.waveCount(), false, vData.waveSeq()
                                ));
                    }
                }
                ModLog.debug("村民 {} 四散阶段重置 waveActive=false（调度表+附件）", villagerUuid);
            }
        }

        // 【v0.2.198 修 #478】玩家侧补无条件兜底（同 forceClearAllHordes 的 #310）：
        // scatterTargets 只在「本轮有僵尸新转入四散」时非空。若玩家在本波触发后、23260 之前
        // 把僵尸全部清光，hordeZombieUuids 与索引都为空 → scatterTargets 为空 →
        // 玩家 waveActive 不会被重置，一直显示「进行中」，并让 HordeOmenScheduler 跳过次日预兆。
        // 村民侧有上面的调度表兜底，玩家侧没有，故在此补扫。
        // 守卫：activeHordes 里还有剩余批次的目标跳过，避免误清手动 /zombietide trigger 刚开出的新波次。
        for (ServerPlayer p : level.getPlayers(x -> true)) {
            if (p.level().dimension() != Level.OVERWORLD) continue;
            if (activeHordes.containsKey(p.getUUID())) continue;
            var pd = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(p);
            if (pd.waveActive()) {
                p.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                        new com.enik.zombietide.attachments.PlayerHordeData(
                                pd.modDay(), pd.lastTriggerDay(), pd.waveCount(), false));
                ModLog.debug("玩家 {} waveActive 已重置为 false（波次结束·进入四散，僵尸全灭兜底）", p.getUUID());
            }
        }
    }

    /**
     * 取目标当前的波次序号。
     * <p>【v0.2.164 修 #325】它**不是**未使用参数：{@code last_only} 血债模式正是靠它
     * 调用 {@code countHordeZombiesByTargetAndWave} 只统计本波新增僵尸；
     * 传 0 或传错波次会让该模式的结算恒为 0。{@code cumulative} / {@code none} 不使用。
     * <p>调用点：{@code settleDebtAtBurnTime}、{@code forceClearAllHordes}
     * （均经 {@link #waveSeqOf} 优先读 {@code PlayerDebtData}，读不到才回退到这里）。
     * <p>玩家读 attachment，村民读调度表（权威源）；离线/未加载返回 0。
     */
    private static int currentWaveSeq(ServerLevel level, UUID targetId) {
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(targetId);
        if (p != null) {
            return com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(p).waveSeq();
        }
        VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData.FACTORY, VillagerScheduleData.ID);
        var sched = schedule.getScheduleOrNull(targetId);
        return sched == null ? 0 : sched.waveSeq();
    }

    /**
     * 【v0.2.147】取「本波序号」，供血债结算与僵尸 NBT 写入共用。
     * <p>优先读 {@code PlayerDebtData}（SavedData，**玩家离线也能读**）——触发时由
     * {@code HordeTimer} / {@code /zombietide trigger} 写入；读不到时回退
     * {@link #currentWaveSeq}（村民走调度表、老存档无记录）。
     */
    private static int waveSeqOf(ServerLevel level, UUID targetId) {
        int fromDebt = com.enik.zombietide.config.PlayerDebtData.get(level).getWaveSeq(targetId);
        return fromDebt > 0 ? fromDebt : currentWaveSeq(level, targetId);
    }

    /**
     * 按存活数结算单个目标的血债（起火结算与时间跳变强制清除共用同一套规则）。
     *
     * @param survivors 当前存活的尸潮僵尸数
     * @param waveSeq   本波波次序号（由 {@link #waveSeqOf} 提供，来源是 {@code PlayerDebtData.settledWave}）。
     *                  **{@code last_only} 模式下它是关键输入**——用于
     *                  {@link #countHordeZombiesByTargetAndWave} 过滤「本波新增」的残留；
     *                  {@code cumulative} / {@code none} 模式不使用。传错（如 0）会让
     *                  {@code last_only} 统计不到本波僵尸、血债恒为 0。
     * @return 结算后的血债值；{@code null} 表示跳过（目标未在血债表注册）
     */
    private static Integer settleDebtForTarget(ServerLevel level, ZombietideConfig config,
                                               com.enik.zombietide.config.PlayerDebtData debtData,
                                               UUID targetId, int survivors, int waveSeq, int unloadedFresh) {
        if (!debtData.isKnown(targetId)) return null;
        // v0.1.56：不再做「同一波已结算」跳过——结算点只剩 23460（与跳天强制清除）两处，
        // 且跳天路径会 clearPending，23460 的 drainPending 拿不到它，本身不会重复。

        String debtMode = config.debtMode();
        // 【v0.2.152】触发时（自然/手动）血债都已兑现并清零，结算只看场上残留，
        // 不再需要 keepOldDebt 参数（v0.2.150 的 max(旧债) 场景已不存在）。
        int newDebt;
        if ("last_only".equals(debtMode)) {
            // 只记「本波新增」的残留：按 waveSeq 过滤，排除上波血债加成过来的僵尸。
            // 波次号来自 PlayerDebtData（离线可读）；从未触发（<=0）时本波本就没有僵尸。
            // 【v0.2.166】unloadedFresh = 索引里「未加载且属本波」的数量（见 countUnloadedIndexedFor），
            // 否则 last_only 模式下未加载区块的僵尸会被漏算、血债直接归零（#322 漏修）。
            int fresh = waveSeq > 0
                    ? countHordeZombiesByTargetAndWave(level, targetId, waveSeq) + unloadedFresh
                    : 0;
            newDebt = fresh;
        } else if ("none".equals(debtMode)) {
            newDebt = 0;
        } else {
            // cumulative = 场上残留总量
            newDebt = survivors;
        }
        newDebt = Math.min(config.debtCap(), newDebt);
        if (survivors == 0) newDebt = 0; // 全灭清零
        debtData.setDebt(targetId, newDebt);
        return newDebt;
    }

    /** 起火时刻血债结算（dayPhase >= 23460，僵尸开始着火，按实时存活数结算血债） */
    public static void settleDebtAtBurnTime(ServerLevel level, ZombietideConfig config) {
        // 【当前未使用，保留备查】v0.1.63 议题 #180：此局部变量声明后无读取，保留原行。
        long today = level.getDayTime() / 24000L;
        com.enik.zombietide.config.PlayerDebtData debtData =
                com.enik.zombietide.config.PlayerDebtData.get(level);
        java.util.List<UUID> toSettle = debtData.drainPending();

        for (UUID targetId : toSettle) {
            // 血债只记玩家：离线玩家实体为 null，无法再用 instanceof 判断，改以「是否注册过」为准
            if (!debtData.isKnown(targetId)) continue;

            int waveSeq = waveSeqOf(level, targetId);
            // 【v0.2.165 修 #322】补计「索引里还有、但区块未加载」的僵尸：
            // 死亡/转化会从索引移除，所以留在索引里的未加载僵尸等价于仍存活
            // （僵尸只有区块加载时才会被玩家杀死）。已加载的由 countHordeZombiesByTarget 统计，不重复。
            // 【v0.2.166】unloadedFresh = 其中属于本波（waveSeq 匹配）的数量，供 last_only 使用。
            int unloaded = countUnloadedIndexedFor(level, targetId, 0);
            int unloadedFresh = waveSeq > 0 ? countUnloadedIndexedFor(level, targetId, waveSeq) : 0;
            int survivorCount = countHordeZombiesByTarget(level, targetId) + unloaded;
            if (unloaded > 0) {
                ModLog.debug("血债结算：目标 {} 有 {} 只僵尸所在区块未加载，按存活计入", targetId, unloaded);
            }
            String debtMode = config.debtMode();
            // 统一走 settleDebtForTarget：
            // cumulative / none 不按波去重；last_only 用 waveSeq 只统计本波新增（v0.2.152 起）
            Integer settled = settleDebtForTarget(level, config, debtData, targetId, survivorCount,
                    waveSeq, unloadedFresh);
            if (settled == null) continue;
            int newDebt = settled;

            ServerPlayer player = level.getServer().getPlayerList().getPlayer(targetId);
            if (player == null) {
                ModLog.info("玩家 {} 离线，起火时刻血债已写入世界数据：幸存 {}，当前血债 {}（模式：{}）",
                        targetId, survivorCount, newDebt, debtMode);
                continue;
            }

            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                    new com.enik.zombietide.attachments.PlayerHordeData(
                            data.modDay(), data.lastTriggerDay(), data.waveCount(), false));
            ModLog.info("玩家 {} 起火时刻血债结算：幸存 {}，当前血债 {}（模式：{}）",
                    player.getScoreboardName(), survivorCount, newDebt, debtMode);

            // 血债结算聊天提示（发给全服非生存/非冒险模式玩家）
            net.minecraft.network.chat.Component debtMsg = net.minecraft.network.chat.Component.literal("[尸潮] 血债结算：")
                    .append(net.minecraft.network.chat.Component.literal(player.getScoreboardName())
                            .withStyle(net.minecraft.ChatFormatting.YELLOW))
                    .append(net.minecraft.network.chat.Component.literal(" 幸存僵尸 "))
                    .append(net.minecraft.network.chat.Component.literal(String.valueOf(survivorCount))
                            .withStyle(survivorCount > 0 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GREEN))
                    .append(net.minecraft.network.chat.Component.literal(" 只，血债 +" + newDebt)
                            .withStyle(net.minecraft.ChatFormatting.RED));
            for (ServerPlayer p : level.getPlayers(pl -> pl.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
                    && pl.gameMode.getGameModeForPlayer() != GameType.ADVENTURE)) {
                p.sendSystemMessage(debtMsg);
            }
            // 【v0.2.145】当事人本人补一条个人提示：
            // 上面的广播只覆盖创造/旁观，生存/冒险玩家（真正欠债的人）收不到。
            GameType ownMode = player.gameMode.getGameModeForPlayer();
            if (ownMode == GameType.SURVIVAL || ownMode == GameType.ADVENTURE) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[尸潮] 本波结束：幸存 ")
                        .append(net.minecraft.network.chat.Component.literal(String.valueOf(survivorCount))
                                .withStyle(survivorCount > 0 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GREEN))
                        .append(net.minecraft.network.chat.Component.literal(" 只，当前血债 "))
                        .append(net.minecraft.network.chat.Component.literal(String.valueOf(newDebt))
                                .withStyle(net.minecraft.ChatFormatting.RED)));
            }
        }

        // 【关键修复】在 23460 起火时刻一次性清除所有四散僵尸
        // 这样所有四散僵尸刚好跑 despawnSeconds 秒，到 23460 同步消失
        if (!scatteringZombies.isEmpty()) {
            java.util.Set<UUID> clearedTargets = new java.util.HashSet<>();
            // 【v0.1.63 修复 #179】用 keySet 快照遍历：与 scatterZombies 里 toProcess 的快照写法一致，
            // 避免遍历中修改 scatteringZombies / hordeZombieUuids 带来的并发迭代问题。
            java.util.List<UUID> toClear = new java.util.ArrayList<>(scatteringZombies.keySet());
            for (UUID zombieUuid : toClear) {
                // 先用旁路索引补 targetId：即使整波都在未加载区块，三个收尾动作也不会全漏。
                UUID indexedTarget = scatterZombieTarget.get(zombieUuid);
                if (indexedTarget != null) clearedTargets.add(indexedTarget);

                var entity = level.getEntity(zombieUuid);
                if (entity != null && (entity instanceof Zombie ||
                        entity instanceof ZombieVillager ||
                        entity instanceof Husk ||
                        entity instanceof Drowned ||
                        entity instanceof Stray)) {
                    CompoundTag tag = entity.getPersistentData();
                    if (tag.hasUUID(HORDE_TARGET_UUID_KEY)) {
                        clearedTargets.add(tag.getUUID(HORDE_TARGET_UUID_KEY));
                    }
                    entity.discard();
                    ModLog.debug("四散僵尸 {} 23460 起火时刻同步清除", zombieUuid);
                } else {
                    // 【#179】区块未加载：服务端拿不到实体对象，既不能 discard 也不能写 NBT。
                    // 交给 pending 集合托管，待区块加载时立即清除；这里仍按原行为移出 hordeZombieUuids，
                    // 不给其它统计方法留下游离条目。
                    pendingDespawnZombies.add(zombieUuid);
                }
                hordeZombieUuids.remove(zombieUuid);
                scatterZombieTarget.remove(zombieUuid);
                // 【v0.2.165 修 #322】索引同步清理，避免「未加载=存活」把已清除的算进去
                com.enik.zombietide.config.HordeZombieIndexData.get(level).remove(zombieUuid);
            }
            scatteringZombies.clear();

            // 清除完成后重置对应目标的 waveActive，并移除对应的四散锚点（时机/参数/顺序不变）
            for (UUID targetId : clearedTargets) {
                if (level != null) com.enik.zombietide.config.PlayerDebtData.get(level).clearPending(targetId);
                resetTargetWaveActive(level, targetId);
            }
        }
    }

    /**
     * 【v0.2.146】只统计「指定目标 + 指定波次」的存活尸潮僵尸数。
     * <p>用于 {@code last_only} 模式：只记本波新增的残留，不含上波血债加成过来的僵尸。
     */
    private static int countHordeZombiesByTargetAndWave(ServerLevel level, UUID targetId, int waveSeq) {
        int count = 0;
        for (UUID zombieUuid : hordeZombieUuids) {
            var entity = level.getEntity(zombieUuid);
            if (!(entity instanceof Zombie ||
                  entity instanceof ZombieVillager ||
                  entity instanceof Husk ||
                  entity instanceof Drowned ||
                  entity instanceof Stray)) continue;
            if (!entity.isAlive()) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            if (!tag.getUUID(HORDE_TARGET_UUID_KEY).equals(targetId)) continue;
            if (tag.getInt(HORDE_WAVE_ID_KEY) != waveSeq) continue;
            count++;
        }
        return count;
    }

    /**
     * 【v0.2.165 修 #322】统计「索引中存在但实体当前未加载」的僵尸数。
     * <p>死亡 / 转化 / 清除都会从索引移除，所以留在索引里的未加载条目等价于仍存活。
     * <p>已加载的实体不计入（由 {@link #countHordeZombiesByTarget} 统计），避免重复计数。
     *
     * @param waveSeq 0 = 不过滤（cumulative 用总数）；&gt;0 = 只统计该波次的（last_only 用）
     */
    private static int countUnloadedIndexedFor(ServerLevel level, UUID targetId, int waveSeq) {
        int n = 0;
        for (var e : com.enik.zombietide.config.HordeZombieIndexData.get(level).snapshot().entrySet()) {
            if (!targetId.equals(e.getValue().targetId())) continue;
            if (waveSeq > 0 && e.getValue().waveSeq() != waveSeq) continue;
            if (level.getEntity(e.getKey()) == null) n++;
        }
        return n;
    }

    private static int countHordeZombiesByTarget(ServerLevel level, UUID targetId) {
        int count = 0;
        for (UUID zombieUuid : hordeZombieUuids) {
            var entity = level.getEntity(zombieUuid);
            if (!(entity instanceof Zombie ||
                  entity instanceof ZombieVillager ||
                  entity instanceof Husk ||
                  entity instanceof Drowned ||
                  entity instanceof Stray)) continue;
            if (!entity.isAlive()) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            if (tag.getUUID(HORDE_TARGET_UUID_KEY).equals(targetId)) {
                // 起火时刻血债结算：四散状态的僵尸即为幸存者，全部计入
                count++;
            }
        }
        return count;
    }

    /**
     * 强制清除所有尸潮僵尸（用于 `/time set` 跳到白天等时间跳变场景）。
     *
     * <p><b>语义 = 「提前结算这一夜」</b>：先按当前存活数结算血债（规则同 {@code settleDebtAtBurnTime}），
     * 再 {@code discard()} 全部尸潮僵尸并重置波次状态。未生成的剩余批次直接作废、不计入血债。
     *
     * <p><b>历史</b>（v0.1.50 修正）：本方法原名 {@code forceScatterAll}，会把僵尸标记为四散
     * （{@code state=1}）并往 {@code scatteringZombies} 写入「距下一个 23460 还有多少 tick」的倒计时。
     * 但该倒计时<b>从未被消费</b>（{@code update()} 的倒计时块是空块），真正清除只靠
     * {@code settleDebtAtBurnTime} 在 {@code curPhase >= 23460} 时执行。结果是：跳到白天后僵尸
     * 要等约 19 分钟才消失（期间继续游荡），而血债在跳变瞬间已清零、19 分钟后又被
     * {@code markPending -> drainPending} 二次结算。改为直接清除后语义自洽。
     */
    public static void forceClearAllHordes(ServerLevel level, ZombietideConfig config) {
        // 【当前未使用，保留备查】v0.1.63 议题 #180：此局部变量声明后无读取，保留原行。
        long today = level.getDayTime() / 24000L;
        com.enik.zombietide.config.PlayerDebtData debtData =
                com.enik.zombietide.config.PlayerDebtData.get(level);
        com.enik.zombietide.config.HordeProgressData progressData =
                com.enik.zombietide.config.HordeProgressData.get(level);

        // 第一遍扫描：统计每个目标的存活数并收集实体（先不 discard——结算要用存活数）
        java.util.Map<UUID, Integer> survivorsByTarget = new java.util.HashMap<>();
        java.util.List<net.minecraft.world.entity.Entity> toDiscard = new java.util.ArrayList<>();
        for (net.minecraft.world.entity.Entity entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            // instanceof Zombie 已覆盖 ZombieVillager / Husk / Drowned（均为其子类）；
            // Stray 不是 Zombie 子类，必须单独列出（防御性保留：当前 createBiomeZombie 不生成 Stray）。
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie
                    || entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            // 【v0.2.162 修 #309】只统计**活着**的：死亡动画中的僵尸（health<=0 但尚未移除，
            // 约 20 tick）会被 getEntities 扫到，若计入幸存者，跳变结算的血债会比 23460 结算虚高
            // （后者在 countHordeZombiesByTarget* 里已过滤 isAlive）。死亡中的实体也不 discard，
            // 让动画自然播完。
            if (!entity.isAlive()) continue;
            survivorsByTarget.merge(tag.getUUID(HORDE_TARGET_UUID_KEY), 1, Integer::sum);
            toDiscard.add(entity);
        }

        // 【v0.2.165 修 #322】补计「索引里有、实体未加载」的僵尸：它们仍存活，必须计入血债；
        // 但无法 discard，只能交给 pendingDespawnZombies，待区块加载时由 onEntityJoinLevel 清除。
        // 【v0.2.166】同时按波次记 unloadedFreshByTarget，供 last_only 结算使用。
        java.util.List<UUID> unloadedToDespawn = new java.util.ArrayList<>();
        java.util.Map<UUID, Integer> unloadedFreshByTarget = new java.util.HashMap<>();
        var zombieIndexClear = com.enik.zombietide.config.HordeZombieIndexData.get(level);
        for (var idx : zombieIndexClear.snapshot().entrySet()) {
            if (level.getEntity(idx.getKey()) != null) continue;   // 已加载的已在上面统计
            UUID idxTarget = idx.getValue().targetId();
            survivorsByTarget.merge(idxTarget, 1, Integer::sum);
            unloadedToDespawn.add(idx.getKey());
            int idxWave = waveSeqOf(level, idxTarget);
            if (idxWave > 0 && idx.getValue().waveSeq() == idxWave) {
                unloadedFreshByTarget.merge(idxTarget, 1, Integer::sum);
            }
        }

        // 提前结算：跳天等于把 23460 的起火结算「提前」，按当前存活数算血债。
        // 未生成的剩余批次不计入——它们从未出现在世界里。
        java.util.Map<UUID, Integer> settledDebt = new java.util.HashMap<>();
        for (var e : survivorsByTarget.entrySet()) {
            UUID targetId = e.getKey();
            int survivors = e.getValue();
            Integer newDebt = settleDebtForTarget(level, config, debtData, targetId, survivors,
                    waveSeqOf(level, targetId), unloadedFreshByTarget.getOrDefault(targetId, 0));
            if (newDebt != null) {
                settledDebt.put(targetId, newDebt);
                ModLog.info("时间跳变提前结算：目标 {} 幸存 {} 只 → 血债 {}（模式：{}）",
                        targetId, survivors, newDebt, config.debtMode());
            }
        }

        // 结算完成后清除僵尸
        for (net.minecraft.world.entity.Entity e : toDiscard) {
            e.discard();
        }
        hordeZombieUuids.clear();
        scatteringZombies.clear();
        // 【v0.1.63 #179】时间跳变强清后同样要清掉 pending 与旁路索引，
        // 否则残留的索引会让下一次 23460 补出不该有的 clearedTargets。
        pendingDespawnZombies.clear();
        scatterZombieTarget.clear();
        // 【v0.2.165 修 #322】未加载区块的僵尸无法 discard：重新登记到 pending，区块加载时清除
        pendingDespawnZombies.addAll(unloadedToDespawn);
        // 强清后索引必须一起清：其余僵尸都已被 discard，留着只会虚高血债
        com.enik.zombietide.config.HordeZombieIndexData.get(level).clearAll();

        java.util.Set<UUID> targets = new java.util.HashSet<>(survivorsByTarget.keySet());
        // 还要处理「已触发但尚未生成完」的目标（剩余批次直接作废）
        targets.addAll(activeHordes.keySet());
        // 【v0.2.162 修 #310】补扫在线玩家的 waveActive：
        // 「本波已刷完（activeHordes 空）+ 僵尸全灭（世界里没有带标记的实体）」的波次
        // 不会出现在上面两个来源里，targets 为空 → 玩家的 waveActive 卡在 true，
        // 一直显示「进行中」，并让 HordeOmenScheduler 跳过次日黄昏的预兆（雾色/drone 铺垫全缺失），
        // 直到下一次黎明兜底才恢复。村民侧末尾有调度表兜底，玩家侧没有，故在此补扫。
        for (ServerPlayer p : level.getPlayers(x -> true)) {
            if (p.level().dimension() != Level.OVERWORLD) continue;
            if (com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(p).waveActive()) {
                targets.add(p.getUUID());
            }
        }
        int cleared = toDiscard.size();

        for (UUID targetId : targets) {
            var target = findTarget(level, targetId);
            if (target instanceof ServerPlayer player) {
                var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                if (data.waveActive()) {
                    // 【v0.2.140】跳变清场 = 这天的尸潮已处理完，lastTriggerDay 记为清场当天，
                    // 让「下一次尸潮」顺延一个周期，DAY X 进度从清场时刻重新起算。
                    // 旧写法写 -1（从未触发）会让 hordeProgress 的 overdue=true，
                    // nextHordeDay 钳到当天 → 跳变后进度必为 1.0 → DAY X 一直全红。
                    // 边界：modDay=0（/time set day）时改回 -1，避免 lastTriggerDay==modDay
                    // 让 isHordeDay 一直返回 true。
                    int clearedDay = data.modDay() > 0 ? data.modDay() : -1;
                    player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                            new com.enik.zombietide.attachments.PlayerHordeData(
                                    data.modDay(), clearedDay, data.waveCount(), false));
                }
            } else if (target instanceof net.minecraft.world.entity.npc.Villager villager) {
                var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
                if (vData.waveActive()) {
                    // 【v0.2.140】与玩家侧一致：跳变清场记为当天已处理，顺延下一周期
                    int clearedVDay = vData.modDay() > 0 ? vData.modDay() : -1;
                    villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                            new com.enik.zombietide.attachments.VillagerHordeData(
                                    vData.modDay(), clearedVDay, vData.waveCount(), false, vData.waveSeq()));
                }
            }
            // 血债已在上方「提前结算」里处理；这里只负责取消待结算标记，
            // 否则下一个 23460 的 drainPending 会按存活数再结算一次（血债"反弹"）
            if (debtData.isKnown(targetId)) {
                debtData.clearPending(targetId);
            }
            activeHordes.remove(targetId);
            batchTimer.remove(targetId);
            villagerHordeRadii.remove(targetId);
            progressData.remove(targetId);

            // 【v0.2.144】跳变结算通知：改为全服非生存/非冒险玩家，并补上触发者名称与可点击 UUID
            Integer settled = settledDebt.get(targetId);
            int survivors = survivorsByTarget.getOrDefault(targetId, 0);
            net.minecraft.network.chat.Component targetPart;
            if (target instanceof ServerPlayer sp) {
                targetPart = net.minecraft.network.chat.Component.literal("目标 ")
                        .append(net.minecraft.network.chat.Component.literal(sp.getScoreboardName())
                                .withStyle(net.minecraft.ChatFormatting.YELLOW))
                        .append(net.minecraft.network.chat.Component.literal(" (UUID=")
                                .withStyle(net.minecraft.ChatFormatting.GRAY))
                        .append(com.enik.zombietide.server.ZombietideCommands.clickableUUID(targetId))
                        .append(net.minecraft.network.chat.Component.literal(")")
                                .withStyle(net.minecraft.ChatFormatting.GRAY));
            } else {
                targetPart = net.minecraft.network.chat.Component.literal("目标 " + targetId)
                        .withStyle(net.minecraft.ChatFormatting.GRAY);
            }
            net.minecraft.network.chat.Component jumpMsg = net.minecraft.network.chat.Component
                    .literal("[尸潮] 时间跳变，本波提前结算：")
                    .append(targetPart)
                    .append(net.minecraft.network.chat.Component.literal(settled != null
                            ? " 幸存 " + survivors + " 只计入血债，当前血债 " + settled
                            : " 本波尸潮已结束"));
            for (ServerPlayer p : level.getPlayers(pl -> pl.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
                    && pl.gameMode.getGameModeForPlayer() != GameType.ADVENTURE)) {
                p.sendSystemMessage(jumpMsg);
            }
            // 【v0.2.145】当事人本人补一条个人提示（生存/冒险玩家看不到上面的广播）
            if (target instanceof ServerPlayer sp) {
                GameType ownMode = sp.gameMode.getGameModeForPlayer();
                if (ownMode == GameType.SURVIVAL || ownMode == GameType.ADVENTURE) {
                    sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("[尸潮] 时间跳变，本波提前结束：幸存 ")
                            .append(net.minecraft.network.chat.Component.literal(String.valueOf(survivors))
                                    .withStyle(survivors > 0 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GREEN))
                            .append(net.minecraft.network.chat.Component.literal(settled != null
                                    ? " 只，当前血债 " + settled
                                    : " 只，血债未变")));
                }
            }
        }

        // 调度表 waveActive 无条件写回 false（权威数据源，避免区块重载把 true 抄回附件）
        VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData.FACTORY, VillagerScheduleData.ID);
        // 【v0.2.202 修 #510】循环外只建一次已加载村民映射，避免每个村民都做一次全实体表扫描
        Map<UUID, net.minecraft.world.entity.npc.Villager> forceClearVillagerMap = buildLoadedVillagerMap(level);
        for (var entry : schedule.getAllSchedules().entrySet()) {
            UUID villagerUuid = entry.getKey();
            var sched = entry.getValue();

            // 【v0.2.149 修 #283】与玩家侧统一：本次清除涉及的目标记为**清场当天**。
            // 旧写法写 -1（从未触发），会让 checkVillagerHordes 的去重守卫
            // `lastTriggerDay == modDay && waveCount > 0` 失效 → 同一天黄昏村民尸潮再次触发。
            // 不会恒红：hordeProgress 开头有 `lastTriggerDay == modDay → return 0.0F` 早退（v0.2.140）。
            // 其他村民保持原值——否则 modDay 跳大后 `modDay + 1 >= need` 会让它们
            // 全部立刻满足触发条件，下一 tick 批量触发（正是 v0.1.50 修过的刷屏问题）。
            // 【v0.2.168 修 #398】补上玩家侧同款的 modDay==0 边界（#283 建议里的 `> 0 ? … : -1`）：
            // modDay=0（/time set 0 或新世界第一天）时写 0 会让 lastTriggerDay == modDay，
            // isHordeDay 恒真且去重守卫失效 → 当天黄昏村民尸潮无法再触发。
            int newLastTrigger = targets.contains(villagerUuid)
                    ? (sched.modDay() > 0 ? sched.modDay() : -1)
                    : sched.lastTriggerDay();
            boolean needReset = sched.waveActive() || newLastTrigger != sched.lastTriggerDay();
            if (!needReset) continue;

            // 【v0.2.192 修 #408】保留 lastSeenDay / waveSeq（见 #408 说明）
            schedule.put(villagerUuid, new com.enik.zombietide.config.VillagerScheduleData.ScheduleEntry(
                    sched.modDay(), newLastTrigger, sched.waveCount(), false,
                    sched.lastSeenDay(), sched.waveSeq()));
            var villagerEntity = findTargetFast(level, villagerUuid, forceClearVillagerMap);
            if (villagerEntity instanceof net.minecraft.world.entity.npc.Villager villager) {
                var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
                villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                        new com.enik.zombietide.attachments.VillagerHordeData(
                                vData.modDay(), newLastTrigger, vData.waveCount(), false, vData.waveSeq()));
            }
        }

        ModLog.info("强制清除 {} 只尸潮僵尸（时间跳变至白天），{} 个目标已重置，{} 个目标完成提前结算",
                cleared, targets.size(), settledDebt.size());
    }

    /**
     * 发送四散通知给目标玩家/村民周围玩家（带僵尸计数）
     * scatterZombies 调用此方法，传入真实散入四散的僵尸计数
     */
    private static void notifyScatterTargetsWithCount(ServerLevel level, ZombietideConfig config,
                                                      java.util.Set<UUID> scatterTargets,
                                                      java.util.Map<UUID, Integer> scatterCountByTarget) {
        // 构建通用消息体（每个目标不同的部分：目标UUID、类型、数量）
        for (UUID targetId : scatterTargets) {
            int scatterCount = scatterCountByTarget.getOrDefault(targetId, 1);
            var targetEntity = findTarget(level, targetId);
            if (targetEntity == null) continue;

            boolean isVillagerTarget = targetEntity instanceof net.minecraft.world.entity.npc.Villager;
            net.minecraft.network.chat.Component scatterUuid = net.minecraft.network.chat.Component.literal(targetId.toString())
                    .withStyle(net.minecraft.network.chat.Style.EMPTY
                            .withColor(net.minecraft.ChatFormatting.AQUA)
                            .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                    net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND, targetId.toString()))
                            .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                                    net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                                    net.minecraft.network.chat.Component.literal("点击填入 UUID"))));
            net.minecraft.network.chat.Component scatterMsg = net.minecraft.network.chat.Component.literal("[尸潮] 黎明四散！")
                    .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED))
                    .append(net.minecraft.network.chat.Component.literal(" 目标="))
                    .append(scatterUuid)
                    .append(net.minecraft.network.chat.Component.literal(" 类型=")
                            .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)))
                    .append(net.minecraft.network.chat.Component.literal(isVillagerTarget ? "村民" : "玩家")
                            .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(isVillagerTarget ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.YELLOW)))
                    .append(net.minecraft.network.chat.Component.literal(" 僵尸共 " + scatterCount + " 只")
                            .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(net.minecraft.ChatFormatting.RED)));

            // 【需求变更】发送给全服非生存/非冒险模式玩家（创造、旁观等）
            for (ServerPlayer p : level.getPlayers(p2 -> p2.gameMode.getGameModeForPlayer() != GameType.SURVIVAL && p2.gameMode.getGameModeForPlayer() != GameType.ADVENTURE)) {
                p.sendSystemMessage(scatterMsg);
            }
        }
    }

    /**
     * 【当前无调用点，保留备查】跳变跨过黄昏时发送清晨提醒（针对下一个模组天数）。
     * 当从黄昏前（&lt;12000）跳到黄昏后（&gt;14000）时调用。
     */
    public static void checkNightBeforeWarningForNextModDay(ServerLevel level, ZombietideConfig config) {
        // 检查玩家：下一个模组天数（modDay+1）是否为尸潮日
        if (config.playerHordeEnabled() && config.playerIntervalDays() > 0) {
            for (ServerPlayer player : level.getPlayers(p -> true)) {
                if (player.level().dimension() != Level.OVERWORLD) continue;

                var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                int modDay = data.modDay();
                int nextModDay = modDay + 1;
                // 【修复 off-by-one】与触发判定保持一致：尸潮日为 nextModDay % interval == interval - 1
                if (nextModDay > 0 && nextModDay % config.playerIntervalDays() == config.playerIntervalDays() - 1 && nextModDay != data.lastTriggerDay()) {
                    // 防重复：同一个模组天数只警告一次
                    Integer warned = warnedNightBefore.get(player.getUUID());
                    if (warned != null && warned == modDay) continue;
                    warnedNightBefore.put(player.getUUID(), modDay);
                    // 下一个模组天数是尸潮日，发送清晨提醒（跨天跳变场景）
                    HordeWarning.warnMorningHorde(level, player, config, nextModDay);
                }
            }
        }

        // 村民尸潮清晨提醒已弃用
    }

    /**
     * 【R43-011】missedDusk 补偿前发送清晨提醒（玩家）
     */
    public static void sendMorningWarning(ServerLevel level, ServerPlayer player, ZombietideConfig config) {
        var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
        int modDay = data.modDay();
        
        // 防重复：同一个模组天数只提醒一次
        Integer warned = warnedNightBefore.get(player.getUUID());
        if (warned != null && warned == modDay) return;
        warnedNightBefore.put(player.getUUID(), modDay);
        
        HordeWarning.warnMorningHorde(level, player, config, modDay);
    }

    

    /**
     * 【当前无调用点，保留备查】黄昏时段（12000-14000）的提醒检测。
     *
     * <p><b>实际行为与旧注释不符</b>：判断的是<b>今天</b>（{@code data.modDay()}）是否为尸潮日，
     * 不是"明天"；命中后调用 {@code HordeWarning.warnMorningHorde}，即文案与音效都是<b>清晨提醒</b>语义。
     * 方法名与历史注释来自早期设计，重构后未同步；若要重新启用，请先确认想要的语义再改。
     *
     * @param level 服务端世界
     * @param config 配置
     */
    public static void checkNightBeforeWarning(ServerLevel level, ZombietideConfig config) {
        long dayTime = level.getDayTime() % 24000;
        // 黄昏时段：12000-14000（精确一次，防止每 tick 重复）
        if (dayTime < 12000 || dayTime > 14000) return;

        int tickDay = (int)(level.getDayTime() / 24000);

        // 检查玩家：今天（模组天数）是否为尸潮日
        if (config.playerHordeEnabled() && config.playerIntervalDays() > 0) {
            for (ServerPlayer player : level.getPlayers(p -> true)) {
                // 只在主世界
                if (player.level().dimension() != Level.OVERWORLD) continue;

                var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                int modDay = data.modDay();
                // 与触发判定保持一致，支持固定/随机间隔
                if (!HordeTimer.isHordeDay(player.getUUID(), modDay, data.lastTriggerDay(), config, false)) continue;
                if (modDay == data.lastTriggerDay()) continue;

                // 今天是尸潮日，发送清晨提醒
                HordeWarning.warnMorningHorde(level, player, config, modDay);
            }
        }

        // 村民尸潮清晨提醒已弃用
    }

    /** 清晨警告检测：黎明后（0-1000）检查今天是否为尸潮日；发送聊天提醒 + morning_warning 音效（无大标题） */
    public static void checkMorningWarning(ServerLevel level, ZombietideConfig config) {
        if (!config.warningEnabled()) return;

        // 检查玩家：今天是否为尸潮日
        if (config.playerHordeEnabled() && config.playerIntervalDays() > 0) {
            for (ServerPlayer player : level.getPlayers(p -> true)) {
                if (player.level().dimension() != Level.OVERWORLD) continue;

                var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                int modDay = data.modDay();
                // 与触发判定（HordeTimer.isHordeDay）保持一致，同时支持固定/随机间隔
                if (!HordeTimer.isHordeDay(player.getUUID(), modDay, data.lastTriggerDay(), config, false)) continue;
                if (modDay == data.lastTriggerDay()) continue;

                // 记录已提醒，避免 missedDusk 补偿链（sendMorningWarning）对同一天重复提醒（Issue #43）
                warnedNightBefore.put(player.getUUID(), modDay);

                // 今天是尸潮日，发送清晨聊天提醒
                HordeWarning.warnMorningHorde(level, player, config, modDay);
            }
        }

        // 村民尸潮清晨提醒已弃用
    }

    

    /** 【设计变更】按生物群系选择僵尸变体，贴合原版 1.21.1 夜间自然生成规则（仅主世界），并应用原版自然生成逻辑（含困难模式装备）。
     * 僵尸村民生成概率：5%（所有变体通用）
     * 沼泽/红树林沼泽：50% Zombie、45% Drowned、5% Zombie Villager */
    private static Mob createBiomeZombie(ServerLevel level, BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        Mob mob;
        // 非主世界不生成尸潮僵尸
        if (level.dimension() != Level.OVERWORLD) {
            return null;
        }
        // 沙漠/恶地 → 尸壳（5% 概率转僵尸村民）
        if (biome.is(Biomes.DESERT) || biome.is(Biomes.BADLANDS) || biome.is(Biomes.ERODED_BADLANDS)
                || biome.is(Biomes.WOODED_BADLANDS)) {
            mob = new Husk(EntityType.HUSK, level);
        }
        // 沼泽/红树林沼泽 → 50% Zombie、45% Drowned、5% Zombie Villager
        else if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) {
            float r = level.getRandom().nextFloat();
            if (r < 0.50f) {
                mob = new Zombie(EntityType.ZOMBIE, level);
            } else if (r < 0.95f) {
                mob = new Drowned(EntityType.DROWNED, level);
            } else {
                mob = new ZombieVillager(EntityType.ZOMBIE_VILLAGER, level);
            }
            // 沼泽已按概率直接确定变体，跳过通用 5% 替换逻辑
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
            return mob;
        }
        // 其他所有主世界生物群系（含雪原、针叶林、冻原、林地、平原、山地等） → 普通僵尸（5% 概率转僵尸村民）
        // 不生成流浪者（骷髅变体），尸潮只生成僵尸变体
        else {
            mob = new Zombie(EntityType.ZOMBIE, level);
        }

        // 5% 概率转为僵尸村民（所有僵尸变体均可转，包括 Husk，贴合原版自然生成规则）
        if (level.getRandom().nextFloat() < 0.05f) {
            mob = new ZombieVillager(EntityType.ZOMBIE_VILLAGER, level);
        }

        // 应用原版自然生成逻辑：装备、困难模式装备等（对应 Zombie.finalizeSpawn）
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);

        return mob;
    }

    /** 根据生物群系预测僵尸变种分布，用于触发提示 */
    private static String predictVariantDistribution(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) {
            return "无（非主世界不生成尸潮）";
        }
        Holder<Biome> biome = level.getBiome(pos);
        // 沙漠/恶地
        if (biome.is(Biomes.DESERT) || biome.is(Biomes.BADLANDS) || biome.is(Biomes.ERODED_BADLANDS)
                || biome.is(Biomes.WOODED_BADLANDS)) {
            return "95% 尸壳 + 5% 僵尸村民";
        }
        // 沼泽/红树林沼泽
        else if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) {
            return "50% 僵尸 + 45% 溺尸 + 5% 僵尸村民";
        }
        // 其他主世界生物群系
        else {
            return "95% 僵尸 + 5% 僵尸村民";
        }
    }

    /**
     * 统计当前世界存活的尸潮僵尸数（按 NBT 标记扫描实体）。
     * <p>与 {@code /zombietide debug info} 的「全局统计」同源，保证 HUD 面板与命令输出一致。
     * 不走 {@code hordeZombieUuids}，因为该集合在重启后可能不完整。
     * <p><b>注意</b>：刷怪的「全局上限协调」用的是 {@link #countHordeZombies}（遍历 UUID 集合、O(尸潮僵尸数)），
     * 不是本方法——本方法要扫全实体表，只用于玩家可见的统计显示。
     */
    public static int countAliveHordeZombies(ServerLevel level) {
        int count = 0;
        for (net.minecraft.world.entity.Entity entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (!entity.isAlive()) continue;   // 【v0.2.162 修 #309】死亡动画中的不算存活
            if (entity instanceof net.minecraft.world.entity.monster.Zombie
                    || entity instanceof net.minecraft.world.entity.monster.Stray) {
                if (entity.getPersistentData().hasUUID("zombietide_horde_target")) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 【v0.2.141】统计**指定目标**已生成且仍存活的尸潮僵尸数（与全局版同源 NBT 口径）。
     * <p>DAY X 次行的「僵尸数」必须显示当前玩家自己的，不是全世界的。
     */
    public static int countAliveHordeZombiesFor(ServerLevel level, UUID targetId) {
        if (targetId == null) return 0;
        int count = 0;
        for (net.minecraft.world.entity.Entity entity : level.getEntities().getAll()) {
            if (entity == null) continue;
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie
                    || entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            if (!entity.isAlive()) continue;   // 【v0.2.162 修 #309】与全局版同口径
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            if (targetId.equals(tag.getUUID(HORDE_TARGET_UUID_KEY))) count++;
        }
        return count;
    }

    /**
     * 【v0.2.77】找该尸潮目标**已生成且仍存活**的一只僵尸。
     * <p><b>【v0.2.143 修 #266】当前无调用点，保留备查。</b>
     * v0.2.79 起叫声改走坐标版 {@code playAtPosition}，v0.2.87 又删除了「定时在玩家耳边播叫声」，
     * 实体绑定播放路径不再用于尸潮叫声；本方法仅作实体版播放的备用入口。
     * <p>不依赖可能不完整的 {@code hordeZombieUuids} 集合，直接扫实体表按 NBT 目标 UUID 匹配
     * （与 {@link #countAliveHordeZombies} 同源口径）。叫声每 30 秒~2 分钟才播一次，开销可忽略。
     *
     * @return 一只活僵尸实体；该波还没有僵尸生成则 null（调用方回退到玩家位置播放）
     */
    public static net.minecraft.world.entity.Entity findHordeZombieEntity(ServerLevel level, UUID targetId) {
        if (targetId == null) return null;
        net.minecraft.world.entity.Entity best = null;
        double bestD2 = Double.MAX_VALUE;
        var target = findTarget(level, targetId);   // 只查一次，避免循环内 O(n²)
        for (net.minecraft.world.entity.Entity entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie
                    || entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            if (!entity.isAlive()) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            if (!targetId.equals(tag.getUUID(HORDE_TARGET_UUID_KEY))) continue;
            if (target == null) return entity;   // 目标不在线，随便一只即可
            // 选离目标最近的：叫声从最贴近玩家的僵尸传来，方位感最明确
            double d2 = entity.distanceToSqr(target);
            if (d2 < bestD2) {
                bestD2 = d2;
                best = entity;
            }
        }
        return best;
    }

    /** 【v0.2.86】活跃尸潮僵尸 UUID 快照（供 HordeThreatDetector 判定锁定，避免暴露内部集合） */
    public static java.util.Collection<UUID> getHordeZombieIds() {
        return new java.util.ArrayList<>(hordeZombieUuids);
    }

    /** 【v0.2.86】僵尸状态 NBT key（0=活跃，1=四散） */
    public static String hordeStateKey() {
        return HORDE_STATE_KEY;
    }

    private static int countHordeZombies(ServerLevel level) {
        // 改用 hordeZombieUuids Set 统计，避免每 tick 全世界实体扫描（O(全实体数) → O(尸潮僵尸数)）
        // 同时清理已死亡/已揪尸的僵尸UUID，防止僵尸烧死后UUID滞留导致可用名额虚高、持续快速刷新
        int count = 0;
        java.util.Iterator<UUID> it = hordeZombieUuids.iterator();
        while (it.hasNext()) {
            UUID zombieUuid = it.next();
            var entity = level.getEntity(zombieUuid);
            if (entity == null) {
                // 【v0.2.168 修 #349】区块未加载 ≠ 已移除：索引里还有该 UUID 就说明它仍存活
                // （僵尸只有区块加载时才会被杀死）。旧实现直接 it.remove() 会让它脱离
                // 四散/清理跟踪，并让 globalCap 漏算名额（与 #322 的「未加载=存活」语义冲突）。
                if (com.enik.zombietide.config.HordeZombieIndexData.get(level).get(zombieUuid) != null) {
                    count++;
                } else {
                    it.remove();   // 索引里也没有：确实已死亡 / 已清除
                }
                continue;
            }
            if (!entity.isAlive()) {
                // 僵尸已死亡，清理UUID
                it.remove();
                continue;
            }
            if (entity instanceof net.minecraft.world.entity.monster.Zombie) {
                // Zombie 已覆盖 ZombieVillager / Husk / Drowned（均为其子类）
                count++;
            } else if (entity instanceof net.minecraft.world.entity.monster.Stray) {
                // 防御性保留：当前 createBiomeZombie 不生成 Stray；但若带尸潮标记的 Stray 存在
                // （其他模组/指令生成），仍需计入全局上限，否则 UUID 会被误删
                count++;
            } else {
                // 不是尸潮僵尸类型，清理
                it.remove();
            }
        }
        return count;
    }

    /**
     * 允许的落点低于「目标所在地表」的最大格数。
     * <p>高度图取的是该列最高实体方块，但在洞穴口、天坑、竖井、玩家自己挖的竖井里，
     * 这个"最高方块"本身就在地下。超过该容差即视为地下落点，直接丢弃。
     */
    private static final int MAX_DEPTH_BELOW_SURFACE = 16;

    /**
     * 实体能正常 tick 的最大半径（格）。
     * <p>取服务器**模拟距离**（区块）× 16，再留 1 个区块余量。
     * 注意不能用视距：视距内的区块虽然已加载，但超出模拟距离的实体不会 tick，刷在那里只会站着发呆。
     * 取不到时兜底 10 区块（1.21 默认模拟距离）。
     */
    private static double maxSimulationRadius(ServerLevel level) {
        int simChunks = 10;
        var server = level.getServer();
        if (server != null && server.getPlayerList() != null) {
            int d = server.getPlayerList().getSimulationDistance();
            if (d > 0) simChunks = d;
        }
        return Math.max(16.0, simChunks * 16.0 - 16.0);
    }

    /**
     * 【v0.2.218】一次选点的结果 + 决策明细（只供 DEBUG 日志，不参与选点逻辑）。
     *
     * @param pos          最终落点（= 最高分候选，或兜底点）
     * @param attempts     本次采样次数
     * @param fallback     true = 没有任何候选通过验证，落点走目标脚下地表兜底
     * @param bestPos      最高分候选坐标（fallback 时为 null）
     * @param distancePart 距离分（距离权重 × 归一化距离 ÷ 权重和）
     * @param darkPart     暗度分（暗度权重 × 归一化暗度 ÷ 权重和）
     * @param light        最高分候选的原始光照值 0~15（fallback 时为兜底落点光照）
     * @param score        总分（权重全 0 时恒 0）
     */
    private record SpawnDecision(BlockPos pos, int attempts, boolean fallback, BlockPos bestPos,
                                 double distancePart, double darkPart, int light, double score) {
    }

    /** 调试日志把评分小数格式化为 3 位（固定 Locale.ROOT，避免本地化小数逗号） */
    private static String fmt3(double v) {
        return String.format(java.util.Locale.ROOT, "%.3f", v);
    }

    /**
     * 在目标周围的安全地表点中挑一个刷怪位置。
     * <p>「生成性能」分页里与刷点相关的参数全部在这里生效：
     * <ul>
     *   <li>{@code radius}（玩家/村民生成半径）——**最远落点距离**，尸潮不会刷到比这更远；
     *       还会被服务器**模拟距离**再压一次（见 {@link #maxSimulationRadius}）；</li>
     *   <li>{@code minSpawnDist}——**最近落点距离**，避免刷在目标脸上；落点就在
     *       {@code [minSpawnDist, radius]} 这个环带内按面积均匀采样（sqrt），不会挤在中心；</li>
     *   <li>{@code spawnAttempts}——采样次数，越大越容易命中高评分候选（全部采样中取评分最高者）；</li>
     *   <li>{@code distanceWeight} / {@code darkWeight}——候选点评分权重（越远、越暗得分越高），
     *       整个圆环统一评分取最高分，无隐藏优先级；两者都为 0 时退化为先到先得。</li>
     * </ul>
     * <p><b>区块保护</b>：{@code Level#getHeightmapPos} 在区块未加载时会<b>同步加载/生成</b>区块
     * （{@code ChunkStatus.FULL, true}）。因此这里做两层防护：
     * ① 用模拟距离收缩采样半径；② 每个候选点先用 {@code hasChunkAt} 过滤，未加载直接丢弃。
     * 保证刷怪永远不会强制生成新区块。
     * <p><b>只在地表</b>：高度图取的是该列最高实体方块，但在洞穴口 / 天坑 / 竖井里它本身就在地下。
     * 因此落点还要满足「不低于目标所在列地表 {@value #MAX_DEPTH_BELOW_SURFACE} 格」，否则丢弃。
     * 基准是<b>目标所在列的地表</b>，所以玩家在地下挖矿时仍然只在地表刷怪。
     * <p>选点规则：整个圆环内评分最高的安全点 → 目标脚下地表兜底，绝不返回 null。
     */
    private static SpawnDecision findSpawnPos(ServerLevel level, net.minecraft.world.entity.Entity target,
                                              double radius, ZombietideConfig config) {
        // 【v0.2.161 修 #296】与设置页滑块上限一致（500），不再硬编码
        int attempts = config.spawnAttempts() > 0 ? Math.min(MAX_SPAWN_ATTEMPTS, config.spawnAttempts()) : 60;

        // 距离环带：内圈 = minSpawnDist，外圈 = min(生成半径, 模拟距离上限)
        // 超出模拟距离的区块即便已加载，实体也不会 tick（僵尸站着不动），再往外则完全是未加载区块。
        double inner = Math.max(0.0, config.minSpawnDist());
        double simLimit = maxSimulationRadius(level);
        double configured = Math.max(0.0, radius);
        double outer = Math.min(configured, simLimit);
        if (outer < configured) {
            ModLog.debug("刷怪半径被模拟距离收缩：配置={} 格，实际上限={} 格", configured, outer);
        }
        // 【v0.1.60 修复 #110】旧写法 `outer = inner` 把外圈**撑到**最小距离（可能 > 半径、
        // 甚至 > 模拟距离），采样的点全在界外，被 hasChunkAt 丢弃后只能走「刷在目标脚下」兜底。
        // 正确方向是把内圈压到外圈，保证所有采样点都在 [0, radius] 内。
        if (inner > outer) inner = outer;
        double minSq = inner * inner;
        double spanSq = Math.max(0.0, outer * outer - minSq);

        double distanceWeight = Math.max(0.0F, config.distanceWeight());
        double darkWeight = Math.max(0.0F, config.darkWeight());
        double weightSum = distanceWeight + darkWeight;

        BlockPos bestPos = null;      // 全圆环评分最高的安全点
        double bestScore = -1.0;
        double bestDistPart = 0.0;    // 最高分候选的分项（供 debug 日志）
        double bestDarkPart = 0.0;
        int bestLight = 0;

        // 地表基准：目标所在列的最高实体方块。玩家在地下挖矿时它仍是头顶的地表，
        // 因此落点被约束在地表附近，而不是玩家脚边的洞穴里。
        int targetSurfaceY = level.getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                target.getBlockX(), target.getBlockZ());

        for (int i = 0; i < attempts; i++) {
            double angle = RANDOM.nextDouble() * 2 * Math.PI;
            // 环带内按面积均匀采样：dist² 均匀 → 不会全都挤在内圈
            double dist = Math.sqrt(minSq + RANDOM.nextDouble() * spanSq);
            double dx = Math.cos(angle) * dist;
            double dz = Math.sin(angle) * dist;

            int spawnX = (int)(target.getX() + dx);
            int spawnZ = (int)(target.getZ() + dz);

            // 区块保护：未加载的区块一律丢弃。getHeightmapPos 会同步加载/生成区块，
            // 这里先查一次 hasChunkAt（纯查询、不触发加载），避免刷怪把区块强行拉起来。
            if (!level.hasChunkAt(new BlockPos(spawnX, 0, spawnZ))) {
                continue;
            }

            BlockPos surfacePos = level.getHeightmapPos(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                new BlockPos(spawnX, 0, spawnZ)
            );

            // 只要地表：洞穴口 / 天坑 / 竖井里，高度图会指到地下，这类落点直接丢弃。
            // 基准取「目标所在列的地表」，所以玩家在地下挖矿时仍然只在地表刷。
            if (surfacePos.getY() < targetSurfaceY - MAX_DEPTH_BELOW_SURFACE) {
                continue;
            }

            // 【v0.1.59 修复 #98】getHeightmapPos 返回的已经是「第一格空气」
            // （高度图 = 最高阻挡方块 y + 1），脚就站在这个位置。
            // 旧代码又 .above() 一次 → 实际生成在高 1 格处，僵尸悬空下坠，
            // 且净空检查凭空多要 1 格，部分合法落点被丢弃。
            BlockPos feetPos = surfacePos;
            BlockPos headPos = feetPos.above();
            if (!level.getBlockState(feetPos).isAir() || !level.getBlockState(headPos).canBeReplaced()) {
                continue;
            }

            // 评分：距离越远、亮度越低分越高；两个权重都为 0 时全员 0 分，等价于先到先得
            int light = Math.max(0, Math.min(15, level.getMaxLocalRawBrightness(surfacePos)));
            double score = 0.0;
            double distPart = 0.0;
            double darkPart = 0.0;
            if (weightSum > 0.0) {
                double distNorm = outer > 0.0 ? Math.min(1.0, dist / outer) : 0.0;
                double darkNorm = 1.0 - light / 15.0;
                distPart = distanceWeight * distNorm / weightSum;
                darkPart = darkWeight * darkNorm / weightSum;
                score = (distanceWeight * distNorm + darkWeight * darkNorm) / weightSum;
            }

            // 【v0.2.216】删除「背后优先」隐藏档位：目标朝向不参与选点，
            // 所有候选点同一评分池取最高分（距离/暗度权重完全由玩家自定义）
            if (score > bestScore) {
                bestScore = score;
                bestPos = surfacePos;
                bestDistPart = distPart;
                bestDarkPart = darkPart;
                bestLight = light;
            }
        }

        // 返回全圆环评分最高的安全点；一个都没有时走下方兜底，绝不返回 null
        if (bestPos != null) {
            return new SpawnDecision(bestPos, attempts, false, bestPos, bestDistPart, bestDarkPart, bestLight, bestScore);
        }

        // 最终兜底：直接在目标脚下的地表位置（由 spawnZombie 做最终空气校验）
        BlockPos fallbackPos = level.getHeightmapPos(
            net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            new BlockPos((int)target.getX(), 0, (int)target.getZ())
        );
        int fallbackLight = Math.max(0, Math.min(15, level.getMaxLocalRawBrightness(fallbackPos)));
        return new SpawnDecision(fallbackPos, attempts, true, null, 0.0, 0.0, fallbackLight, 0.0);
    }

    // ===== 供调试命令使用的公开访问器（替代反射） =====
    /** 【当前无调用点，保留备查】 */
    public static int getActiveHordeCount() {
        return activeHordes.size();
    }

    /** 统计当前 waveActive=true 的玩家尸潮目标数量（基于附件状态，不因 activeHordes 清空而丢失） */
    public static int getActivePlayerHordeCount(ServerLevel level) {
        int count = 0;
        for (ServerPlayer player : level.getPlayers(p -> true)) {
            if (player.level().dimension() != Level.OVERWORLD) continue;
            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            if (data.waveActive()) count++;
        }
        return count;
    }

    /** 统计当前 waveActive=true 的村民尸潮目标数量（基于附件状态，不因 activeHordes 清空而丢失） */
    public static int getActiveVillagerHordeCount(ServerLevel level) {
        int count = 0;
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (entity instanceof net.minecraft.world.entity.npc.Villager villager) {
                var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
                if (vData.waveActive()) count++;
            }
        }
        return count;
    }

    /** 【当前无调用点，保留备查】对外暴露进行中波次表（调试/备用） */
    public static java.util.Map<UUID, Integer> getActiveHordes() {
        return new java.util.HashMap<>(activeHordes);
    }

    /** 【当前无调用点，保留备查】 */
    public static int countHordeZombiesInWorld(ServerLevel level) {
        return countHordeZombies(level);
    }

    /**
     * 按 UUID 可靠地查找尸潮目标实体（玩家或村民）。
     * <p>{@code ServerLevel.getEntity} 的 UUID 索引对已加载村民不可靠（见 {@link #buildLoadedVillagerMap}），
     * 因此未命中时兜底遍历实体表，避免村民目标被误判为「已消失」。
     */
    public static net.minecraft.world.entity.Entity findTarget(ServerLevel level, UUID id) {
        // 玩家优先走 PlayerList：这是唯一 100% 可靠的来源，
        // 不受实体 UUID 索引、区块加载状态、玩家走多远影响。
        // 只排除「跨维度」——不同维度的目标僵尸追不到，锁了也没意义。
        if (level.getServer() != null) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                return player.level() == level ? player : null;
            }
        }
        // 非玩家（村民等）仍走实体索引 + 兜底遍历
        var entity = level.getEntity(id);
        if (entity != null) return entity;
        for (var e : level.getEntities().getAll()) {
            if (e == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (e.getUUID().equals(id)) return e;
        }
        return null;
    }

    /**
     * 【v0.2.170 修 #404】收集「血债条目绝不能被 {@code pruneStaleEntries} 清理」的目标：
     * 在线玩家（离线结算依赖 {@code isKnown}）、进行中的波次、四散中的僵尸、以及索引里仍登记的僵尸目标。
     */
    public static java.util.Set<UUID> collectActiveDebtTargets(ServerLevel level) {
        java.util.Set<UUID> out = new java.util.HashSet<>();
        out.addAll(activeHordes.keySet());
        out.addAll(scatterZombieTarget.values());
        for (var e : com.enik.zombietide.config.HordeZombieIndexData.get(level).snapshot().values()) {
            out.add(e.targetId());
        }
        if (level.getServer() != null) {
            for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
                out.add(p.getUUID());
            }
        }
        return out;
    }

    /**
     * 【v0.2.169 修 #403】批量场景用的 findTarget：村民目标直接查调用方预建好的映射。
     * <p>{@link #findTarget} 对村民会「实体索引未命中 → 兜底遍历全实体表」，在 per-目标循环里
     * 调用就是 O(目标数 × 实体数)。批量场景先建一次 {@link #buildLoadedVillagerMap} 再用本方法。
     */
    private static net.minecraft.world.entity.Entity findTargetFast(
            ServerLevel level, UUID id,
            Map<UUID, net.minecraft.world.entity.npc.Villager> villagerMap) {
        if (level.getServer() != null) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                return player.level() == level ? player : null;
            }
        }
        if (villagerMap != null) return villagerMap.get(id);
        return findTarget(level, id);
    }

    /** 构建已加载村民 UUID -> 实体映射（ServerLevel.getEntity 的 UUID 索引对已加载村民不可靠，须遍历实体表） */
    private static Map<UUID, net.minecraft.world.entity.npc.Villager> buildLoadedVillagerMap(ServerLevel level) {
        Map<UUID, net.minecraft.world.entity.npc.Villager> map = new HashMap<>();
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (entity instanceof net.minecraft.world.entity.npc.Villager v && v.isAlive()) {
                map.put(v.getUUID(), v);
            }
        }
        return map;
    }

    /** 清理某个目标的刷怪/四散内部状态（不触碰附件与调度表） */
    private static void clearInternalState(ServerLevel level, UUID targetId) {
        currentWaveSeqCache.remove(targetId);
        activeHordes.remove(targetId);
        batchTimer.remove(targetId);
        villagerHordeRadii.remove(targetId);
        if (level != null) com.enik.zombietide.config.PlayerDebtData.get(level).clearPending(targetId);
    }

    /**
     * 对账：结束「跨天残留」的尸潮。
     * <p>
     * 判定规则：{@code waveActive=true && lastTriggerDay < 当前 modDay} —— 触发日已过，
     * 说明这波尸潮本应在当天日出前后结束，但服务器当时未运行（或在白天加载存档），
     * 错过了 {@link #scatterZombies} / {@link #onDawn} 窗口，导致状态一直卡到下一个黎明。
     * <p>
     * 同时清理：无主的内部刷怪状态、目标已失效的孤儿尸潮僵尸。
     * <p><b>不清理 {@code hordeZombieUuids}</b>：{@code level.getEntity} 对未加载区块的僵尸也返回 null，
     * 误删会把仍在活跃波次里的僵尸踢出四散/清理跟踪（详见方法末尾注释）。
     * 由 {@code HordeTimer} 每 2 秒调用一次，玩家登录时也调用一次。
     */
    public static void reconcileStaleWaves(ServerLevel level, ZombietideConfig config) {
        int currentDay = (int) (level.getDayTime() / 24000L);
        Set<UUID> stillActive = new HashSet<>();
        // 【v0.2.139】记录被对账改过 waveActive 的玩家，方法末尾必须重发 HUD 状态。
        // 登录流程是「先 sync 再 reconcile」，此前对账改完不重发 →
        // 客户端拿到残留 waveActive=true → DAY X 一直红，直到 /zombietide debug clear 才恢复。
        Set<UUID> reconciledPlayers = new HashSet<>();

        // 【v0.2.168 修 #355】stillActive 必须并入「本进程内确实还有活跃波次」的目标：
        // 第 1 步只收主世界在线玩家，换维度/离线的玩家不在其中，会被第 3/4 步当成失效目标
        // ——剩余批次作废、已刷出的僵尸当孤儿 discard，且血债不结算（玩家可借此「免费消波」）。
        stillActive.addAll(activeHordes.keySet());
        stillActive.addAll(scatterZombieTarget.values());
        // 【v0.2.198 修 #477】还必须并入「仍持有存活尸潮僵尸」的目标：
        // 上面两个来源都覆盖不到「本波已刷完（activeHordes 空）、僵尸仍活着、
        // 但触发者此刻离线或不在主世界」——第 1 步只收主世界在线玩家。
        // 这类目标会被第 4 步当成失效目标：僵尸被 discard 且血债不结算（玩家可「免费消波」）。
        // 索引语义就是「未加载 = 存活」，与 scatterZombies / countUnloadedIndexedFor 同源。
        for (var idx : com.enik.zombietide.config.HordeZombieIndexData.get(level)
                .snapshot().values()) {
            stillActive.add(idx.targetId());
        }

        // 1) 玩家：跨天残留则结束
        for (ServerPlayer player : level.getPlayers(p -> true)) {
            if (player.level().dimension() != Level.OVERWORLD) continue;
            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            if (!data.waveActive()) continue;
            if (data.lastTriggerDay() < currentDay) {
                player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                        new com.enik.zombietide.attachments.PlayerHordeData(
                                data.modDay(), data.lastTriggerDay(), data.waveCount(), false));
                clearInternalState(level, player.getUUID());
                reconciledPlayers.add(player.getUUID());
                ModLog.info("对账：玩家 {} 的尸潮为跨天残留（触发日 DAY {} < 当前 DAY {}），已结束",
                        player.getScoreboardName(), data.lastTriggerDay(), currentDay);
            } else {
                stillActive.add(player.getUUID());
            }
        }

        // 2) 村民：以调度表（权威数据源）为准
        VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData.FACTORY, VillagerScheduleData.ID);
        Map<UUID, net.minecraft.world.entity.npc.Villager> loadedVillagers = buildLoadedVillagerMap(level);
        for (var entry : schedule.getAllSchedules().entrySet()) {
            UUID villagerUuid = entry.getKey();
            var sched = entry.getValue();
            if (!sched.waveActive()) continue;
            if (sched.lastTriggerDay() < currentDay) {
                // 【v0.2.192 修 #408】保留 lastSeenDay / waveSeq（见 #408 说明）
                schedule.put(villagerUuid, new VillagerScheduleData.ScheduleEntry(
                        sched.modDay(), sched.lastTriggerDay(), sched.waveCount(), false,
                        sched.lastSeenDay(), sched.waveSeq()));
                var villager = loadedVillagers.get(villagerUuid);
                if (villager != null) {
                    villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                            new com.enik.zombietide.attachments.VillagerHordeData(
                                    sched.modDay(), sched.lastTriggerDay(), sched.waveCount(), false, sched.waveSeq()));
                }
                clearInternalState(level, villagerUuid);
                ModLog.info("对账：村民 {} 的尸潮为跨天残留（触发日 DAY {} < 当前 DAY {}），已结束",
                        villagerUuid, sched.lastTriggerDay(), currentDay);
            } else {
                stillActive.add(villagerUuid);
            }
        }

        // 3) 清理 activeHordes 中已无活跃目标的条目
        for (UUID targetId : new ArrayList<>(activeHordes.keySet())) {
            if (!stillActive.contains(targetId)) {
                clearInternalState(level, targetId);
            }
        }

        // 4) 丢弃目标已失效的孤儿尸潮僵尸
        // 【v0.2.203 修崩溃】不能边遍历 level.getEntities().getAll() 边 entity.discard()：
        // 1.21.1 的 getAll() 背后是 fastutil Int2ObjectLinkedOpenHashMap（实体 byId 表），
        // discard() 会立即从该 map 移除实体 → 迭代器读到已失效的链表下标 →
        // ArrayIndexOutOfBoundsException（1000+ 僵尸时必现，见 #debug clear 崩溃）。
        // 先只收集，遍历结束后再统一清理跟踪集合并 discard。
        java.util.List<net.minecraft.world.entity.Entity> orphans = new java.util.ArrayList<>();
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (!(entity instanceof net.minecraft.world.entity.monster.Zombie ||
                  entity instanceof net.minecraft.world.entity.monster.ZombieVillager ||
                  entity instanceof net.minecraft.world.entity.monster.Husk ||
                  entity instanceof net.minecraft.world.entity.monster.Drowned ||
                  entity instanceof net.minecraft.world.entity.monster.Stray)) continue;
            CompoundTag tag = entity.getPersistentData();
            if (!tag.hasUUID(HORDE_TARGET_UUID_KEY)) continue;
            // 已进入四散状态（state=1）的僵尸由 settleDebtAtBurnTime 在 23460 统一清除，不在此提前丢弃
            if (tag.getInt(HORDE_STATE_KEY) == 1) continue;
            UUID targetId = tag.getUUID(HORDE_TARGET_UUID_KEY);
            if (!stillActive.contains(targetId)) {
                orphans.add(entity);
            }
        }
        for (var entity : orphans) {
            hordeZombieUuids.remove(entity.getUUID());
            scatteringZombies.remove(entity.getUUID());
            // 【v0.1.63 #179】孤儿被丢弃时同步清掉新增的 pending / 旁路索引。
            pendingDespawnZombies.remove(entity.getUUID());
            scatterZombieTarget.remove(entity.getUUID());
            // 【v0.2.165 修 #322】孤儿丢弃同样要清索引，否则会被当成「未加载仍存活」
            com.enik.zombietide.config.HordeZombieIndexData.get(level).remove(entity.getUUID());
            entity.discard();
        }

        // 【v0.2.139】对账改过 waveActive 的玩家必须重新下发 HUD 状态，
        // 否则客户端缓存停留在对账前的残留值（waveActive=true → DAY X 一直红）。
        if (!reconciledPlayers.isEmpty()) {
            ZombietideConfig cfg = config != null ? config : com.enik.zombietide.config.ConfigManager
                    .getConfigData(level).getConfig();
            HordeTimer.syncPlayerHudState(level, cfg, player -> reconciledPlayers.contains(player.getUUID()));
            ModLog.debug("[对账] 重新下发 {} 名玩家的 HUD 状态", reconciledPlayers.size());
        }

        // 注：不在此清理 hordeZombieUuids —— level.getEntity 对未加载区块的僵尸也返回 null，
        // 误删会把仍在活跃波次里的僵尸踢出四散/清理跟踪。僵尸 UUID 由 23460 的
        // settleDebtAtBurnTime 统一移除；未加载的孤儿僵尸会在加载后由第 4 步兜底丢弃。
    }

    /** 将指定目标的 waveActive 重置为 false（尸潮完成/四散结束后调用） */
    private static void resetTargetWaveActive(ServerLevel level, UUID targetId) {
        var target = findTarget(level, targetId);
        if (target instanceof ServerPlayer player) {
            var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
            if (data.waveActive()) {
                player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                        new com.enik.zombietide.attachments.PlayerHordeData(
                                data.modDay(), data.lastTriggerDay(), data.waveCount(), false));
                ModLog.debug("玩家 {} waveActive 已重置为 false（尸潮完成）", targetId);
            }
        } else if (target instanceof net.minecraft.world.entity.npc.Villager villager) {
            var vData = com.enik.zombietide.attachments.ModAttachments.getVillagerHordeData(villager);
            if (vData.waveActive()) {
                villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                        new com.enik.zombietide.attachments.VillagerHordeData(
                                vData.modDay(), vData.lastTriggerDay(), vData.waveCount(), false, vData.waveSeq()));
                ModLog.debug("村民 {} waveActive 已重置为 false（尸潮完成）", targetId);
            }
            // 同步权威调度表：否则区块重载后 onEntityJoinLevel 会把 true 抄回附件
            VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                    VillagerScheduleData.FACTORY, VillagerScheduleData.ID);
            if (schedule.getAllSchedules().containsKey(targetId)) {
                VillagerScheduleData.ScheduleEntry sched = schedule.getScheduleOrNull(targetId);
                if (sched != null && sched.waveActive()) {
                    // 【v0.2.192 修 #408】保留 lastSeenDay / waveSeq（见 #408 说明）
                    schedule.put(targetId, new VillagerScheduleData.ScheduleEntry(
                            sched.modDay(), sched.lastTriggerDay(), sched.waveCount(), false,
                            sched.lastSeenDay(), sched.waveSeq()));
                }
            }
        }
    }

    /**
     * 【当前无调用点，保留备查】当前所有「还有待生成僵尸」的目标 UUID（快照）。
     * <p>v0.1.60 起 {@code HordeZombieGoal} 改用 {@link #getActiveWaveTargetIds(ServerLevel)}
     * （按 {@code waveActive} 判定，覆盖「刷完但僵尸还活着」的阶段）。
     * 本方法只返回 {@code activeHordes} 的 key，保留供调试使用。
     */
    public static java.util.Set<UUID> getActiveTargetIds() {
        return new java.util.HashSet<>(activeHordes.keySet());
    }

    /**
     * 当前所有「波次仍在进行」的目标（**刷完但僵尸还活着也算**）。
     * <p>【v0.1.60 修复 #126】{@link #getActiveTargetIds()} 读的是 {@code activeHordes}，
     * 而它在「剩余待生成数 == 0」时就把条目移除了 → 一波刷完后永远返回空，
     * 导致僵尸在追逐阶段找不到「其它波次的触发者」。
     * <p>这里改用 {@code waveActive}：玩家读 attachment，村民读调度表（权威源），
     * 再并上仍在刷怪的 activeHordes，覆盖「刚触发还没刷」与「刷完仍在追」两种状态。
     */
    public static java.util.Set<UUID> getActiveWaveTargetIds(ServerLevel level) {
        java.util.Set<UUID> out = new java.util.HashSet<>(activeHordes.keySet());
        if (level == null) return out;
        for (ServerPlayer p : level.getPlayers(p2 -> true)) {
            if (com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(p).waveActive()) {
                out.add(p.getUUID());
            }
        }
        VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData.FACTORY, VillagerScheduleData.ID);
        for (var e : schedule.getAllSchedules().entrySet()) {
            if (e.getValue().waveActive()) out.add(e.getKey());
        }
        return out;
    }

    /**
     * 查询某目标当前还有多少只未生成（0 表示没有进行中的刷怪批次）。
     * 供 /zombietide trigger 判断是否允许重复触发。
     */
    public static int getActiveRemaining(UUID targetId) {
        Integer remaining = activeHordes.get(targetId);
        return remaining == null ? 0 : Math.max(0, remaining);
    }

    /** 【v0.1.63 修复 #179】消费「23460 未加载、待区块加载后清除」标记；原子且只消费一次。 */
    public static boolean consumePendingDespawn(UUID zombieUuid) {
        return pendingDespawnZombies.remove(zombieUuid);
    }

    /** 【v0.1.63 修复 #179】登记四散僵尸的 targetId 旁路索引（重启重注册时也要补登记）。 */
    public static void noteScatterTarget(UUID zombieUuid, UUID targetId) {
        if (targetId != null) scatterZombieTarget.put(zombieUuid, targetId);
    }

    /** 【v0.1.63 修复 #179】当前是否仍处于合法四散窗口（公式与 HordeTimer 的 scatterStart 一致）。
     *  用于重启兜底：pending 集合随进程重启丢失后，state==1 却已过窗口的僵尸即上一轮漏清残留。
     */
    public static boolean isInScatterWindow(ServerLevel level) {
        long phase = level.getDayTime() % 24000L;
        int despawnSeconds = com.enik.zombietide.config.ConfigManager
                .getConfigData(level).getConfig().despawnSeconds();
        long start = 23460L - despawnSeconds * 20L;
        return phase >= start && phase < 23460L;
    }

    public static void retrackZombie(ServerLevel level, UUID zombieUuid, int state) {
        // 【v0.1.60 修复 #124】无论 state 都要登记进 hordeZombieUuids。
        // 之前 state==1 只加 scatteringZombies → 23460 的 countHordeZombiesByTarget
        // 遍历 hordeZombieUuids 得 0 → 按「幸存 0」把当夜和累积血债一起清零。
        hordeZombieUuids.add(zombieUuid);
        if (state == 1) {
            // 与 scatterZombies 相同的公式：倒计时到起火时刻 23460 移除
            long dayPhase = level.getDayTime() % 24000L;
            int ticks = (int)(23460 - dayPhase);
            if (ticks < 1) ticks = 1;
            scatteringZombies.put(zombieUuid, ticks);
        }
    }

    /** 供调试命令使用：清空所有活跃尸潮（原 Map，非副本）并重置所有目标的 waveActive 与触发记录（测试可重复触发） */
    public static void clearActiveHordes(ServerLevel level) {
        // 重置所有玩家和村民的 waveActive + lastTriggerDay（clear 用于测试，必须允许同一天重新触发）
        // 【v0.2.92】lastTriggerDay 用 modDay-1（"上次尸潮是昨天"）而不是 -1：
        //  - -1 表示"从未触发"，会让 hordeProgress 的起点回到世界开始（-540），
        //    清除后进度仍然很高（已过 N 天）→ DAY X 依旧偏红，用户反馈"清了还是红的"。
        //  - modDay-1 让进度从「昨天清场」起算 ≈ 0 → DAY X 立刻变淡/变白，符合直觉。
        //  - 不会误判尸潮日（lastTriggerDay != modDay），当天若是尸潮日仍可正常触发。
        if (level != null) {
            for (ServerPlayer player : level.getPlayers(p -> true)) {
                if (player.level().dimension() == Level.OVERWORLD) {
                    var data = com.enik.zombietide.attachments.ModAttachments.getPlayerHordeData(player);
                    int clearTriggerDay = Math.max(-1, data.modDay() - 1);
                    player.setData(com.enik.zombietide.attachments.ModAttachments.PLAYER_HORDE.get(),
                            new com.enik.zombietide.attachments.PlayerHordeData(
                                    data.modDay(), clearTriggerDay, data.waveCount(), false
                            ));
                }
            }
            // 同步重置村民调度表（触发判定读调度表，权威数据源）
            com.enik.zombietide.config.VillagerScheduleData schedule = level.getDataStorage().computeIfAbsent(
                    com.enik.zombietide.config.VillagerScheduleData.FACTORY,
                    com.enik.zombietide.config.VillagerScheduleData.ID);
            for (var entry : schedule.getAllSchedules().entrySet()) {
                var sched = entry.getValue();
                int clearTriggerDay = Math.max(-1, sched.modDay() - 1);
                // 【v0.2.192 修 #408】保留 lastSeenDay / waveSeq（见 #408 说明）
                schedule.put(entry.getKey(), new com.enik.zombietide.config.VillagerScheduleData.ScheduleEntry(
                        sched.modDay(), clearTriggerDay, sched.waveCount(), false,
                        sched.lastSeenDay(), sched.waveSeq()));
                var villagerEntity = findTarget(level, entry.getKey());
                if (villagerEntity instanceof net.minecraft.world.entity.npc.Villager villager) {
                    villager.setData(com.enik.zombietide.attachments.ModAttachments.VILLAGER_HORDE.get(),
                            new com.enik.zombietide.attachments.VillagerHordeData(
                                    sched.modDay(), clearTriggerDay, sched.waveCount(), false, sched.waveSeq()));
                }
            }
        }

        // 清理内部 Map
        activeHordes.clear();
        seenHordesThisSession.clear();
        batchTimer.clear();
        hordeZombieUuids.clear();
        scatteringZombies.clear();
        pendingDespawnZombies.clear();
        scatterZombieTarget.clear();
        villagerHordeRadii.clear();
        warnedNightBefore.clear();
        currentWaveSeqCache.clear();   // 【v0.2.149 修 #286】debug clear 路径同样要清波次缓存
        if (level != null) {
            // 【v0.2.165 修 #322】【v0.2.167 修 #336】调试清场连持久化索引一起清（僵尸已全部 discard）。
            // 必须写在 null 守卫内：无参重载 clearActiveHordes() 传 null，写在守卫外会 100% NPE，
            // 且后面的 HordeBgmScheduler.reset 永远执行不到。
            com.enik.zombietide.config.HordeZombieIndexData.get(level).clearAll();
            com.enik.zombietide.config.PlayerDebtData.get(level).clearAll();
            com.enik.zombietide.config.HordeProgressData.get(level).clearAll();
            // debug clear 是「全清」语义：连 BGM 调度也一起重置，避免清完后残留播放计划
            HordeBgmScheduler.reset(level != null ? level.getServer() : null);
            // 【v0.2.92】威胁态也要一起清：否则清除尸潮后 drone/氛围还挂着，
            // 因为 HordeThreatDetector 有自己的 3 秒去抖状态，不会随僵尸消失立刻归零。
            // 传 server 以便同时给客户端下发强度 0（否则雾/暗角仍按 1 渲染）。
            HordeThreatDetector.reset(level.getServer());
        }

        // 【v0.2.92】清除后立即刷新 HUD，不等 20 tick 周期同步。
        // 否则玩家清完尸潮仍看到 DAY X 全红（客户端缓存还是清除前的 hordeDay/waveActive）。
        if (level != null) {
            var config = com.enik.zombietide.config.ConfigManager.getConfigData(level).getConfig();
            // 【v0.2.169 修 #385】先算一次全局统计再逐个同步：
            // 1 参重载每次都会做 3 次全量实体扫描，循环里调用是 O(玩家数 × 实体数)。
            int apCount = getActivePlayerHordeCount(level);
            int avCount = getActiveVillagerHordeCount(level);
            int aliveCount = countAliveHordeZombies(level);
            for (ServerPlayer player : level.getPlayers(p -> true)) {
                HordeTimer.syncPlayerHudState(level, config, player, apCount, avCount, aliveCount);
            }
            // 村民面板同样立即刷新（清场后 waveActive/hordeDay 都变了）
            ModMessages.broadcastAllVillagerModDays();
        }

        ModLog.info("已清空所有活跃尸潮并重置所有目标 waveActive/lastTriggerDay（可重新触发）");
    }

    /** 【当前无调用点，保留备查】兼容旧调用（无 level 参数）。带参版本在 level==null 时跳过清理块，故这里单独重置 BGM 调度 */
    public static void clearActiveHordes() {
        clearActiveHordes(null);
        HordeBgmScheduler.reset(null); // 拿不到 server，退化为只清调度状态
    }
}
