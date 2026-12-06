package com.enik.zombietide.horde;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.sound.ModSounds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 尸潮音频调度：**持续低频 drone + 出生叫声**两层。
 * <p>
 * v0.2.70 起拆成两条独立音轨：
 * <ul>
 *   <li><b>drone（底层）</b>：{@link ModSounds#HORDE_DRONE}，进入波次立即播放，
 *       素材约 3 分 42 秒，到点重播一次实现近似无缝循环（MC 的 SoundEvent 无原生 loop）。
 *       音量 0.35，作为持续压迫底噪，不抢叫声。</li>
 *   <li><b>叫声</b>：{@link ModSounds#HORDE_CALL} 的 5 段变体，由 {@code HordeSpawner.maybePlaySpawnCall()}
 *       在僵尸出生时以 50% 概率触发（3 秒冷却），按生成坐标发包；受「僵尸出生叫声」独立开关控制。</li>
 * </ul>
 * 两条音轨用不同的 ResourceLocation，停止包互不误伤；波次结束时一起停。
 * <p>
 * drone 由**威胁态**驱动（v0.2.86 起）：玩家 64 格内存在 state==0 的活跃尸潮僵尸即播放，
 * <b>不限触发者、不限玩家尸潮还是村民尸潮</b>；叫声只在僵尸出生时按坐标广播给生成半径内玩家。
 * 调度状态仅存在于内存，不写入存档。
 */
public final class HordeBgmScheduler {

    /** drone 是底噪，音量压低，避免盖住叫声与游戏音效 */
    private static final float DRONE_VOLUME = 0.35F;
    /** drone 素材实际 221.786 秒，重播周期取 223 秒（留约 1.2 秒静音间隙）。
     *  <p>历史：v0.2.71 用 221-2=219 秒重播 → 与尾部重叠 2.8 秒发浑；
     *  v0.2.72 改成 222-1=221 秒 → 仍重叠 0.786 秒（注释却写"不重叠"，失实）。
     *  v0.2.75 取消提前量、周期取 223 秒：宁可留 1.2 秒安静（符合"沉默是武器"），
     *  也不让两段低频叠加发浑。 */
    private static final int DRONE_DURATION_TICKS = 223 * 20;
    private static final int DRONE_REPLAY_LEAD_TICKS = 0;

    /** 玩家 UUID -> drone 下一次重播的服务端 tick */
    private static final Map<UUID, Long> DRONE_REPLAY_TICK = new HashMap<>();

    /**
     * 【v0.2.142 修 #226】ThreatDetector 起播 drone 后登记到期时间，
     * 避免本调度器在同一 tick 看到 null 又起播一次（激活瞬间双播）。
     */
    public static void markDroneStarted(UUID playerId, long now) {
        DRONE_REPLAY_TICK.put(playerId, now + DRONE_DURATION_TICKS - DRONE_REPLAY_LEAD_TICKS);
    }

    private HordeBgmScheduler() {
    }

    /** 由 ZombietideServerEvents.onServerTick 每 tick 调用。
     *  <p>v0.2.86：drone 判定源从 waveActive 改为 {@link HordeThreatDetector#isThreatened(UUID)}
     *  ——玩家/村民尸潮统一口径。v0.2.121 起威胁态口径是「<b>附近 64 格内存在活跃尸潮僵尸</b>」，
     *  **不是**「正被锁定」：站在村民尸潮旁边的旁观玩家同样听得到（与本文件类注释一致）。 */
    public static void onServerTick(ServerLevel overworld, ZombietideConfig config) {
        MinecraftServer server = overworld.getServer();
        if (server == null) return;
        // 【v0.2.148 修 #272】必须用世界时间：markDroneStarted 写入的是 getGameTime()，
        // 而 getTickCount() 每次 JVM 启动从 0 开始，两者不同源——
        // 旧存档里 gameTime 远大于 tickCount，droneNext 永不可达 → 播完 223 秒后彻底静音。
        long now = overworld.getGameTime();

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            // 【v0.2.169 修 #342】主世界守卫：与视觉侧 ZombietideAtmosphere.inOverworld 同口径。
            // 威胁态有 3 秒去抖，玩家切到下界/末地后 ACTIVE 仍为 true 最多 3 秒，
            // 期间这里会继续在异维度播放 drone / 静默原版音乐（文档一直声称有守卫，实际没有）。
            boolean threatened = player.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                    && HordeThreatDetector.isThreatened(id);

            if (!threatened) {
                if (DRONE_REPLAY_TICK.remove(id) != null) {
                    ModSounds.stopDroneForPlayer(player);
                }
                continue;
            }

            // 威胁态：drone 到点重播（首次播放在 ThreatDetector 激活时已做）。
            // 原版音乐由 ThreatDetector 激活时静默一次；这里每 20 tick 补停，
            // 防止 MusicManager 在 nextSongDelay 到期后自己起播。
            if (now % 20L == 0L) {
                ModSounds.stopVanillaMusic(player);
            }
            if (config.hordeBgmSound()) {
                Long droneNext = DRONE_REPLAY_TICK.get(id);
                if (droneNext == null) {
                    ModSounds.playDroneForPlayer(player, DRONE_VOLUME);   // 【v0.2.162 修 #305】绑定玩家，跟随移动
                    DRONE_REPLAY_TICK.put(id, now + DRONE_DURATION_TICKS - DRONE_REPLAY_LEAD_TICKS);
                } else if (now >= droneNext) {
                    ModSounds.playDroneForPlayer(player, DRONE_VOLUME);   // 【v0.2.162 修 #305】绑定玩家，跟随移动
                    DRONE_REPLAY_TICK.put(id, now + DRONE_DURATION_TICKS - DRONE_REPLAY_LEAD_TICKS);
                }
            } else if (DRONE_REPLAY_TICK.remove(id) != null) {
                ModSounds.stopDroneForPlayer(player);
            }
        }
    }

    /** 清空音频调度状态；带 server 时先给「有排程」的在线玩家下发停止包，掐掉残留音频。
     *  调用点：服务器启动时（换世界/重启）与 `/zombietide debug clear`。
     */
    public static void reset(MinecraftServer server) {
        if (server != null && server.getPlayerList() != null) {
            for (UUID id : new java.util.HashSet<>(DRONE_REPLAY_TICK.keySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null && player.connection != null) {
                    ModSounds.stopAllHordeAudio(player);
                }
            }
        }
        DRONE_REPLAY_TICK.clear();
    }

    /** 玩家退出时清掉该玩家的调度条目，避免 UUID 残留（内存泄漏）。
     *  <p>音频本身会随客户端断开自然停止；这里只清服务端状态。 */
    public static void onPlayerLogout(java.util.UUID playerId) {
        DRONE_REPLAY_TICK.remove(playerId);
    }

    /** 【兼容重载，保留备查】拿不到 MinecraftServer 时退化为只清调度状态，不下发停止包。 */
    public static void reset() {
        reset(null);
    }
}
