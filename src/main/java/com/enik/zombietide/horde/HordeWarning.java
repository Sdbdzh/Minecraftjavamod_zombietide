package com.enik.zombietide.horde;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.sound.ModSounds;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.npc.Villager;

import java.util.Random;

/**
 * 警告系统：尸潮清晨提醒、触发瞬间警报（设计文档 7.1 / 7.2 / 7.3）。
 * <p>
 * - warnMorningHorde：玩家尸潮清晨提醒（尸潮日黎明后 0-1000）：聊天文案 + 定制清晨提醒音效，无标题；
 * - triggerPlayerHorde：玩家尸潮触发瞬间：大标题 + 定制触发音效 + 突袭旁白；
 * - triggerVillagerHorde：村民尸潮触发瞬间（同触发警报语义，突袭旁白同样适用）。
 * <p>
 * 标题/字幕通过原版 TitleCommand 同款数据包发送
 * （ClientboundSetTitleTextPacket / ClientboundSetSubtitleTextPacket / ClientboundSetTitlesAnimationPacket）。
 */
public class HordeWarning {

    /** 清晨提醒文案条数（对应语言文件 zombietide.morning.1 ~ .40） */
    private static final int MORNING_LINE_COUNT = 40;
    /** 突袭旁白文案条数（对应语言文件 zombietide.ambush.1 ~ .12） */
    private static final int AMBUSH_LINE_COUNT = 12;

    /** 大标题主标题（翻译键，见 lang/zh_cn.json、lang/en_us.json） */
    private static final Component TITLE_TEXT = Component.translatable("zombietide.warning.title");
    /** 大标题副标题 */
    private static final Component SUBTITLE_TEXT = Component.translatable("zombietide.warning.subtitle");

    private static final Random RANDOM = new Random();

    /**
     * 清晨尸潮提醒：常规路径在尸潮日黎明后（0-1000）调用；
     * missedDusk 补偿链在夜晚跨过黄昏窗口时也会调用（语义仍是「清晨提醒」）。
     * 发送聊天文案（随机抽 1 段）+ 定制清晨提醒音效（受 morningWarningSound 开关控制），无大标题。
     *
     * @param level  服务端世界
     * @param player 接收提醒的玩家
     * @param config 当前配置（warningEnabled 控制是否发送）
     * @param modDay 目标模组天数（【v0.2.169 修 #378】实际只用于日志输出；
     *                提醒文案是纯随机索引，去重由调用方的 lastDawnDay / lastTriggerDay 负责）
     */
    public static void warnMorningHorde(ServerLevel level, ServerPlayer player, ZombietideConfig config, int modDay) {
        if (config == null || !config.warningEnabled()) return;

        // 从语言文件随机抽 1 段（方便翻译/修改）
        int index = RANDOM.nextInt(MORNING_LINE_COUNT) + 1;
        player.sendSystemMessage(Component.translatable("zombietide.morning." + index));

        // 定制音频：清晨提醒音效只发给收到提醒的玩家本人
        if (config.morningWarningSound()) {
            ModSounds.playToPlayer(player, ModSounds.MORNING_WARNING.get(), SoundSource.HOSTILE, 0.8F, 1.0F);
        }

        ModLog.info("清晨尸潮提醒已发送给玩家 {} (Day {})", player.getScoreboardName(), modDay);
    }

    /**
     * 玩家尸潮触发警报：尸潮触发瞬间调用（设计文档 7.2）。
     * 大标题「尸潮」+ 副标题 + 定制触发音效（尸潮触发.mp3，替换原版僵尸敲木门声）+ 突袭旁白（文案库随机抽 1 段）。
     *
     * @param level  服务端世界
     * @param player 被警报的玩家（尸潮触发目标）
     * @param config 当前配置（warning 开关控制各通道）
     */
    public static void triggerPlayerHorde(ServerLevel level, ServerPlayer player, ZombietideConfig config) {
        triggerPlayerHorde(level, player, config, true);
    }

    /**
     * @param playSound 是否播放触发音效。村民尸潮由调用方在村民位置统一广播一次，
     *                  避免对范围内每个玩家各播一份导致 N 层重叠（见 {@link #triggerVillagerHorde}）
     */
    private static void triggerPlayerHorde(ServerLevel level, ServerPlayer player, ZombietideConfig config, boolean playSound) {
        if (config == null || !config.warningEnabled()) return;

        // 大标题「尸潮」+ 副标题（语言键驱动；标题是功能名，不是氛围文案）
        if (config.warningTitle()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(5, 60, 20));
            player.connection.send(new ClientboundSetTitleTextPacket(TITLE_TEXT));
            player.connection.send(new ClientboundSetSubtitleTextPacket(SUBTITLE_TEXT));
        }

        // 定制音频：替换原版 ZOMBIE_ATTACK_WOODEN_DOOR；保持广播语义（村民尸潮附近玩家也能听到）
        if (playSound && config.warningSound()) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.HORDE_TRIGGER.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
        }

        // 【v0.2.73】触发瞬间的一次性暗红闪烁（v0.2.116 起 1.2 秒），客户端渲染，只发给目标玩家
        // 【v0.2.209】创造/旁观完全不参与氛围：跳过闪光（连带镜头下沉），标题/旁白/音效照旧
        if (!player.isCreative() && !player.isSpectator()) {
            com.enik.zombietide.network.ModMessages.sendHordeFlash(player);
        }
        // 【v0.2.78】触发即清预兆状态：服务端下发强度 0 并清调度档位，
        // 否则预兆的极低音量 drone 会与波次期 drone 叠加。
        com.enik.zombietide.horde.HordeOmenScheduler.onHordeStart(player.getUUID());
        com.enik.zombietide.network.ModMessages.sendOmen(player, 0.0F);
        // 预兆 drone 与波次 drone 是同一个 SoundEvent，必须先掐掉再让 BGM 调度器重新起播
        com.enik.zombietide.sound.ModSounds.stopDroneForPlayer(player);

        // 【v0.2.79】触发瞬间立即同步一次 HUD：否则红字要等下一次 20 tick 定期同步（最多 1 秒），
        // 玩家会看到"标题/旁白都出来了，DAY X 却还没红"。此时 waveActive 刚被置 true，
        // HUD 的二态红 = hordeDayToday || waveActive、渐进红按 waveActive 强制满进度，立即同步即可变红。
        HordeTimer.syncPlayerHudState(player.serverLevel(), config, player);

        // 突袭旁白：无条件发送，从语言文件随机抽 1 段
        int index = RANDOM.nextInt(AMBUSH_LINE_COUNT) + 1;
        player.sendSystemMessage(Component.translatable("zombietide.ambush." + index));

        ModLog.info("玩家尸潮触发警报已发送给玩家 {}", player.getScoreboardName());
    }

    /**
     * 村民尸潮触发警报：村民尸潮触发瞬间调用（设计文档 7.2 语义）。
     * 大标题 + 定制触发音效 + 突袭旁白，发给村民周围 villagerWarningRange 范围内的玩家。
     *
     * @param level    服务端世界
     * @param villager 尸潮触发的村民
     * @param config   当前配置（warning 开关控制各通道）
     */
    public static void triggerVillagerHorde(ServerLevel level, Villager villager, ZombietideConfig config) {
        if (config == null || !config.warningEnabled()) return;

        // 触发音效在村民位置广播一次（horde_trigger 是 48 格固定半径），
        // 不能对每个玩家各播一份，否则相邻玩家会听到 N 层重叠
        if (config.warningSound()) {
            level.playSound(null, villager.getX(), villager.getY(), villager.getZ(),
                    ModSounds.HORDE_TRIGGER.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
        }

        // 【v0.2.73】村民恐慌：触发瞬间在其头顶撒一团烟粒子，世界本身给出"有事发生"的信号
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE,
                villager.getX(), villager.getY() + 1.8, villager.getZ(),
                8, 0.3, 0.3, 0.3, 0.02);

        double range = config.villagerWarningRange();
        for (ServerPlayer player : level.getPlayers(p -> p.distanceToSqr(villager) <= range * range)) {
            // 标题 + 旁白逐玩家发送；音效已在村民位置统一广播，此处不再重复
            triggerPlayerHorde(level, player, config, false);
        }
        ModLog.info("村民尸潮触发警报已发送给 {} 周围 {} 格内的玩家",
                villager.getStringUUID(), (int) range);
    }
}
