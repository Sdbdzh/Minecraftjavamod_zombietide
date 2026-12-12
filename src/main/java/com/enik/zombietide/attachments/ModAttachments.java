package com.enik.zombietide.attachments;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;

/**
 * 尸潮数据挂载点（1.20.1 移植版）。
 * <p>1.20.1 的 Forge <b>没有</b> {@code AttachmentType}（那是 NeoForge 1.20.2+ 的 API），
 * 这里改用实体自带的 {@code getPersistentData()}（ForgeData NBT）承载，
 * 序列化复用两个 record 已有的 {@code CODEC}，随实体 NBT 自动存盘。
 * <ul>
 *   <li>{@code PLAYER_HORDE}：模组天数 / 上次触发日 / 波次数 / 是否进行中；<b>不含血债</b>
 *       （血债自 v0.1.35 起在世界级 {@code PlayerDebtData}）</li>
 *   <li>{@code VILLAGER_HORDE}：村民独立模组天数；权威源是 {@code VillagerScheduleData}，
 *       这里只是运行时镜像</li>
 * </ul>
 * <b>死亡重生</b>：{@code getPersistentData()} 不会自动跟随玩家重生，
 * 由 {@code ZombietideServerEvents.onPlayerClone} 手动复制（等价于原 {@code copyOnDeath()}）。
 */
public final class ModAttachments {

    private static final String PLAYER_KEY = "enik_player_horde";
    private static final String VILLAGER_KEY = "enik_villager_horde";

    private ModAttachments() {
    }

    /** 1.20.1 无 Attachment 注册表，保留空实现以兼容主类调用。 */
    public static void register(net.minecraftforge.eventbus.api.IEventBus modBus) {
        // no-op
    }

    public static PlayerHordeData getPlayerHordeData(Entity entity) {
        return read(entity, PLAYER_KEY, PlayerHordeData.CODEC, PlayerHordeData.defaults());
    }

    public static void setPlayerHordeData(Entity entity, PlayerHordeData data) {
        write(entity, PLAYER_KEY, PlayerHordeData.CODEC, data);
    }

    public static VillagerHordeData getVillagerHordeData(Entity entity) {
        return read(entity, VILLAGER_KEY, VillagerHordeData.CODEC, VillagerHordeData.defaults());
    }

    public static void setVillagerHordeData(Entity entity, VillagerHordeData data) {
        write(entity, VILLAGER_KEY, VillagerHordeData.CODEC, data);
    }

    private static <T> T read(Entity entity, String key, Codec<T> codec, T fallback) {
        CompoundTag tag = entity.getPersistentData();
        if (!tag.contains(key, Tag.TAG_COMPOUND)) {
            return fallback;
        }
        return codec.parse(NbtOps.INSTANCE, tag.getCompound(key)).result().orElse(fallback);
    }

    private static <T> void write(Entity entity, String key, Codec<T> codec, T data) {
        codec.encodeStart(NbtOps.INSTANCE, data).result()
                .ifPresent(encoded -> entity.getPersistentData().put(key, encoded));
    }
}
