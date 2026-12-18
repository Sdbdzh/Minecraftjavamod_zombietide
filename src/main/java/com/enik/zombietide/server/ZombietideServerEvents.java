package com.enik.zombietide.server;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.attachments.ModAttachments;
import com.enik.zombietide.attachments.PlayerHordeData;
import com.enik.zombietide.attachments.VillagerHordeData;
import com.enik.zombietide.config.ConfigManager;
import com.enik.zombietide.config.VillagerScheduleData;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.config.ZombietideConfigData;
import com.enik.zombietide.horde.HordeBgmScheduler;
import com.enik.zombietide.horde.HordeOmenScheduler;
import com.enik.zombietide.horde.HordeSpawner;
import com.enik.zombietide.horde.HordeThreatDetector;
import com.enik.zombietide.horde.HordeTimer;
import com.enik.zombietide.network.ModMessages;
import com.enik.zombietide.server.ZombietideCommands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;

import java.util.UUID;

/**
 * 服务端事件：世界加载/保存、附件初始化、配置同步、尸潮时机驱动。
 */
@Mod.EventBusSubscriber(modid = EnikZombietide.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class ZombietideServerEvents {

    /**
     * 【v0.1.62 修复 #177】服务端启动时重置**全部五处**静态状态，并记录日志：
     * <ol>
     *   <li>{@link HordeBgmScheduler#reset(net.minecraft.server.MinecraftServer)} —— 音频调度与残留音乐</li>
     *   <li>{@link HordeThreatDetector#reset()} —— 威胁去抖（v0.2.86）</li>
     *   <li>{@link HordeTimer#resetState()} —— 扫描计时器（负差值防护，v0.1.60）</li>
     *   <li>{@link HordeSpawner#resetState()} —— 刷怪缓存（含波次表与大叫冷却，v0.2.161）</li>
     *   <li>{@link HordeOmenScheduler#reset()} —— 预兆档位表（v0.2.148 修 #274）</li>
     * </ol>
     * 单机换存档不重启 JVM，必须在这里清干净。**新增静态状态时的复位点请同步补到这里与本列表。**
     */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        HordeBgmScheduler.reset(server); // 单机换世界/服务器重启时清掉上一次的调度状态并掐断残留音乐
        HordeThreatDetector.reset(); // v0.2.86：威胁去抖状态一起清
        // 【v0.1.60 修复 #122】静态计时器必须随服务器启动重置。
        // 单机「退出存档 → 进另一个存档」不会重启 JVM，而新世界 getGameTime() 从 0 起，
        // 残留的 lastScatterTick 会比 nowTick 还大 → nowTick - lastScatterTick 为负 → 永不四散。
        HordeTimer.resetState();
        HordeSpawner.resetState();
        // 【v0.2.148 修 #274】预兆调度器的静态档位表也必须清：单机换存档不重启 JVM，
        // 残留档位会让新世界首个预兆包被去重跳过，黄昏前的雾色渐变与 drone 铺垫整体缺失。
        HordeOmenScheduler.reset();
        ModLog.info("Zombietide server started");
    }

    /**
     * 【v0.2.168 修 #386】僵尸村民被治愈（虚弱药水 + 金苹果）时走
     * {@code ZombieVillager.finishConversion → convertTo(EntityType.VILLAGER)}，
     * **不是** {@code Zombie.convertToZombieType}，因此 {@code ZombieConversionMixin} 拦不到；
     * 也不是死亡，{@code LivingDeathEvent} 也不触发 → 索引留下幽灵条目，
     * 23460 会把它当成「未加载存活」虚高血债。
     * <p>这里订阅 {@code LivingConversionEvent.Post}，凡是「带尸潮标记的实体转化成非尸潮类型」
     * 一律按死亡同款路径清掉全部跟踪。
     */
    @SubscribeEvent
    public static void onLivingConversion(net.minecraftforge.event.entity.living.LivingConversionEvent.Post event) {
        if (event.getEntity().level().isClientSide()) return;
        var outcome = event.getOutcome();
        if (outcome instanceof net.minecraft.world.entity.monster.Zombie
                || outcome instanceof net.minecraft.world.entity.monster.Stray) {
            return;   // 尸潮僵尸之间的转化由 ZombieConversionMixin 处理（会迁移索引）
        }
        HordeSpawner.onHordeZombieDeath(event.getEntity());
    }

    /**
     * 【v0.2.165 修 #322】尸潮僵尸死亡：从持久化索引移除。
     * <p>索引承担「未加载区块的僵尸按存活计」的推断，死亡必须及时清理，否则血债虚高。
     * 只处理服务端（LivingDeathEvent 双端都会触发）。
     */
    @SubscribeEvent
    public static void onLivingDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        HordeSpawner.onHordeZombieDeath(event.getEntity());
    }

    /** 玩家登出：清掉该玩家在音频调度器里的残留条目（v0.2.72）。 */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        HordeBgmScheduler.onPlayerLogout(event.getEntity().getUUID());
        HordeThreatDetector.onPlayerLogout(event.getEntity().getUUID());
        HordeOmenScheduler.onPlayerLogout(event.getEntity().getUUID());
        // 【v0.2.137】权限下发缓存清理
        ModMessages.clearPermissionCache(event.getEntity().getUUID());
    }

    /**
     * 【v0.2.142 修 #227】重生/跨维度后清服务端权限下发缓存。
     * <p>客户端 Clone 事件会把权限重置为「普通玩家」，但服务端 LAST_PERMISSION_SENT
     * 的 key 未变 → refreshPermissions() 直接 return 不重发 → OP 重生后设置页永久无权限。
     * 清掉缓存后下一次 20 tick 刷新会无条件重发。
     */
    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ModMessages.clearPermissionCache(player.getUUID());

        // 【1.20.1 移植】原 AttachmentType 语义 + NeoForge 末地往返自动复制的等价实现。
        // PlayerEvent.Clone 在「死亡重生」与「末地往返」两种场景都会触发（Forge 源码 javadoc：
        // "Either caused by death, or by traveling from the End to the overworld"）。
        // 若只在 isWasDeath() 时复制：末地往返后 waveActive 丢失 → 尸潮中可睡觉；
        // lastTriggerDay 归零 → 同一黄昏可二次触发；waveSeq 脱节。
        // 因此这里无条件复制（两种 clone 场景都要保留尸潮数据）。
        ModAttachments.setPlayerHordeData(player,
                ModAttachments.getPlayerHordeData(event.getOriginal()));
    }

    /** 玩家登入：将当前配置发送给客户端，同步模组天数 */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // 【v0.1.60 修复 #125】配置是「世界级」的，必须从主世界读。
        // 之前用 player.serverLevel()：从下界/末地登录会读到该维度的独立 SavedData
        // （未写过就是默认值），然后 broadcastConfig 把默认值广播给全服，覆盖主世界配置。
        ServerLevel overworld = player.server.getLevel(net.minecraft.world.level.Level.OVERWORLD);
        ServerLevel level = overworld != null ? overworld : player.serverLevel();
        ZombietideConfigData data = ConfigManager.getConfigData(level);
        ZombietideConfig config = data.getConfig();
        ModMessages.broadcastConfig(config);
        // 【v0.2.137】权限是每人不同的，不能随配置广播——单独下发给刚登录的玩家
        ModMessages.sendPermission(player);
        
        // 【调试】打印完整配置信息到日志
        // 【v0.2.144】完整配置快照降为 debug（每次登录 20+ 行会刷屏）；主日志只留一行摘要
        ModLog.info("玩家 {} 已同步尸潮配置（完整快照见 debug 日志）", player.getScoreboardName());
        ModLog.debug("玩家: {} (UUID: {})", player.getScoreboardName(), player.getStringUUID());
        ModLog.debug("--- 玩家尸潮 ---");
        ModLog.debug("  启用: {}, 间隔: {}天, 随机间隔: {}, 间隔范围: {}-{}", 
            config.playerHordeEnabled(), config.playerIntervalDays(), config.playerIntervalRandom(), 
            config.playerIntervalMin(), config.playerIntervalMax());
        ModLog.debug("  数量: {}, 随机数量: {}, 数量范围: {}-{}", 
            config.playerCount(), config.playerCountRandom(), config.playerCountMin(), config.playerCountMax());
        ModLog.debug("  生成半径: {}", config.playerRadius());
        ModLog.debug("--- 村民尸潮 ---");
        ModLog.debug("  启用: {}, 间隔: {}天, 随机间隔: {}, 间隔范围: {}-{}", 
            config.villagerHordeEnabled(), config.villagerIntervalDays(), config.villagerIntervalRandom(), 
            config.villagerIntervalMin(), config.villagerIntervalMax());
        ModLog.debug("  数量: {}, 随机数量: {}, 数量范围: {}-{}", 
            config.villagerCount(), config.villagerCountRandom(), config.villagerCountMin(), config.villagerCountMax());
        ModLog.debug("  生成半径: {}, 警告范围: {}, 禁睡范围: {}", 
            config.villagerRadius(), config.villagerWarningRange(), config.villagerSleepBlockRange());
        ModLog.debug("--- 分批生成 ---");
        ModLog.debug("  批次Tick: {}, 玩家批次大小: {}, 村民批次大小: {}", 
            config.batchTick(), config.batchSize(), config.villagerBatchSize());
        ModLog.debug("--- 世界规则 ---");
        ModLog.debug("  全局上限: {}, 阳光燃烧: {}, 尸潮禁睡: {}, 屏蔽自然生成: {}", 
            config.globalCap(), config.daylightBurn(), config.blockSleep(), config.blockNaturalSpawn());
        ModLog.debug("  血债模式: {}, 血债上限: {}, 僵尸消失秒数: {}", 
            config.debtMode(), config.debtCap(), config.despawnSeconds());
        ModLog.debug("--- 警告设置 ---");
        ModLog.debug("  启用: {}, 标题: {}, 音效: {}", 
            config.warningEnabled(), config.warningTitle(), config.warningSound());
        ModLog.debug("--- HUD设置 ---");
        ModLog.debug("  启用: {}, 显示村民: {}, 位置: {}, 坐标: ({},{}), 村民坐标: ({},{})", 
            config.hudEnabled(), config.showVillagerHorde(), config.hudPosition(), 
            config.hudX(), config.hudY(), config.villagerHordeX(), config.villagerHordeY());
        ModLog.debug("  缩放: 玩家{}x 村民{}x, 粗体: 玩家{} 村民{}", 
            config.hudScale(), config.villagerHordeScale(), config.hudBold(), config.villagerHordeBold());
        ModLog.debug("  村民显示距离: {}, 最大显示数: {}", 
            config.villagerHordeDisplayRange(), config.villagerHordeMaxEntries());
        
        // 【面板开关对齐】客户端 infoOverlayEnabled 是静态字段：单机退主菜单再进存档时它仍是 true，
        // 而服务端记录的开关会随登录清空。若不主动下发一次 false，两边状态会反相，
        // 玩家想关面板时第一次 toggle 反而会发 enable=true（要按两次）。这里强制归零，保证两边一致。
        ZombietideCommands.resetOverlayState(player.getUUID());
        ModMessages.sendInfoOverlay(player, false);
        // 【v0.2.139】顺序调整：先对账再首次下发，避免登录瞬间下发残留 waveActive=true。
        // 对账内部也会对「被它改过状态的玩家」重发一次（幂等），保证跨天残留彻底清除。
        HordeSpawner.reconcileStaleWaves(level, config);
        // 同步玩家 HUD 状态（modDay / 尸潮日 / 进行中 / 血债 / 全局统计）
        HordeTimer.syncPlayerHudState(level, config, player);
        // 【BUG3 修复】同步附近村民的模组天数给新登录玩家，确保 HUD 立即显示实时村民状态。
        // 数据源与周期广播保持一致：优先读 VillagerScheduleData（权威），附件只是运行时镜像；
        // 只在调度表缺条目时回退附件，避免两处读不同来源导致 HUD 数值打架。
        VillagerScheduleData joinSchedule = level.getDataStorage().computeIfAbsent(
                VillagerScheduleData::load, VillagerScheduleData::new, VillagerScheduleData.ID);
        for (var entity : level.getEntities().getAll()) {
            if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
            if (entity instanceof net.minecraft.world.entity.npc.Villager villager) {
                if (player.distanceToSqr(villager) <= 128.0 * 128.0) {
                    var sched = joinSchedule.getScheduleOrNull(villager.getUUID());
                    var fallback = ModAttachments.getVillagerHordeData(villager);
                    int vModDay = sched != null ? sched.modDay() : fallback.modDay();
                    int vLastTrigger = sched != null ? sched.lastTriggerDay() : fallback.lastTriggerDay();
                    boolean vActive = sched != null ? sched.waveActive() : fallback.waveActive();
                    ModMessages.sendVillagerModDay(player, villager.getUUID(),
                            ModMessages.extractVillagerRegistryKey(villager),
                            vModDay,
                            villager.getX(), villager.getY(), villager.getZ(),
                            vActive,
                            HordeTimer.isHordeDay(villager.getUUID(), vModDay, vLastTrigger, config, true, level.getDayTime()),
                            HordeTimer.hordeProgress(villager.getUUID(), vModDay, vLastTrigger, config, true, level.getDayTime()),
                            HordeTimer.isHordeDay(villager.getUUID(), vModDay, vLastTrigger, config, true));
                }
            }
        }
    }

    /** 实体加入世界：为玩家和村民初始化尸潮附件（backfill 现有实体） */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        ServerLevel level = (ServerLevel) event.getLevel();
        int currentWorldDay = (int)(level.getDayTime() / 24000L);
        if (event.getEntity() instanceof Player player) {
            var data = ModAttachments.getPlayerHordeData(player);
            // 新玩家 modDay 直接 = 当前游戏日
            com.enik.zombietide.attachments.ModAttachments.setPlayerHordeData(player,
                    new PlayerHordeData(currentWorldDay, data.lastTriggerDay(), data.waveCount(), data.waveActive()));
            // 注册到血债表：老存档玩家首次登录时补注册，否则结算时会被当成村民跳过（isKnown=false）
            if (level.getServer() != null) {
                com.enik.zombietide.config.PlayerDebtData.get(level.getServer().overworld()).register(player.getUUID());
            }
            ModLog.info("玩家 {} 进入世界（登录/换维度），modDay 对齐为当前游戏日={}", player.getScoreboardName(), currentWorldDay);
        } else if (event.getEntity() instanceof net.minecraft.world.entity.Mob mob
                && (mob instanceof net.minecraft.world.entity.monster.Zombie
                    || mob instanceof net.minecraft.world.entity.monster.Stray)) {
            // 【重启恢复】尸潮僵尸重注册：重启后 hordeZombieUuids / scatteringZombies 清空，
            // 已生成的僵尸既不被四散清理也不锁定目标（Goal 不持久化），会变成孤儿。
            // 这里按 NBT 标记重新纳入追踪集合并重注入 AI。
            net.minecraft.nbt.CompoundTag tag = mob.getPersistentData();
            if (tag.hasUUID("zombietide_horde_target")) {
                UUID zombieUuid = mob.getUUID();
                UUID targetId = tag.getUUID("zombietide_horde_target");
                // 【v0.2.202 修 #511】配置/四散窗口/追踪时间都以主世界为准：与村民分支（#375）及 mixin（#502）同口径。
                // 否则被传送到下界/末地的尸潮僵尸会读到该维度独立的默认配置（despawnSeconds 等），误判四散窗口。
                ServerLevel worldLevel = level.getServer() != null ? level.getServer().overworld() : level;
                // 【v0.1.63 修复 #179】上一个 23460 结算时该僵尸所在区块未加载，
                // 现在区块加载了就立即清掉，不再 retrack 进四散集合等下一个 23460。
                if (HordeSpawner.consumePendingDespawn(zombieUuid)) {
                    event.setCanceled(true);
                    // 【v0.2.166 修复查A】discard 前清索引：实体被取消加入且不再存在，
                    // 残留索引会被结算当成「未加载存活」虚高血债。
                    HordeSpawner.removeZombieIndex(zombieUuid, worldLevel);
                    mob.discard();
                    return;
                }
                int state = tag.getInt("zombietide_state");
                // pending 集合随服务器重启丢失：state==1 只应存在于当天的四散窗口内，
                // 已过窗口却仍是 state==1，说明是上一轮 23460 漏清的残留。
                if (state == 1 && !HordeSpawner.isInScatterWindow(worldLevel)) {
                    event.setCanceled(true);
                    // 【v0.2.166 修复查A】同上：过窗口的 state=1 残留被取消加入，索引也要清
                    HordeSpawner.removeZombieIndex(zombieUuid, worldLevel);
                    mob.discard();
                    return;
                }
                HordeSpawner.retrackZombie(worldLevel, zombieUuid, state);
                var config = ConfigManager.getConfigData(worldLevel).getConfig();
                com.enik.zombietide.horde.HordeZombieBehavior.apply(mob, targetId, config);
                HordeSpawner.noteScatterTarget(zombieUuid, targetId);
            }
        } else if (event.getEntity() instanceof Villager villager) {
            // 村民加载时：从调度表恢复数据，并把 modDay 对齐为当前游戏日（modDay = gameDay 铁律）
            // 【v0.2.168 修 #375】调度表是主世界 SavedData，必须用 overworld：
            // 用实体所在维度会在异维度写出孤儿表（永不推进也永不清理），
            // 而所有读取点（HordeTimer / HordeSpawner / ModMessages）都固定读主世界。
            ServerLevel scheduleLevel = level.getServer() != null ? level.getServer().overworld() : level;
            int scheduleWorldDay = (int) (scheduleLevel.getDayTime() / 24000L);
            VillagerScheduleData schedule = scheduleLevel.getDataStorage().computeIfAbsent(
                    VillagerScheduleData::load, VillagerScheduleData::new, VillagerScheduleData.ID);
            // touch 同时刷新 lastSeenDay（村民确实加载了），供调度表陈旧条目清理使用
            VillagerScheduleData.ScheduleEntry sched = schedule.touch(villager.getUUID(), scheduleWorldDay);
            if (sched.modDay() != scheduleWorldDay) {
                // 调度表滞后（区块长时间未加载）→ 同步为当前 gameDay
                // 【v0.2.168 修 #357】必须用 6 参构造保留 waveSeq（4 参会把它归零，
                // 村民 wave_id 会与上一轮撞号）。
                sched = new VillagerScheduleData.ScheduleEntry(
                        scheduleWorldDay, sched.lastTriggerDay(), sched.waveCount(), sched.waveActive(),
                        -1, sched.waveSeq());
                schedule.put(villager.getUUID(), sched);
            }
            com.enik.zombietide.attachments.ModAttachments.setVillagerHordeData(villager,
                    new VillagerHordeData(
                            sched.modDay(), sched.lastTriggerDay(), sched.waveCount(),
                            sched.waveActive(), sched.waveSeq()
                    ));
        }
    }

    /** 每 tick：驱动尸潮刷怪引擎 + 尸潮时机检测 + BGM 调度 + 村民模组天数周期性广播（每 20 tick = 1 秒） */
    private static int villagerModDayBroadcastTick = 0;

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        // 1.20.1 的 ServerTickEvent 每 tick 触发两次（START/END）；1.21 的 ServerTickEvent.Post 只有一次。
        // 不挡 START 会让下面所有逻辑（刷怪批次、计时、威胁去抖、BGM 调度、广播）都跑 2 倍速。
        if (event.phase != TickEvent.Phase.END) return;
        net.minecraft.server.MinecraftServer server = event.getServer();
        if (server == null) return;
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) return;

        ZombietideConfigData data = ConfigManager.getConfigData(overworld);
        // 推进计时与触发判定
        HordeTimer.onServerTick(overworld, data.getConfig());
        // 分批刷怪
        HordeSpawner.update(overworld, data.getConfig());

        // 尸潮威胁检测（v0.2.207）：被任意活跃尸潮僵尸锁定 → 威胁态（不限距离）；强度按附近 64 格僵尸数换算（3 秒去抖）
        HordeThreatDetector.onServerTick(overworld, data.getConfig(), overworld.getGameTime());

        // 【v0.2.137】权限实时刷新：op/deop 后每 20 tick 比对一次，变化才发包
        if (overworld.getGameTime() % 20L == 0L) {
            ModMessages.refreshPermissions();
        }

        // 定制背景音乐调度（drone 由威胁态驱动，v0.2.86）
        HordeBgmScheduler.onServerTick(overworld, data.getConfig());

        // 尸潮预兆调度（黄昏前天色渐变 + 极低音量 drone 铺垫，v0.2.78）
        HordeOmenScheduler.onServerTick(overworld, data.getConfig(), overworld.getGameTime());

        // 周期性广播村民模组天数给客户端（每 20 tick = 1 秒），确保 HUD 村民尸潮信息实时刷新
        villagerModDayBroadcastTick++;
        if (villagerModDayBroadcastTick >= 20) {
            villagerModDayBroadcastTick = 0;
            ModMessages.broadcastAllVillagerModDays();
        }
    }

    /** 注册管理命令 /zombietide（游戏总线事件，权限 level 2） */
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ZombietideCommands.register(event.getDispatcher());
    }

    /**
     * 禁睡提示文案轮换（v0.2.70）。
     * <p>每次点床都弹是**有意的**——反复被拒等于反复确认「你被困住了」，是压迫感的一部分；
     * 但同一句话看三遍就出戏，所以从 {@code zombietide.sleep.blocked.1..12} 里随机取。
     * 文案全部场景无关（不提门/窗/墙/火把/方位），树上、矿洞、野外、村民家都成立。
     */
    private static net.minecraft.network.chat.Component randomSleepBlockedMessage() {
        int i = 1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(SLEEP_BLOCKED_VARIANTS);
        return net.minecraft.network.chat.Component
                .translatable("zombietide.sleep.blocked." + i)
                .withStyle(net.minecraft.ChatFormatting.RED);
    }

    /** 禁睡文案变体数量，与语言文件中的 {@code zombietide.sleep.blocked.1..N} 一一对应 */
    private static final int SLEEP_BLOCKED_VARIANTS = 12;

    @SubscribeEvent
    public static void onCanPlayerSleep(PlayerSleepInBedEvent event) {
        // 只在主世界处理
        if (event.getEntity().level() == null || event.getEntity().level().dimension() != Level.OVERWORLD) return;

        ServerLevel level = (ServerLevel) event.getEntity().level();
        ZombietideConfigData data = ConfigManager.getConfigData(level);
        ZombietideConfig config = data.getConfig();

        if (!config.blockSleep()) return;

        ServerPlayer player = (ServerPlayer) event.getEntity();

        // 检查玩家尸潮：如果该玩家正在波次中，禁止睡眠
        var playerHordeData = ModAttachments.getPlayerHordeData(player);
        if (config.playerHordeEnabled() && playerHordeData.waveActive()) {
            event.setResult(net.minecraft.world.entity.player.Player.BedSleepingProblem.NOT_POSSIBLE_NOW);
            player.sendSystemMessage(randomSleepBlockedMessage());
            return;
        }

        // 检查村民尸潮：如果玩家在有波次的村民范围内，禁止睡眠
        if (config.villagerHordeEnabled()) {
            double range = config.villagerSleepBlockRange();
            for (var entity : level.getEntities().getAll()) {
                if (entity == null) continue;  // getAll() 在实体并发 discard 时可能返回 null
                if (!(entity instanceof Villager villager)) continue;
                var villagerHordeData = ModAttachments.getVillagerHordeData(villager);
                if (villagerHordeData.waveActive() && player.distanceToSqr(villager) <= range * range) {
                    event.setResult(net.minecraft.world.entity.player.Player.BedSleepingProblem.NOT_POSSIBLE_NOW);
                    player.sendSystemMessage(randomSleepBlockedMessage());
                    return;
                }
            }
        }
    }

    /** 自然生成拦截：开启 blockNaturalSpawn 时，拦截自然刷新的僵尸类实体
     * 使用 MobSpawnEvent.SpawnPlacementCheck（在生成规则检查阶段拦截）
     * 注意：世界生成时 event.getLevel() 可能是 WorldGenRegion 而非 ServerLevel，需先 instanceof 检查 */
    @SubscribeEvent
    public static void onSpawnPlacementCheck(MobSpawnEvent.SpawnPlacementCheck event) {
        net.minecraft.world.level.ServerLevelAccessor level = event.getLevel();
        if (level.isClientSide()) return;
        if (!(level instanceof ServerLevel serverLevel)) return;

        // 【v0.1.61 修复 #139】配置是「世界级」的，必须从主世界读。
        // 之前用 serverLevel（事件所在维度），在下界/末地会读到该维度的独立 SavedData。
        ServerLevel overworld = serverLevel.getServer().getLevel(net.minecraft.world.level.Level.OVERWORLD);
        ZombietideConfigData data = ConfigManager.getConfigData(
                overworld != null ? overworld : serverLevel);
        ZombietideConfig config = data.getConfig();

        if (!config.blockNaturalSpawn()) return;

        // 仅拦截自然生成
        if (event.getSpawnType() != MobSpawnType.NATURAL) return;

        // 检查实体类型：僵尸、尸壳、溺尸、僵尸村民
        EntityType<?> type = event.getEntityType();
        if (type == EntityType.ZOMBIE || type == EntityType.HUSK ||
            type == EntityType.DROWNED || type == EntityType.ZOMBIE_VILLAGER) {
            // 拦截自然生成
            // 1.20.1 的 SpawnPlacementCheck 是 @HasResult 的普通 Event（1.21 才有独立 Result.FAIL）
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }
}
