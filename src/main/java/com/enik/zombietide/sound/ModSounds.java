package com.enik.zombietide.sound;

import com.enik.zombietide.EnikZombietide;
import net.minecraft.core.Holder;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;

/**
 * 定制音频注册与「只发给指定玩家」的播放工具。
 * <p>
 * 音频文件位于 {@code assets/enik_zombietide/sounds/*.ogg}，映射见 {@code sounds.json}。
 * 源文件为「资源/音频」下的 mp3/wav，已统一转为 44100Hz OGG Vorbis
 * （Minecraft 只支持 OGG）。
 */
public final class ModSounds {

    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, EnikZombietide.MODID);

    /** 清晨提醒（尸潮日黎明，仅聊天提醒时附带） */
    public static final RegistryObject<SoundEvent> MORNING_WARNING =
            register("morning_warning", false);
    /** 尸潮触发警报（替换原版 ZOMBIE_ATTACK_WOODEN_DOOR） */
    public static final RegistryObject<SoundEvent> HORDE_TRIGGER =
            register("horde_trigger", true);
    /** 日出前四散 */
    public static final RegistryObject<SoundEvent> HORDE_SCATTER =
            register("horde_scatter", false);
    /** 僵尸出生大叫（v0.2.82）：从僵尸生成位置发出，用于判断"它从哪来"。
     *  <p><b>业务范围不在这里定</b>——服务端按配置的生成半径（`max(playerRadius, villagerRadius)`）
     *  逐个玩家过滤后发包，范围随配置变化。这里注册 512 格只是**技术上限**
     *  （设置页半径输入上限也是 512），保证客户端在任何配置下都接受播放。 */
    public static final RegistryObject<SoundEvent> HORDE_CALL =
            register("horde_call", 512.0F);

    /** 持续低频底鸣（drone）：尸潮期间常驻播放的压迫性底噪，非旋律。
     *  <p>源素材 74 秒，已拼接为约 3 分 42 秒的 OGG，靠「长音频 + 到点重播」近似无缝循环
     *  （Minecraft 的 SoundEvent 不支持原生 loop）。 */
    public static final RegistryObject<SoundEvent> HORDE_DRONE =
            register("horde_drone", false);

    /** 音效分类：中文「环境」(AMBIENT)，不是「音乐」(MUSIC)；停止包必须与之保持一致 */
    public static final SoundSource BGM_SOURCE = SoundSource.AMBIENT;
    public static final ResourceLocation DRONE_ID =
            new ResourceLocation(EnikZombietide.MODID, "horde_drone");

    private ModSounds() {
    }

    /**
     * @param wideRange true = 固定 48 格广播半径（尸潮触发警报，让触发点附近更多玩家听到）；
     *                  false = 默认可变范围（仅目标玩家附近）
     */
    private static RegistryObject<SoundEvent> register(String name, boolean wideRange) {
        return register(name, wideRange ? 48.0F : -1.0F);
    }

    /** @param fixedRange 正数 = 固定半径（超出不闻、范围内恒定）；-1 = 默认可变范围 */
    private static RegistryObject<SoundEvent> register(String name, float fixedRange) {
        return SOUNDS.register(name, () -> {
            ResourceLocation id = new ResourceLocation(EnikZombietide.MODID, name);
            return fixedRange > 0
                    ? SoundEvent.createFixedRangeEvent(id, fixedRange)
                    : SoundEvent.createVariableRangeEvent(id);
        });
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }

    /** 只给指定玩家播放声音，不广播给附近玩家（用于私人提示与 BGM）。 */
    public static void playToPlayer(ServerPlayer player, SoundEvent sound,
                                    SoundSource source, float volume, float pitch) {
        // 1.20.1 的 ClientboundSoundPacket 要求 Holder<SoundEvent>（1.21 直接收 SoundEvent）
        player.connection.send(new ClientboundSoundPacket(
                Holder.direct(sound), source,
                player.getX(), player.getY(), player.getZ(),
                volume, pitch, player.getRandom().nextLong()));
    }

    /**
     * 【v0.2.79】在**指定世界坐标**给指定玩家播放声音（坐标版，带空间方位感）。
     * <p>与 {@link #playOnEntity} 的区别：不依赖客户端已收到该实体的生成包。
     * 原版声音包实体版会用实体 ID 查本地实体，查不到就**静默丢弃**——
     * 尸潮僵尸常刷在视距外（60~150 格），客户端往往没同步，导致叫声整个丢失。
     * 坐标版直接把 xyz 写进包里，客户端收到就播，且仍按坐标计算方位与距离衰减。
     */
    public static void playAtPosition(ServerPlayer player, SoundEvent sound,
                                      double x, double y, double z,
                                      SoundSource source, float volume, float pitch) {
        player.connection.send(new ClientboundSoundPacket(
                Holder.direct(sound), source, x, y, z, volume, pitch, player.getRandom().nextLong()));
    }

    /**
     * 【v0.2.77】在**实体位置**播放声音，且声音**实时跟随实体移动**——只发给指定玩家。
     * <p>用原版 {@link ClientboundSoundEntityPacket}（而非坐标版 ClientboundSoundPacket）：
     * 客户端会把音源绑定到实体，每帧按实体位置计算方位与衰减。这就是"听声辨位"的实现。
     * 实体被 discard 后客户端音源随之消失，无需额外停止包。
     * <p><b>注意（v0.2.79）</b>：客户端用实体 ID 查本地实体，查不到会静默丢弃——
     * 仅当实体确定已同步到客户端时才可用。尸潮叫声已改用 {@link #playAtPosition}。
     * <p><b>v0.2.162 起</b> drone 也走这里（绑定玩家自身，见 {@link #playDroneForPlayer}）——
     * 玩家实体必定已同步，不存在丢弃问题。
     */
    public static void playOnEntity(ServerPlayer player, SoundEvent sound,
                                    Entity entity, SoundSource source, float volume, float pitch) {
        player.connection.send(new ClientboundSoundEntityPacket(
                Holder.direct(sound), source, entity, volume, pitch, player.getRandom().nextLong()));
    }

    /**
     * 【v0.2.162 修 #305】播放尸潮底鸣（drone）——**绑定玩家自身实体**，跟随移动。
     * <p>旧实现用 {@link ClientboundSoundPacket} 把音源钉在「发包瞬间玩家所在坐标」，
     * 而 {@code horde_drone} 在 sounds.json 里没有 {@code attenuation_distance} →
     * 客户端按默认 16 格做距离衰减，玩家一走开底鸣就消失（且重播只在到点时发生，
     * 期间不会更新坐标）。
     * <p>drone 是「常驻背景音」，语义上不该有方位与衰减，因此改走
     * {@link ClientboundSoundEntityPacket} 绑定玩家自己：音源每帧跟随玩家，距离恒为 0，
     * 走多远都保持设定音量；玩家退出/换维度时实例自动消失，无需额外停止包。
     */
    public static void playDroneForPlayer(ServerPlayer player, float volume) {
        playOnEntity(player, HORDE_DRONE.get(), player, BGM_SOURCE, volume, 1.0F);
    }

    /** 单独停止 drone（与 BGM 分开，避免一条音轨的停止包误伤另一条）。 */
    public static void stopDroneForPlayer(ServerPlayer player) {
        player.connection.send(new ClientboundStopSoundPacket(DRONE_ID, BGM_SOURCE));
    }

    /** 停掉本模组唯一的持续音轨（drone）：波次结束/清场时用，保证不留残响。
     *  <p>v0.2.87：旧的 horde_bgm 事件与 stopForPlayer 已彻底删除——叫声只剩 horde_call
     *  （僵尸出生时空间化），不存在"在玩家耳边播"的路径。 */
    public static void stopAllHordeAudio(ServerPlayer player) {
        stopDroneForPlayer(player);
    }

    /**
     * 停掉客户端的**原版背景音乐**（SoundSource.MUSIC 分类）。
     * <p>v0.2.71：尸潮期间若原版 BGM 还在播，会和低频 drone 混在一起，
     * 破坏"世界安静下来、只剩尸潮的声音"的压迫感。传 {@code null} 表示停整个分类，
     * 而不是某一首曲子。MC 原版的音乐调度器之后会自行恢复播放，无需手动重启。
     */
    public static void stopVanillaMusic(ServerPlayer player) {
        player.connection.send(new ClientboundStopSoundPacket(null, SoundSource.MUSIC));
    }
}
