package com.enik.zombietide.horde;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.network.ModMessages;
import com.enik.zombietide.sound.ModSounds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 尸潮威胁检测：统一的氛围/音频判定入口。
 * <p>
 * <b>【v0.2.207】威胁态 = 玩家正被任意活跃尸潮僵尸锁定</b>（{@code mob.getTarget() == 玩家}，
 * state==0；<b>不限距离、不限尸潮类型</b>——村民尸潮的僵尸把你当目标同样算）。只是「附近有尸潮僵尸」
 * 不再触发氛围：安全旁观者不需要氛围（回归 v0.2.86 的原设计）。
 * <p>
 * <b>强度 = 玩家附近 64 格内的活跃尸潮僵尸数量</b>（不限触发者、不看目标，只认 horde 标记 + state==0）。
 * 映射曲线为渐近式 {@code strength = count / (count + 32)}，<b>不设上限</b>：
 * 1 只≈0.03、32 只=0.5、64 只≈0.67、128 只≈0.8，永不达到 1.0。
 * 被远距离锁定（64 格内没有僵尸）时威胁态已激活、强度为 0：低鸣等「威胁态」效果立即生效，
 * 雾/红边等按强度变化的要等僵尸进入 64 格才浮现。
 * <p><b>去抖</b>：每 20 tick 采样一次，用连续计数——连续 {@link #DEBOUNCE_SAMPLES} 次（3 秒）
 * 判定「被锁定」才激活，连续 3 秒「没被锁定」才关闭。
 * <p>状态只在内存，每 20 tick 评估一次；发包只在状态**变化**时，不每 tick 刷。
 */
public final class HordeThreatDetector {

    /** 评估间隔（tick）：20 = 1 秒 */
    private static final int EVAL_INTERVAL = 20;
    /** 连续多少次评估才算状态翻转：3 次 = 3 秒 */
    private static final int DEBOUNCE_SAMPLES = 3;
    /** 去抖计数器，范围 [-DEBOUNCE_SAMPLES, +DEBOUNCE_SAMPLES] */
    private static final Map<UUID, Integer> DEBOUNCE = new HashMap<>();
    /** 玩家 UUID -> 当前威胁是否激活（权威状态） */
    private static final Map<UUID, Boolean> ACTIVE = new HashMap<>();
    /** 玩家 UUID -> 上次下发的强度（避免重复发包） */
    private static final Map<UUID, Float> LAST_STRENGTH = new HashMap<>();

    private HordeThreatDetector() {
    }

    /** 由 ZombietideServerEvents.onServerTick 每 tick 调用，内部 20 tick 节流。 */
    public static void onServerTick(ServerLevel overworld, ZombietideConfig config, long tickCount) {
        if (tickCount % EVAL_INTERVAL != 0L) return;
        MinecraftServer server = overworld.getServer();
        if (server == null) return;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();

            // 只认主世界、非和平、非创造/旁观
            boolean eligible = player.level().dimension() == Level.OVERWORLD
                    && player.level().getDifficulty() != Difficulty.PEACEFUL
                    && !player.isCreative() && !player.isSpectator();
            int nearby = eligible ? countNearbyHordeZombies(overworld, player) : 0;
            // 【v0.2.207】威胁态触发条件：被任意活跃尸潮僵尸锁定（不限距离、不限尸潮类型）
            int targeting = eligible ? countTargetingHordeZombies(overworld, player) : 0;
            // 【v0.2.122】不设封顶数量：渐近曲线 strength = count/(count+32)
            // 1只≈0.03  10只≈0.24  32只=0.5  64只≈0.67  128只≈0.8  256只≈0.89
            // 僵尸越多红边越深，但永不突兀"满"，也没有硬上限。
            float strength = nearby / (float) (nearby + 32);

            // 去抖：连续 N 次「被锁定」才激活，连续 N 次「没被锁定」才关闭（强度由客户端平滑插值）
            int counter = DEBOUNCE.getOrDefault(id, 0);
            counter = targeting > 0 ? Math.min(DEBOUNCE_SAMPLES, counter + 1)
                                    : Math.max(-DEBOUNCE_SAMPLES, counter - 1);
            DEBOUNCE.put(id, counter);

            boolean current = Boolean.TRUE.equals(ACTIVE.get(id));
            boolean next = current;
            if (!current && counter >= DEBOUNCE_SAMPLES) next = true;
            else if (current && counter <= -DEBOUNCE_SAMPLES) next = false;
            // 【v0.2.168 修 #364】翻转后必须把计数器归零：否则从 +3 走到 -3 要 6 次采样，
            // 「威胁解除」实际要 6 秒才生效（注释与设计文档都写 3 秒）。
            if (next != current) {
                counter = 0;
                DEBOUNCE.put(id, counter);
            }

            // 发包：强度变化超过阈值才发（避免每 tick 刷包），状态翻转时必发
            Float lastSent = LAST_STRENGTH.get(id);
            boolean flipped = next != current;
            boolean changed = flipped || lastSent == null || Math.abs(lastSent - strength) >= 0.05F;
            if (!changed) continue;
            ACTIVE.put(id, next);
            LAST_STRENGTH.put(id, strength);
            ModMessages.sendThreat(player, next ? strength : 0.0F);

            // 【v0.2.142 修 #226】音频只绑状态翻转边沿（强度漂移不重播，避免叠音）。
            // 【v0.2.171】起播/停止/音量全部移交 HordeBgmScheduler 统一管理：
            // 原来这里起播 + 登记、BgmScheduler 看到 null 又起播 → 双播；
            // 且事件层（波次进行中、僵尸还在远处）需要 BgmScheduler 独立判定，这里不该再插手音频。
            if (!flipped) continue;
            if (next) {
                ModLog.debug("[威胁] 玩家 {} 被 {} 只活跃尸潮僵尸锁定（附近 64 格 {} 只），氛围激活",
                        player.getScoreboardName(), targeting, nearby);
            } else {
                ModLog.debug("[威胁] 玩家 {} 威胁解除，氛围关闭", player.getScoreboardName());
            }
        }
    }

    /**
     * 【v0.2.121】统计玩家附近 64 格内的活跃尸潮僵尸数（不限触发者）。
     * <p>遍历 {@code hordeZombieUuids}（O(尸潮僵尸数)）；只认 state==0 的活跃僵尸。
     * 这是威胁「强度」的换算来源（v0.2.207 起不再决定威胁态开关）。
     */
    private static int countNearbyHordeZombies(ServerLevel level, ServerPlayer player) {
        int count = 0;
        double maxDistSq = 64.0 * 64.0;
        for (UUID zombieUuid : HordeSpawner.getHordeZombieIds()) {
            var entity = level.getEntity(zombieUuid);
            if (!(entity instanceof Mob mob) || !mob.isAlive()) continue;
            if (mob.getPersistentData().getIntOr(HordeSpawner.hordeStateKey(), 0) != 0) continue;
            if (mob.distanceToSqr(player) <= maxDistSq) count++;
        }
        return count;
    }

    /**
     * 【v0.2.207】统计当前把该玩家当作攻击目标的活跃尸潮僵尸数（不限距离、不限尸潮类型）。
     * <p>威胁态的触发条件：任意活跃尸潮僵尸（state==0）的 {@code mob.getTarget()} == 该玩家。
     * 玩家尸潮的僵尸在出生时就会锁定触发者；村民尸潮的僵尸默认锁村民，只有在兜底选敌 / 反击 /
     * 被玩家挡住时才会把玩家当目标——只有这种情况才算「玩家被索敌」。
     */
    private static int countTargetingHordeZombies(ServerLevel level, ServerPlayer player) {
        int count = 0;
        UUID playerId = player.getUUID();
        for (UUID zombieUuid : HordeSpawner.getHordeZombieIds()) {
            var entity = level.getEntity(zombieUuid);
            if (!(entity instanceof Mob mob) || !mob.isAlive()) continue;
            if (mob.getPersistentData().getIntOr(HordeSpawner.hordeStateKey(), 0) != 0) continue;
            LivingEntity target = mob.getTarget();
            if (target != null && playerId.equals(target.getUUID())) count++;
        }
        return count;
    }

    /** 玩家是否处于威胁态（供其它系统查询） */
    public static boolean isThreatened(UUID playerId) {
        return Boolean.TRUE.equals(ACTIVE.get(playerId));
    }

    /** 玩家登出/换世界时清状态 */
    public static void onPlayerLogout(UUID playerId) {
        ACTIVE.remove(playerId);
        DEBOUNCE.remove(playerId);
        LAST_STRENGTH.remove(playerId);
    }

    /** 服务器启动/清场时全清。
     *  <p>【v0.2.92】带 server 时还要给所有在线玩家下发强度 0——
     *  否则客户端 threatTarget 仍是 1，雾/视距/暗角会一直挂着（服务端状态清了但客户端不知道）。 */
    public static void reset(net.minecraft.server.MinecraftServer server) {
        ACTIVE.clear();
        DEBOUNCE.clear();
        LAST_STRENGTH.clear();
        if (server != null && server.getPlayerList() != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ModMessages.sendThreat(player, 0.0F);
            }
        }
    }

    /** 无 server 上下文时的退化版本（只清服务端内存状态）。 */
    public static void reset() {
        reset(null);
    }
}
