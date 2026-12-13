package com.enik.zombietide.horde;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

import java.util.UUID;
import java.util.HashSet;
import java.util.Set;

/**
 * 尸潮僵尸目标锁定 Goal。
 * 注入到 goalSelector 优先级 9（最低，仅在攻击选择器之后运行），强锁尸潮触发者（玩家或村民）为主目标，
 * 并周期性（每 20 tick）检查主目标存活/可达后强制刷新仇恨。
 * <p>
 * 核心行为（设计文档 §5.5）：
 * <ul>
 *   <li>主目标存在：每 20 tick 强制锁定为仇恨（优先打你）；寻路失败交给 ZombieAttackGoal 处理</li>
 *   <li>主目标死亡 / 在未加载区块 / 跨维度 / 创造旁观：改打<b>附近（128 格内）其它尸潮的触发者</b>；
 *       一个都没有时<b>主动就近兜底</b>攻击 128 格内的玩家 / 村民 / 铁傀儡（v0.1.66 起，
 *       不再是「交给原版索敌」——原版在没目标时会让僵尸站着发呆）</li>
 *   <li>被攻击：优先反击约 5 秒（{@code COUNTER_ATTACK_TICKS = 100}）——窗口内保留攻击者，
 *       超时清 {@code lastHurtByMob} 并把目标交还尸潮主目标（v0.2.161 修 #301）</li>
 *   <li>进入四散状态（state==1）：清空攻击目标并禁用 MOVE 控制位（阻止原版漫游 Goal 抢导航）；
 *       v0.2.90 起直接走回**自己的出生点**（生成时写入 NBT），7 个候选点让同波僵尸扇开——
 *       不再依赖 Marker 诱饵；路径走完的当 tick 立刻重发，行进中每 20 tick 补发。
 *       最终在 23460 起火时刻统一清除。<b>本类是四散导航的唯一实现</b>（v0.1.54 删除了 FleeGoal）</li>
 * </ul>
 */
public class HordeZombieGoal extends Goal {

    private static final int REFRESH_INTERVAL_TICKS = 20; // 每 20 tick（1 秒）检查并刷新一次仇恨
    /**
     * 【v0.2.161 修 #301】被攻击后的反击持续时长：100 tick（5 秒）。
     * <p>旧实现没有计时：只要攻击者还活着且 lastHurtByMob 未变，每轮刷新都直接 return，
     * 等于「被打一次就永久放弃尸潮主目标去追攻击者」，与「尸潮穷追不舍」的核心玩法冲突。
     * 现在反击 5 秒后清除 lastHurtByMob，交还给主目标索敌。
     */
    private static final int COUNTER_ATTACK_TICKS = 100;

    /** 本轮反击的起始 tick（-1 = 未处于反击状态） */
    private long counterAttackStart = -1L;
    private static final String HORDE_STATE_KEY = "zombietide_state"; // 0=active, 1=scattering, 2=despawned（预留，当前无任何写入点，分支不可达）
    private static final java.util.Random RANDOM = new java.util.Random();

    private final Mob mob;
    private final UUID targetUUID;
    private int refreshTimer = 0;

    public HordeZombieGoal(Mob mob, UUID targetUUID) {
        this.mob = mob;
        this.targetUUID = targetUUID;
    }

    /** 每 tick 调用，判断 Goal 是否可以开始/继续执行：
     *  <p>state==0（active）：<b>不要求主目标存活</b>（v0.1.59 修复 #95）——触发者死亡/未加载时
     *  Goal 仍要运行，由 tick() 的多级选目标决定打谁。
     *  【v0.2.169 修 #388】v0.2.167 修 #338 后**也不再排除创造/旁观**（否则 canContinueToUse
     *  会让整个 Goal 停摆，tick() 的 ③④ 兜底执行不到）；现在只排除 state==2。
     *  state==1（scattering）：一直返回 true，持续运行 tick() 执行逃跑逻辑，直到僵尸在 23460 被 discard。
     *  <p>state==2（despawned）是预留值：当前无任何写入点，下面的分支不可达，保留备查。
     */
    @Override
    public boolean canUse() {
        CompoundTag tag = mob.getPersistentData();
        int state = tag.getIntOr(HORDE_STATE_KEY, 0);
        // state==2（despawned，预留值，当前无任何写入点，分支不可达）：停止本 Goal（保留备查）
        if (state == 2) return false;
        // state==1（scattering）：持续运行，不依赖主目标是否存在
        if (state == 1) return true;

        // 【v0.1.59 修复 #95】state==0 时**不再要求**「自己的触发者必须存在」。
        // 之前这里 `if (target == null) return false;` 导致触发者死亡/未加载时整个 Goal 不运行，
        // tick() 里那段「改打其它波次触发者」的分支永远执行不到（死代码）。
        //
        // 【v0.2.167 修 #338】也不再因「触发者创造/旁观」提前 return false：
        // GoalSelector 每 tick 用 canContinueToUse()（默认 = canUse()）复核，返回 false 会直接 stop()
        // 并 setTarget(null)，于是 tick() 里的「改打其它尸潮目标 / 就近兜底」全部执行不到——
        // 与三份文档（设计文档 §5.5、玩法说明、生命周期）描述的「创造/旁观 → 继续 ③」相反。
        // 现在一律运行，由 tick() 把无效目标置 null 后走 ③④；原版 AI 本身就不会锁定创造/旁观玩家，
        // 不存在「僵尸围殴无敌玩家」的问题。
        return true;
    }

    /** Goal 开始执行时调用：强锁主目标。四散状态（state==1）不重新锁定目标。 */
    @Override
    public void start() {
        refreshTimer = 0;
        CompoundTag tag = mob.getPersistentData();
        int state = tag.getIntOr(HORDE_STATE_KEY, 0);
        if (state == 1) {
            // 四散状态下不重新锁定攻击目标，避免与四散逃跑逻辑冲突
            mob.setTarget(null);
            return;
        }
        LivingEntity target = findTarget();
        // 【v0.2.168 修 #387】start() 也必须过滤创造/旁观：#338 移除 canUse 早退后，
        // 这里成了唯一的漏口——findTarget 只判 isAlive，会把无敌玩家直接写成攻击目标，
        // 与设计文档 §5.5.4「创造/旁观玩家永不作为目标」冲突。
        if (target instanceof ServerPlayer player
                && (player.isCreative() || player.isSpectator())) {
            target = null;
        }
        if (target != null) {
            mob.setTarget(target);
        }
    }

    /**
     * Goal 执行期间每 tick 调用（requiresUpdateEveryTick()=true 保证逐 tick 调用）。
     * <ul>
     *   <li>state==1（scattering）：清空目标、禁用 MOVE 控制位，按 NBT 出生点导航（出生点 ±3 格共 7 个候选点）；
     *       不索敌、不回避玩家/村民/铁傀儡、不看亮度；<b>路径走完的当 tick 立刻重发</b>
 *       （{@code navigation.isDone()} 即重建路径），行进中每 {@code REPATH_INTERVAL_TICKS} 补发，
 *       直到 23460 起火时刻统一清除</li>
     *   <li>state==0（active）：主目标存在时每 20 tick 强制锁定；死亡/未加载时改打附近其它尸潮触发者，
     *       都没有则<b>主动就近兜底</b>攻击 128 格内的玩家/村民/铁傀儡（v0.1.66 起）</li>
     * </ul>
     */
    @Override
    public void tick() {
        CompoundTag tag = mob.getPersistentData();
        int state = tag.getIntOr(HORDE_STATE_KEY, 0);

        // ===== 四散状态：持续逃离，不攻击 =====
        if (state == 1) {
            mob.setTarget(null);
            // 被打后 HurtByTargetGoal 会重新锁定攻击者报仇，这里清掉防止边逃边打
            mob.setLastHurtByMob(null);
            // 【26.1 迁移】旧 setLastHurtByPlayer(null) 清除记仇：
            // 26.x 的 (Player) 重载经 EntityReference.of(Player)（@Contract null -> null）把字段直接置 null，语义最精确；
            // 用 (UUID) 重载会存一个 uuid=null 的引用（Either.left(null)），不如直接置空干净。
            mob.setLastHurtByPlayer((net.minecraft.world.entity.player.Player) null, 0);

            // 阻止原版漫游类 Goal（WaterAvoidingRandomStrollGoal 等，带 MOVE flag）抢占导航。
            // 四散期间导航只能由本 Goal 驱动，否则两个 Goal 互相覆盖 → 走走停停。
            // 注意：不能给本 Goal 加 setFlags(MOVE)——它优先级 9，会被优先级 2 的攻击 Goal
            // 永久饿死，导致 state==0 的仇恨刷新失效。
            mob.goalSelector.disableControlFlag(Goal.Flag.MOVE);

            // v0.2.90：直接走回**自己的出生点**——不再依赖 Marker 诱饵。
            // 出生点是每只僵尸各自的，天然分散、不用共享锚点、不用每 5 tick 移动诱饵、
            // 不用重启后重建，性能与可靠性都更好。
            // 候选点（中心 + 一圈 6 个）让同波僵尸从不同点到达，不会挤成一列。
            var navigation = mob.getNavigation();
            if (navigation.isDone() || ++repathTimer >= REPATH_INTERVAL_TICKS) {
                repathTimer = 0;
                Set<BlockPos> candidates = spawnCandidates(mob);
                if (candidates != null) {
                    Path path = navigation.createPath(candidates, 1);
                    if (path != null) {
                        navigation.moveTo(path, 1.1);
                    }
                }
            }
            return;
        }

        // state==0 或其他：正常尸潮行为
        refreshTimer++;
        if (refreshTimer < REFRESH_INTERVAL_TICKS) {
            return;
        }
        refreshTimer = 0;

        // 1) 正在反击攻击者 → 优先反击，但**有上限**（【v0.2.161 修 #301】）。
        // 旧实现无计时：攻击者活着就永久 return，被打一次后再也不回尸潮主目标。
        LivingEntity current = mob.getTarget();
        LivingEntity attacker = mob.getLastHurtByMob();
        if (current != null && current == attacker && current.isAlive()) {
            if (this.counterAttackStart < 0L) {
                this.counterAttackStart = mob.tickCount;
            }
            if (mob.tickCount - this.counterAttackStart < COUNTER_ATTACK_TICKS) {
                return;   // 反击窗口内：保留攻击者
            }
            // 超时：清掉「被谁打」的记忆，让下一轮正常索敌接管
            mob.setLastHurtByMob(null);
            this.counterAttackStart = -1L;
        } else {
            this.counterAttackStart = -1L;
        }

        // 2) 自己的触发者
        LivingEntity target = findTarget();
        if (target instanceof ServerPlayer player
                && (player.isCreative() || player.isSpectator() || !player.isAlive())) {
            target = null;
        }

        // 3) 自己的触发者已死亡 / 在未加载区块 → 改打附近其它尸潮的触发者
        if (target == null) {
            target = findNearestOtherHordeTarget();
        }

        if (target != null) {
            mob.setTarget(target);
            return;
        }

        // 4) 一个都没有 → v0.1.66 主动兜底：就近攻击玩家/村民/铁傀儡，避免站着发呆。
        //    与 refreshTimer 合流（每 20 tick 一次）；tick() 第 1 步的「正在反击」分支已 return，
        //    不会被覆盖（【v0.2.170 修 #406】原注释引用的 L166-170 行号已失效，改为按分支名引用）。
        LivingEntity fallback = findNearestAttackableFallback();
        if (fallback != null) {
            mob.setTarget(fallback);
        } else if (current != null && !current.isAlive()) {
            mob.setTarget(null);
        }
    }

    /**
     * 找附近其它尸潮的触发者（自己的触发者不存在/无效时的次级目标）。
     * <p>目标源是 {@link HordeSpawner#getActiveWaveTargetIds(ServerLevel)}：
     * 并上仍在刷怪的 {@code activeHordes}，再加玩家 attachment / 村民调度表里
     * {@code waveActive=true} 的目标——所以**刷完但僵尸还活着**的波次也算（v0.1.60）。
     * <p>距离上限 {@link #OTHER_TARGET_MAX_DISTANCE}（128 格）：超出则继续追自己的触发者
     * 或交由原版索敌，不横穿世界去追另一波。
     */
    private LivingEntity findNearestOtherHordeTarget() {
        if (!(mob.level() instanceof ServerLevel sl)) return null;
        LivingEntity best = null;
        double bestD2 = Double.MAX_VALUE;
        double maxD2 = OTHER_TARGET_MAX_DISTANCE * OTHER_TARGET_MAX_DISTANCE;
        for (UUID otherId : HordeSpawner.getActiveWaveTargetIds(sl)) {
            if (otherId.equals(targetUUID)) continue;
            var e = HordeSpawner.findTarget(sl, otherId);
            if (!(e instanceof LivingEntity le) || !le.isAlive()) continue;
            if (le instanceof ServerPlayer p && (p.isCreative() || p.isSpectator())) continue;
            double d2 = le.distanceToSqr(mob);
            // 只在「附近」范围内换目标：超过这个距离说明它是另一波的事，
            // 当前波次的僵尸应该继续追击自己的触发者（或就近打原版目标），
            // 而不是横穿世界去追另一波。
            if (d2 > maxD2) continue;
            if (d2 < bestD2) {
                bestD2 = d2;
                best = le;
            }
        }
        return best;
    }

    /**
     * Goal 停止执行时调用：清空攻击目标，让僵尸停止攻击。
     */
    @Override
    public void stop() {
        refreshTimer = 0;
        mob.setTarget(null);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /**
     * 查找主目标实体（玩家或村民），存活才返回；找不到返回 null。
     * <p>服务端统一走 {@link HordeSpawner#findTarget}——它自带「getEntity 未命中就遍历实体表」的兜底，
     * 因为 {@code ServerLevel.getEntity} 的 UUID 索引对<b>已加载村民</b>不可靠。若裸查 getEntity，
     * 村民尸潮的僵尸会误判目标已消失。v0.1.66 起改为**主动就近兜底**（见 tick() 内的就近选敌逻辑），
     * 不再依赖原版索敌 Goal。
     */
    private LivingEntity findTarget() {
        if (targetUUID == null) return null;

        Entity entity;
        if (mob.level() instanceof ServerLevel serverLevel) {
            entity = HordeSpawner.findTarget(serverLevel, targetUUID);
        } else {
            entity = mob.level().getPlayerByUUID(targetUUID);
        }

        if (entity instanceof LivingEntity living && living.isAlive()) {
            return living;
        }
        return null;
    }

    // ==================== 四散逃跑逻辑 ====================

    /**
     * 【v0.2.90】出生点周围的候选地面点（中心 + 一圈 6 个），供四散时 createPath 使用。
     * <p>用候选集合而非单点：A* 会挑离僵尸最近的点，同波僵尸从不同点到达，不会挤成一列。
     * <p>出生点从 NBT 读（僵尸生成时写入）；老存档僵尸没有该字段 → 返回 null，
     * 调用方跳过本次导航（它们到 23460 会被直接清除，不会永久卡住）。
     */
    private static Set<BlockPos> spawnCandidates(Mob mob) {
        CompoundTag tag = mob.getPersistentData();
        if (!tag.contains(HordeSpawner.HORDE_SPAWN_POS_KEY)) return null;
        BlockPos base = BlockPos.of(tag.getLongOr(HordeSpawner.HORDE_SPAWN_POS_KEY, 0L));
        Set<BlockPos> set = new HashSet<>();
        set.add(base);
        for (int i = 0; i < 6; i++) {
            double angle = (Math.PI * 2 * i) / 6;
            int x = base.getX() + (int) Math.round(Math.cos(angle) * 3);
            int z = base.getZ() + (int) Math.round(Math.sin(angle) * 3);
            set.add(new BlockPos(x, base.getY(), z));
        }
        return set;
    }

    /** 路径行进中的补发间隔（tick）：走完当 tick 会立刻重发，这里只做兜底 */
    private static final int REPATH_INTERVAL_TICKS = 20;
    /** 距上次重发的计时器 */
    private int repathTimer = 0;
    /** 「换打其它尸潮触发者」的最大距离（格）：v0.1.66 由 64 增大到 128（约 8 区块） */
    private static final double OTHER_TARGET_MAX_DISTANCE = 128.0;
    /** v0.1.67：所有尸潮目标都没有时，就近强索敌的半径（格），与其它触发者范围保持一致 */
    private static final double FALLBACK_TARGET_MAX_DISTANCE = 128.0;

    /** v0.1.66：找附近可攻击的原版目标（玩家/村民/铁傀儡），避免触发者死亡后站着发呆。
     *  与 20 tick 的 refreshTimer 合流，反击中的目标不会被覆盖（调用方已先 return）。 */
    private LivingEntity findNearestAttackableFallback() {
        if (!(mob.level() instanceof ServerLevel sl)) return null;
        double r = FALLBACK_TARGET_MAX_DISTANCE;
        AABB box = new AABB(mob.getX() - r, mob.getY() - r, mob.getZ() - r,
                mob.getX() + r, mob.getY() + r, mob.getZ() + r);
        java.util.List<net.minecraft.world.entity.Entity> found = sl.getEntities(mob, box,
                e -> e instanceof ServerPlayer || e instanceof Villager || e instanceof IronGolem);
        double bestD2 = r * r;
        LivingEntity best = null;
        for (net.minecraft.world.entity.Entity e : found) {
            if (!(e instanceof LivingEntity c) || c == mob || !c.isAlive()) continue;
            if (c instanceof ServerPlayer p && (p.isCreative() || p.isSpectator())) continue;
            double d2 = c.distanceToSqr(mob);
            if (d2 < bestD2) { bestD2 = d2; best = c; }
        }
        return best;
    }

}
