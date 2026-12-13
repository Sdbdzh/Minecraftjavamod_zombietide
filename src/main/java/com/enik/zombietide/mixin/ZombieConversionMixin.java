package com.enik.zombietide.mixin;

import com.enik.zombietide.ModLog;
import com.enik.zombietide.config.ConfigManager;
import com.enik.zombietide.horde.HordeSpawner;
import com.enik.zombietide.horde.HordeZombieBehavior;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 【v0.2.111】僵尸转化（溺水变溺尸 / 村民僵尸等）时保留尸潮身份。
 *
 * <p>原版 {@code Mob.convertTo(type, ...)} 只复制位置/装备/属性，
 * <b>不复制 {@code getPersistentData()}</b> —— 尸潮僵尸的
 * {@code zombietide_horde_target} 等 NBT 标记丢失，变成「无标记溺尸」，
 * 导致血债结算与黎明清理都识别不到它（用户实测 BUG）。
 *
 * <p><b>26.1 迁移（v0.2.199）</b>：1.21.1 时代注入 {@code Zombie.convertToZombieType} 的
 * {@code @At(RETURN)} 并用 MixinExtras {@code @Local(index = 2)} 捕获
 * {@code Zombie zombie = this.convertTo(...)} 的返回值。26.x 把该方法改成了
 * 回调式（新僵尸作为 lambda 参数 {@code newZombie} 传入，<b>方法体内不再有 Zombie 类型的局部变量</b>），
 * 硬编码槽位的 {@code @Local(index = 2)} 找不到匹配 → mixin 应用失败 → <b>启动崩溃</b>。
 *
 * <p>现在改为注入更稳定的 {@code Mob.convertTo} 的 <b>返回值</b>（4 参实现版本，3 参版本转发到它）：
 * 不依赖任何局部变量槽位或合成方法名，且 {@code this instanceof Zombie} 判断保证只在
 * 「僵尸被转化为僵尸类」时生效（语义与原实现一致）。
 */
@Mixin(Mob.class)
public abstract class ZombieConversionMixin {

    /** 【v0.2.113】首次转化打 info（确认机制生效），之后打 debug 避免刷屏 */
    private static boolean zombietide$loggedOnce = false;

    @Inject(
            method = "convertTo(Lnet/minecraft/world/entity/EntityType;"
                    + "Lnet/minecraft/world/entity/ConversionParams;"
                    + "Lnet/minecraft/world/entity/EntitySpawnReason;"
                    + "Lnet/minecraft/world/entity/ConversionParams$AfterConversion;)"
                    + "Lnet/minecraft/world/entity/Mob;",
            at = @At("RETURN")
    )
    private void zombietide$preserveHordeIdentity(
            EntityType<? extends Mob> entityType,
            ConversionParams params,
            EntitySpawnReason spawnReason,
            ConversionParams.AfterConversion<? extends Mob> afterConversion,
            CallbackInfoReturnable<Mob> cir) {
        // 只处理「僵尸被转化」；converted 也必须是僵尸（溺尸/尸壳/僵尸村民等）
        if (!((Object) this instanceof Zombie old)) return;
        if (!(cir.getReturnValue() instanceof Zombie converted) || converted == old) return;
        if (!(old.level() instanceof ServerLevel level)) return;

        CompoundTag oldTag = old.getPersistentData();
        if (!oldTag.contains(HordeSpawner.targetKeyForMixin())) return;

        // 复制尸潮 NBT 标记（convertTo 不复制 PersistentData）
        CompoundTag newTag = converted.getPersistentData();
        for (String key : HordeSpawner.hordeKeysForMixin()) {
            if (oldTag.contains(key)) newTag.put(key, oldTag.get(key));
        }

        // 重新注入尸潮 AI（转化后 goalSelector 是全新的）
        // 【v0.2.200 修 #502】配置是主世界级 SavedData，从 server.overworld() 读
        ServerLevel overworld = level.getServer().overworld();
        var config = ConfigManager.getConfigData(overworld).getConfig();
        HordeZombieBehavior.apply(converted,
                java.util.UUID.fromString(oldTag.getStringOr(HordeSpawner.targetKeyForMixin(), "")), config);

        // 重新纳入追踪集合（旧 UUID 已随实体 discard 移除）
        HordeSpawner.retrackConvertedZombie(level, converted.getUUID(), old.getUUID());

        // 【v0.2.113】首次转化打 info 确认机制生效，后续降 debug 避免刷屏
        // （一波几十只僵尸落水会各打一条，全 info 会很吵）
        if (!zombietide$loggedOnce) {
            zombietide$loggedOnce = true;
            ModLog.info("[尸潮] 僵尸转化保留机制已启用（首次：{} → {}）",
                    converted.getUUID(), entityType.getDescriptionId());
        } else {
            ModLog.debug("[尸潮] 僵尸 {} 转化为 {}，已精确保留尸潮标记与 AI",
                    converted.getUUID(), entityType.getDescriptionId());
        }
    }
}
