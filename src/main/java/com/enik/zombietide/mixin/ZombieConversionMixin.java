package com.enik.zombietide.mixin;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.config.ConfigManager;
import com.enik.zombietide.horde.HordeSpawner;
import com.enik.zombietide.horde.HordeZombieBehavior;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 【v0.2.111】僵尸转化（溺水变溺尸 / 村民僵尸等）时保留尸潮身份。
 * <p>
 * 原版 {@code Mob.convertTo(type, true)} 只复制位置/装备/属性，
 * <b>不复制 {@code getPersistentData()}</b>——尸潮僵尸的
 * {@code zombietide_horde_target} 等 NBT 标记丢失，变成"无标记溺尸"，
 * 导致血债结算与黎明清理都识别不到它（用户实测 BUG）。
 * <p>
 * 1.20.1 的 {@code Zombie.convertToZombieType(EntityType)} 返回 void，新僵尸只存在于局部变量里；
 * 而 1.20.1 Forge 不内置 MixinExtras（{@code @Local} 不可用），
 * 因此用两步拿实体：
 * <ol>
 *   <li>{@code @Redirect} 拦住内部的 {@code this.convertTo(type, true)}，把返回值暂存到 {@code @Unique} 字段；</li>
 *   <li>{@code @Inject(at = RETURN)} 在**原版收尾之后**（handleAttributes 会重新随机增援概率，
 *       必须等它跑完再把 {@code SPAWN_REINFORCEMENTS_CHANCE} 归零）搬运标记、重挂 AI。</li>
 * </ol>
 * 注入点用方法名 + {@code @At(RETURN)}（避开行号）；Redirect 的目标描述符取自 1.20.1 反编译字节码，
 * 该调用是 {@code invokevirtual Zombie.convertTo(EntityType,Z)Mob}（javac 用接收者静态类型作 owner）。
 */
@Mixin(Zombie.class)
public abstract class ZombieConversionMixin {

    /** 【v0.2.113】首次转化打 info（确认机制生效），之后打 debug 避免刷屏 */
    private static boolean zombietide$loggedOnce = false;

    /** 本次转化产生的新僵尸：由 Redirect 写入，由 RETURN 注入读取后立即清空 */
    @Unique
    private Zombie zombietide$lastConverted;

    @Redirect(
        method = "convertToZombieType",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/monster/Zombie;convertTo(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;"
        )
    )
    private Mob zombietide$captureConverted(Zombie self, EntityType<? extends Zombie> type,
                                            boolean keepEquipment) {
        // 目标 convertTo 是**实例方法**，所以 Redirect 处理器必须非 static，且第一个参数
        // 仍要显式接收 receiver（Mixin 的期望签名：(Zombie, EntityType, Z)Mob）。
        Mob converted = self.convertTo(type, keepEquipment);
        ((ZombieConversionMixin) (Object) self).zombietide$lastConverted =
                converted instanceof Zombie zombie ? zombie : null;
        return converted;
    }

    @Inject(method = "convertToZombieType", at = @At("RETURN"))
    private void zombietide$preserveHordeIdentity(EntityType<? extends Zombie> type, CallbackInfo ci) {
        Zombie old = (Zombie) (Object) this;
        Zombie converted = this.zombietide$lastConverted;
        this.zombietide$lastConverted = null;

        if (converted == null || converted == old) return;
        if (!(old.level() instanceof ServerLevel level)) return;
        CompoundTag oldTag = old.getPersistentData();
        if (!oldTag.hasUUID(HordeSpawner.targetKeyForMixin())) return;

        // 复制尸潮 NBT 标记（convertTo 不复制 PersistentData）
        CompoundTag newTag = converted.getPersistentData();
        for (String key : HordeSpawner.hordeKeysForMixin()) {
            if (oldTag.contains(key)) newTag.put(key, oldTag.get(key));
        }

        // 重新注入尸潮 AI（转化后 goalSelector 是全新的；
        // 同时把 handleAttributes 刚随机出来的增援概率重新归零）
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
