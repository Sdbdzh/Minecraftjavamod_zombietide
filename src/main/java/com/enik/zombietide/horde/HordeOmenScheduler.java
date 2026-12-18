package com.enik.zombietide.horde;

import com.enik.zombietide.attachments.ModAttachments;
import com.enik.zombietide.attachments.PlayerHordeData;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.network.ModMessages;
import com.enik.zombietide.sound.ModSounds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 尸潮预兆调度（v0.2.78）：黄昏前让世界"一点点不对劲"，而非触发瞬间才全开。
 * <p>
 * 判定（每 20 tick 评估一次）：
 * <ul>
 *   <li>今天是不是尸潮日——用{@link HordeTimer#isHordeDay(UUID,int,int,ZombietideConfig,boolean)} 5 参绕过窗口版；
 *       6 参版只在 13000~14000 返回 true，白天恒 false，不能用来判预兆。</li>
 *   <li>时刻窗口：dayPhase ∈ [12000, 13000]，即黄昏前约 1 小时（MC 1 游戏小时 = 1000 tick）；
 *       强度从 0.30 线性升到 1.0。<b>v0.2.171 起</b> 13000~14000「该触发但还没触发」的空窗
 *       <b>保持 1.0</b>（原来直接归零会让雾在触发窗口起点突然消失、再由威胁态重新爬升 → 跳变）；
 *       波次一旦触发（waveActive）才归零，由事件层接管。</li>
 *   <li>只给主世界、非和平、warningEnabled 的玩家；村民与旁观玩家不参与。</li>
 * </ul>
 * 强度只在变化时下发（量化到 0.05 一档，约每秒最多一次），不每 tick 发包。
 * 预兆期用极低音量播一次 drone 作听觉铺垫（0.12，远低于波次期的 0.25 事件层 / 0.55 威胁态两档），
 * 不循环、不持续——避免与波次期 drone 叠加。
 */
public final class HordeOmenScheduler {

    /** 尸潮日白天基础强度（v0.2.81 改回 0：正常白天 DAY X 保持白色，
     *  只在黄昏前 1 小时的预兆期才开始渐变——用户实测白天黄色提示观感不好）。 */
    private static final float DAYTIME_BASE_STRENGTH = 0.0F;
    /** 预兆窗口起点：黄昏前约 1 小时（12000 = 日落开始） */
    private static final long OMEN_START_PHASE = 12000L;
    /** 预兆窗口终点：黄昏触发窗口起点 */
    private static final long OMEN_END_PHASE = 13000L;
    /** 强度量化档数（0.05 一档），减少发包 */
    private static final int STRENGTH_STEPS = 20;
    /** 预兆 drone 音量：远低于波次期（0.25 事件层 / 0.55 威胁态两档），只作铺垫 */
    private static final float OMEN_DRONE_VOLUME = 0.12F;

    /** 玩家 UUID -> 上次下发的强度档位（0~20），用于去重 */
    private static final Map<UUID, Integer> LAST_STRENGTH_STEP = new HashMap<>();
    /** 玩家 UUID -> 预兆 drone 已在哪个档位播过（避免每个档位都重播） */
    private static final Map<UUID, Integer> DRONE_PLAYED_STEP = new HashMap<>();

    /** 由 ZombietideServerEvents.onServerTick 每 tick 调用，内部 20 tick 节流。 */
    public static void onServerTick(ServerLevel overworld, ZombietideConfig config, long tickCount) {
        if (tickCount % 20L != 0L) return;
        MinecraftServer server = overworld.getServer();
        if (server == null) return;

        long phase = Math.floorMod(overworld.getOverworldClockTime(), 24000L);
        boolean inWindow = phase >= OMEN_START_PHASE && phase < OMEN_END_PHASE;
        // 预兆窗口内强度从 0.30 线性升到 1.0（暗红→亮红 + 雾色渐变 + drone 铺垫）。
        // 0.30 起点是有意的：预兆一开始就要能被感知到，若从 0 起开头几乎无效果。
        // v0.2.81 起白天基础强度改为 0（DAYTIME_BASE_STRENGTH=0.0）：白天黄色观感差，用户反馈后回退。
        // 【v0.2.171】13000~14000「该触发但还没触发」的空窗保持 1.0：
        // 原来这里直接归零，预兆期积累的雾会在触发窗口起点突然消失、再由威胁态重新爬升 → 雾有跳变。
        // 波次一旦触发（waveActive），eligible 变 false → effectiveStep 归零，由事件层接管，数值连续。
        boolean inHoldWindow = phase >= OMEN_END_PHASE && phase < 14000L;
        float rawStrength = inWindow
                ? 0.30F + 0.70F * (float) (phase - OMEN_START_PHASE) / (float) (OMEN_END_PHASE - OMEN_START_PHASE)
                : (inHoldWindow ? 1.0F : DAYTIME_BASE_STRENGTH);
        int step = Math.round(rawStrength * STRENGTH_STEPS);
        boolean inDuskWindow = inWindow;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();

            // 波次进行中：预兆无意义（drone 已由 BGM 调度器接管），清状态并归零
            PlayerHordeData data = ModAttachments.getPlayerHordeData(player);
            boolean eligible = config.warningEnabled()
                    && !player.isSpectator()   // 【v0.2.161 修 #303】与类注释一致：旁观玩家不参与预兆
                    && !player.isCreative()    // 【v0.2.209】创造同样不参与氛围（预兆雾/血月渐变/预兆低鸣）
                    && !data.waveActive()
                    && player.level().dimension() == Level.OVERWORLD
                    && player.level().getDifficulty() != Difficulty.PEACEFUL;

            // 是否今天是该玩家的尸潮日（绕过窗口，只看日历/间隔）
            boolean hordeDayToday = eligible && HordeTimer.isHordeDay(
                    id, data.modDay(), data.lastTriggerDay(), config, false);
            int effectiveStep = hordeDayToday ? step : 0;

            Integer last = LAST_STRENGTH_STEP.get(id);
            if (last != null && last == effectiveStep) continue;

            LAST_STRENGTH_STEP.put(id, effectiveStep);
            ModMessages.sendOmen(player, effectiveStep / (float) STRENGTH_STEPS);

            // 只在「曾经处于黄昏预兆态」时处理退出，避免波次期每 tick 误停刚起播的波次 drone。
            // 白天基础强度为 0，不播 drone；只有进入黄昏预兆窗口才铺垫。
            boolean wasInDuskOmen = last != null && last > Math.round(DAYTIME_BASE_STRENGTH * STRENGTH_STEPS);
            // 【v0.2.168 修 #341】预兆铺垫用的是同一个 horde_drone，必须受「尸潮背景音乐」开关控制：
            // 另两条 drone 入口（HordeThreatDetector / HordeBgmScheduler）都判了 hordeBgmSound，
            // 只有这里漏了——关掉背景音乐后预兆期仍会响，且玩家没有开关能单独静音它。
            if (hordeDayToday && inDuskWindow && config.hordeBgmSound()) {
                Integer played = DRONE_PLAYED_STEP.get(id);
                if (played == null) {
                    // 【v0.2.162 修 #305】预兆铺垫同样是 drone，必须绑定玩家跟随移动
                    // （坐标版会钉在起播点，玩家一动就按 16 格衰减消失）。
                    ModSounds.playDroneForPlayer(player, OMEN_DRONE_VOLUME);
                    DRONE_PLAYED_STEP.put(id, effectiveStep);
                }
            } else if (wasInDuskOmen) {
                DRONE_PLAYED_STEP.remove(id);
                // 离开黄昏窗口：掐掉可能仍在播的极低音量 drone，避免残留到波次期
                ModSounds.stopDroneForPlayer(player);
            }
        }
    }

    /** 波次开始时调用：清掉该玩家的预兆状态，避免波次结束后残留旧档位。 */
    public static void onHordeStart(UUID playerId) {
        LAST_STRENGTH_STEP.remove(playerId);
        DRONE_PLAYED_STEP.remove(playerId);
    }

    /** 【v0.2.169 修 #383】无差别清空**全体玩家**的预兆档位与 drone 标记（服务器启动/换世界时调用）。
     *  <p>单个玩家登出请用紧邻的 {@link #onPlayerLogout(UUID)}。 */
    public static void reset() {
        LAST_STRENGTH_STEP.clear();
        DRONE_PLAYED_STEP.clear();
    }

    public static void onPlayerLogout(UUID playerId) {
        LAST_STRENGTH_STEP.remove(playerId);
        DRONE_PLAYED_STEP.remove(playerId);
    }
}
