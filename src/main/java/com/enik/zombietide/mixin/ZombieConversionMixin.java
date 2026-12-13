package com.enik.zombietide.mixin;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ConfigManager;
import com.enik.zombietide.horde.HordeSpawner;
import com.enik.zombietide.horde.HordeZombieBehavior;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 【v0.2.111】僵尸转化（溺水变溺尸 / 村民僵尸等）时保留尸潮身份。
 * <p>
 * 原版 {@code Mob.convertTo(type, true)} 只复制位置/装备/属性，
 * <b>不复制 {@code getPersistentData()}</b>——尸潮僵尸的
 * {@code zombietide_horde_target} 等 NBT 标记丢失，变成"无标记溺尸"，
 * 导致血债结算与黎明清理都识别不到它（用户实测 BUG）。
 * <p>
 * 用 MixinExtras 的 {@code @Local} **精确捕获** {@code convertToZombieType} 内部
 * {@code Zombie zombie = this.convertTo(...)} 的返回值——不靠位置猜实体。
 * 注入点用 @At(RETURN)（避开 SRG 方法名混淆），@Local(index=2) 按槽位捕获 convertTo 返回值（0=this, 1=参数type, 2=返回值），不依赖变量名。
 */
@Mixin(Zombie.class)
public abstract class ZombieConversionMixin {

    /** 【v0.2.113】首次转化打 info（确认机制生效），之后打 debug 避免刷屏 */
    private static boolean zombietide$loggedOnce = false;

    @Inject(
        method = "convertToZombieType",
        at = @At("RETURN")
    )
    private void zombietide$preserveHordeIdentity(
            EntityType<? extends Zombie> type, CallbackInfo ci,
            @Local(index = 2) Zombie converted) {
        Zombie old = (Zombie) (Object) this;
        if (!(old.level() instanceof ServerLevel level)) return;
        CompoundTag oldTag = old.getPersistentData();
        if (!oldTag.hasUUID(HordeSpawner.targetKeyForMixin())) return;
        if (converted == null || converted == old) return;

        // 复制尸潮 NBT 标记（convertTo 不复制 PersistentData）
        CompoundTag newTag = converted.getPersistentData();
        for (String key : HordeSpawner.hordeKeysForMixin()) {
            if (oldTag.contains(key)) newTag.put(key, oldTag.get(key));
        }

        // 重新注入尸潮 AI（转化后 goalSelector 是全新的）
        // 【v0.2.200 修 #502】配置是主世界级 SavedData，从 server.overworld() 读
        ServerLevel overworld = level.getServer().overworld();
        var config = ConfigManager.getConfigData(overworld).getConfig();
        HordeZombieBehavior.apply(converted, oldTag.getUUID(HordeSpawner.targetKeyForMixin()), config);

        // 重新纳入追踪集合（旧 UUID 已随实体 discard 移除）
        HordeSpawner.retrackConvertedZombie(level, converted.getUUID(), old.getUUID());

        // 【v0.2.113】首次转化打 info 确认机制生效，后续降 debug 避免刷屏
        // （一波几十只僵尸落水会各打一条，全 info 会很吵）
        if (!zombietide$loggedOnce) {
            zombietide$loggedOnce = true;
            ModLog.info("[尸潮] 僵尸转化保留机制已启用（首次：{} → {}）",
                    converted.getUUID(), type.getDescriptionId());
        } else {
            ModLog.debug("[尸潮] 僵尸 {} 转化为 {}，已精确保留尸潮标记与 AI",
                    converted.getUUID(), type.getDescriptionId());
        }
    }
}
