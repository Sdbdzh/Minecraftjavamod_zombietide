package com.enik.zombietide.client;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ClientAtmosphereConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.UUID;

/**
 * 客户端氛围渲染（v0.2.70）：雾色、视距压缩、触发瞬间镜头下沉。
 * <p>
 * 状态来源全部是服务端已同步的权威值，客户端不自行推算：
 * <ul>
 *   <li>{@code omenStrength}（{@code OmenPayload}）—— 黄昏前 1 小时的预兆渐变，**驱动雾气从远及近**</li>
 *   <li>{@link ZombietideHud#isWaveActiveFor} —— **事件层**：波次进行中即给出氛围基线（v0.2.171 起启用）</li>
 *   <li>{@code threatStrength}（{@code ThreatPayload}）—— <b>威胁态（被任意活跃尸潮僵尸锁定，不限距离）</b>期间，
 *       按附近 64 格内活跃尸潮僵尸数换算的威胁强度（0~1），叠加压迫；只是「附近有僵尸」不算</li>
 * </ul>
 * <p>
 * <b>三层驱动（v0.2.171）</b>：雾/视距统一由 {@code fogDrive = max(预兆, 事件, 强化威胁)} 驱动，
 * 保证预兆期→触发→僵尸逼近**数值连续、没有跳变**：
 * <ul>
 *   <li><b>预兆期（12000~13000）</b>：视距从正常渐进压到 160、雾色同步变冷——雾从远处缓缓逼近</li>
 *   <li><b>波次中</b>：事件层基线保持 160 / 0.78；僵尸贴近时强化威胁叠加到 96 / 0.62</li>
 *   <li><b>红边</b>：只用原始 {@code threatStrength}，**不参与三层驱动**（作为「周围僵尸数」的指示器）</li>
 * </ul>
 * 注：尸潮日**白天（0~12000）不做常驻偏冷**。
 * （v0.2.163 修 #318 / v0.2.171 引入三层驱动与预兆渐进雾气。）
 * 所有效果都可通过 {@link ClientAtmosphereConfig} 关闭；总开关关闭后一律不生效。
 * <p><b>注意</b>：本类只能通过 {@code @EventBusSubscriber(value = Dist.CLIENT)} 注册，
 * 绝不能在主类里引用（专用服务器会因加载客户端类而崩溃）。
 */
@EventBusSubscriber(modid = EnikZombietide.MODID, value = Dist.CLIENT)
public final class ZombietideAtmosphere {

    /** 触发瞬间镜头下沉持续时长（tick） */
    private static final int TRIGGER_SHAKE_TICKS = 20;
    /** 镜头下沉幅度（度），刻意做得极轻，避免晕动 */
    private static final float TRIGGER_SHAKE_DEGREES = 4.0F;   // 【v0.2.117】1.5°→4°（原来几乎感觉不到）

    private static int clientTicks = 0;
    private static int waveStartTick = -10000;
    private static boolean lastWaveActive = false;
    /** 触发闪光截止 tick（客户端 tick 计数），0 表示当前无闪光 */
    private static int flashUntilTick = 0;
    /** 尸潮预兆强度 0~1（v0.2.78，服务端同步）；黄昏前逐渐增强，触发后归零 */
    private static float omenStrength = 0.0F;
    /** 服务端下发的威胁强度目标值（0~1 连续值，v0.2.121 起不再是 0/1） */
    private static float threatTarget = 0.0F;
    /** 客户端插值后的威胁强度（0~1），用于雾/视距淡入淡出 */
    private static float threatStrength = 0.0F;
    /** 威胁淡入淡出速度：每 tick 变化量（20 tick = 1 秒完成过渡） */
    private static final float THREAT_LERP_STEP = 0.05F;

    // ==================== 三层驱动（v0.2.171） ====================

    /** 事件层基线起点：波次刚开始时（触发瞬间）的雾驱动值 */
    private static final float EVENT_BASE_START = 0.35F;
    /** 事件层基线终点：夜深时（接近日出）略微加重 */
    private static final float EVENT_BASE_END = 0.50F;
    /** 事件层起止相位：触发窗口起点 ~ 起火时刻 */
    private static final long EVENT_PHASE_START = 13000L;
    private static final long EVENT_PHASE_END = 23460L;
    /** 预兆强度起点（服务端固定 0.30），映射到驱动值时按 0→1 归一 */
    private static final float OMEN_RAW_START = 0.30F;
    /** 强化威胁倍率：20 只（0.38）→ 0.50，让逼近的压迫感更明显 */
    private static final float THREAT_BOOST = 1.3F;
    /** 雾驱动值：上升步长（10 tick 完成）与下降步长（40 tick ≈ 2 秒，任何来源的下降都不硬切） */
    private static final float DRIVE_RISE_STEP = 0.10F;
    private static final float DRIVE_FALL_STEP = 0.025F;

    /** 驱动值关键点 → 视距 / 雾色（分段线性） */
    private static final float DRIVE_KEY_EVENT = 0.35F;
    private static final float DRIVE_KEY_THREAT = 0.50F;
    private static final float FAR_AT_EVENT = 160.0F;
    private static final float FAR_AT_THREAT = 96.0F;
    private static final float COLOR_AT_EVENT = 0.78F;
    private static final float COLOR_AT_THREAT = 0.62F;

    /** 统一雾驱动值（0~1，已平滑）：雾色与视距都用它 */
    private static float fogDrive = 0.0F;
    /**
     * 【v0.2.206 修】血月专用驱动值（0~1，已平滑）：只由**当前玩家自己的尸潮**驱动
     * （① 预兆层 + ② 事件层），**不含 ③ 威胁层**。
     * <p>旧实现 bloodMoonStrength() 直接读 fogDrive → 附近有村民尸潮的僵尸、或玩家被任何尸潮僵尸
     * 索敌时，威胁层把 fogDrive 顶起来，月亮也会变血月。血月只应属于玩家自己的尸潮夜。
     */
    private static float bloodMoonDrive = 0.0F;
    /** 闪光总时长（tick）：v0.2.116 由 12（0.6s）延长到 24（1.2s），短促但不至于一闪而过 */
    private static final int FLASH_TICKS = 24;

    private ZombietideAtmosphere() {
    }

    /** 收到服务端的尸潮触发闪光包：记录一个短促闪烁窗口。 */
    public static void onHordeFlash() {
        flashUntilTick = clientTicks + FLASH_TICKS;
        // 【v0.2.117】镜头下沉的第一条触发源：尸潮触发包。
        // 触发瞬间僵尸还在 150 格外、威胁强度=0，靠 threatTarget 上升沿会永不触发，
        // 因此以触发包为准。第二条源见 onClientTick（威胁重现时补触发）。
        waveStartTick = clientTicks;
    }

    /** 收到服务端的预兆强度（0~1）。 */
    public static void onOmenReceived(float strength) {
        omenStrength = Math.max(0.0F, Math.min(1.0F, strength));
    }

    /** 收到服务端的威胁强度（0~1 连续值）；实际强度由客户端逐 tick 插值，实现淡入淡出。 */
    public static void onThreatReceived(float strength) {
        threatTarget = Math.max(0.0F, Math.min(1.0F, strength));
    }

    /** 当前威胁强度（0~1，已插值），供雾/视距使用 */
    public static float threatStrength() {
        return threatStrength;
    }

    /**
     * 【v0.2.173】血月强度（0~1）：供天空染色、地面红光与月亮 Mixin 使用。
     * <p>按 {@code bloodMoonDrive / 事件层基线} 归一——预兆期从 0 渐进到 1，**触发时刚好满**，
     * 整夜保持 1.0，日出随驱动值 2 秒褪去。血月开关关闭时恒为 0。
     * <p>【v0.2.206 修】只读 {@link #bloodMoonDrive}（玩家自己的尸潮：预兆 + 波次），不读
     * {@link #fogDrive}——后者含威胁层（附近任何尸潮僵尸，包括村民尸潮、被索敌），
     * 旧实现会让「附近有村民尸潮 / 被索敌」时月亮也变血月。
     */
    public static float bloodMoonStrength() {
        if (!ClientAtmosphereConfig.bloodMoonEnabled()) return 0.0F;
        if (bloodMoonDrive <= 0.0F) return 0.0F;
        return Math.min(1.0F, bloodMoonDrive / DRIVE_KEY_EVENT);
    }

    /**
     * 【v0.2.209】创造/旁观玩家完全不参与氛围（雾色、视距、暗角、红边、血月、触发闪烁、镜头下沉）。
     * <p>服务端已把创造/旁观从威胁态、预兆、闪光、drone 里过滤掉；这里是客户端兜底——
     * 切模式瞬间或残留 payload（例如刚切创造时威胁强度还在衰减）也不会看到任何氛围。
     * 尸潮事件本身（标题、旁白、音效、HUD）不受影响。
     */
    public static boolean isCreativeOrSpectator(Minecraft mc) {
        return mc.player != null && (mc.player.isCreative() || mc.player.isSpectator());
    }

    /** 断线/换世界时清掉氛围状态，避免重连后误用上一局的 waveStartTick。 */
    public static void reset() {
        clientTicks = 0;
        waveStartTick = -10000;
        lastWaveActive = false;
        flashUntilTick = 0;
        omenStrength = 0.0F;
        threatTarget = 0.0F;
        threatStrength = 0.0F;
        fogDrive = 0.0F;
        bloodMoonDrive = 0.0F;
    }

    /** 每客户端 tick 插值威胁强度（淡入淡出），并记录「威胁刚出现」供镜头下沉。 */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        clientTicks++;
        // 威胁强度向目标值线性靠拢（20 tick 完成 0↔1 过渡）
        if (threatStrength < threatTarget) {
            threatStrength = Math.min(threatTarget, threatStrength + THREAT_LERP_STEP);
        } else if (threatStrength > threatTarget) {
            threatStrength = Math.max(threatTarget, threatStrength - THREAT_LERP_STEP);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            lastWaveActive = false;
            return;
        }
        // 镜头下沉的第二条触发源：进入尸潮事件层（v0.2.171 改）。
        // 旧阈值 threatTarget > 0.5F 需要附近 33 只以上僵尸，普通尸潮（20 只）永远触发不了；
        // 现在「波次进行中」即算，用于「进存档时尸潮已在进行」的补触发。
        // 【v0.2.198 修 #481】第二道防线：预览态不触发镜头下沉（与 L328 已有守卫口径一致）。
        // 【v0.2.209】创造/旁观不参与氛围：不记录 waveStartTick（镜头下沉触发源之一）
        boolean active = ZombietideHud.isWaveActiveFor(mc.player.getUUID())
                && !ZombietideHud.isLayoutPreview()
                && !isCreativeOrSpectator(mc);
        if (active && !lastWaveActive) {
            waveStartTick = clientTicks;
        }
        lastWaveActive = active;

        updateFogDrive(mc);
    }

    /**
     * 【v0.2.171】计算统一雾驱动值：预兆 / 事件 / 强化威胁三者取 max，并做快升慢降平滑。
     * <p>预兆期（12000~13000）由服务端预兆强度驱动，雾从远处缓缓压向玩家；
     * 预兆结束时驱动值正好等于事件层基线（0.35），触发后由事件层接管——**数值连续，无跳变**。
     * <p>下降用 2 秒慢速衰减（40 tick），任何来源的下降（预兆归零 / 威胁解除 / 日出）都不硬切。
     */
    private static void updateFogDrive(Minecraft mc) {
        // 【v0.2.179】HUD 位置编辑时把氛围驱动归零：雾色、视距、血月、暗角全部读 fogDrive，
        // 在这里清零即可一次性关掉所有氛围效果，不会因为编辑界面里的示例数据「屏幕变红」。
        // 【v0.2.202 修 #505】总开关关闭时同样归零：暗角只判 fogDrive > 0，不读总开关，
        // 之前关闭「启用氛围效果」后四角暗角仍会持续压暗。
        if (ZombietideHud.isLayoutPreview() || !ClientAtmosphereConfig.atmosphereEnabled()) {
            fogDrive = 0.0F;
            bloodMoonDrive = 0.0F;
            return;
        }
        // 【v0.2.209】创造/旁观完全不参与氛围：雾色/视距/暗角读 fogDrive、血月读 bloodMoonDrive，
        // 两个驱动归零即可一次性关掉全部视觉氛围（配合 onRenderGuiPre / 镜头守卫）
        if (isCreativeOrSpectator(mc)) {
            fogDrive = 0.0F;
            bloodMoonDrive = 0.0F;
            return;
        }
        // 【v0.2.206】ownTarget = 只属于「当前玩家自己的尸潮」（① 预兆 + ② 波次）；血月只认它
        float ownTarget = 0.0F;

        // ① 预兆层：服务端 0.30~1.0 → 归一到 0~1 → 映射到事件层基线量纲
        float omenNorm = (omenStrength - OMEN_RAW_START) / (1.0F - OMEN_RAW_START);
        omenNorm = Math.max(0.0F, Math.min(1.0F, omenNorm));
        ownTarget = Math.max(ownTarget, omenNorm * EVENT_BASE_START);

        if (mc.player != null && mc.level != null) {
            // ② 事件层：波次进行中 → 0.35 起，随夜深线性加重到 0.50
            if (ZombietideHud.isWaveActiveFor(mc.player.getUUID())) {
                long phase = Math.floorMod(mc.level.getOverworldClockTime(), 24000L);
                float t = (phase - EVENT_PHASE_START) / (float) (EVENT_PHASE_END - EVENT_PHASE_START);
                t = Math.max(0.0F, Math.min(1.0F, t));
                ownTarget = Math.max(ownTarget, EVENT_BASE_START + (EVENT_BASE_END - EVENT_BASE_START) * t);
            }
        }

        // ③ 强化威胁层：原始威胁值 × 1.3（20 只 0.38 → 0.50），上限 1.0
        // 【v0.2.206】只进 fogDrive（雾色/视距/暗角/音频），不进 bloodMoonDrive（血月）
        float target = Math.max(ownTarget, Math.min(1.0F, threatStrength * THREAT_BOOST));

        // 快升慢降：上升 10 tick、下降 40 tick（2 秒）
        if (fogDrive < target) {
            fogDrive = Math.min(target, fogDrive + DRIVE_RISE_STEP);
        } else if (fogDrive > target) {
            fogDrive = Math.max(target, fogDrive - DRIVE_FALL_STEP);
        }
        if (bloodMoonDrive < ownTarget) {
            bloodMoonDrive = Math.min(ownTarget, bloodMoonDrive + DRIVE_RISE_STEP);
        } else if (bloodMoonDrive > ownTarget) {
            bloodMoonDrive = Math.max(ownTarget, bloodMoonDrive - DRIVE_FALL_STEP);
        }
    }

    /** 【v0.2.171】驱动值 → 视距 far（分段线性：0→正常，0.35→160，0.5→96）；不会比正常视距更远 */
    private static float farForDrive(float drive, float normalFar) {
        if (drive <= 0.0F) return normalFar;
        float farEvent = Math.min(FAR_AT_EVENT, normalFar);
        float farThreat = Math.min(FAR_AT_THREAT, normalFar);
        if (drive <= DRIVE_KEY_EVENT) {
            return normalFar + (farEvent - normalFar) * (drive / DRIVE_KEY_EVENT);
        }
        if (drive <= DRIVE_KEY_THREAT) {
            return farEvent + (farThreat - farEvent)
                    * ((drive - DRIVE_KEY_EVENT) / (DRIVE_KEY_THREAT - DRIVE_KEY_EVENT));
        }
        return farThreat;
    }

    /** 【v0.2.171】驱动值 → 雾色系数（红绿蓝；蓝略高保留「脏冷灰」而不是纯灰） */
    private static float colorForDrive(float drive, float blueBias) {
        float base;
        if (drive <= 0.0F) {
            base = 1.0F;
        } else if (drive <= DRIVE_KEY_EVENT) {
            base = 1.0F + (COLOR_AT_EVENT - 1.0F) * (drive / DRIVE_KEY_EVENT);
        } else if (drive <= DRIVE_KEY_THREAT) {
            base = COLOR_AT_EVENT + (COLOR_AT_THREAT - COLOR_AT_EVENT)
                    * ((drive - DRIVE_KEY_EVENT) / (DRIVE_KEY_THREAT - DRIVE_KEY_EVENT));
        } else {
            base = COLOR_AT_THREAT;
        }
        return base + (drive > 0.0F ? blueBias * Math.min(1.0F, drive / DRIVE_KEY_THREAT) : 0.0F);
    }

    /**
     * 【v0.2.75】氛围效果的维度守卫：只在主世界生效。
     * <p>服务端同步的 waveActive 在换维度时保留（reconcileStaleWaves 会跳过非主世界玩家
     * 且不主动清 waveActive），所以下界/末地玩家的 syncedWaveActive 仍可能是 true。
     * 但音频侧（HordeBgmScheduler）已有 OVERWORLD 判断、进下界即停——若视觉不跟着停，
     * 就会出现「音频停了、雾还在」的音画不一致，甚至覆盖下界原生雾。
     * 与音频侧口径保持一致：只认主世界。
     */
    private static boolean inOverworld(Minecraft mc) {
        return mc.level != null && mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
    }

    /** 雾色：尸潮日轻微偏冷，波次中更冷更暗。 */
    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!ClientAtmosphereConfig.fogEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (!inOverworld(mc)) return;
        // 【v0.2.171】雾色统一由 fogDrive 驱动（预兆/事件/强化威胁取 max 并平滑），
        // 不再区分 hordeDay / threat / omen 三个分支——三者本来就该连续而不是跳变。
        if (fogDrive <= 0.0F) return;
        // 【v0.2.172 阶段 4】氛围强度缩放：factor = 1 + (base - 1) × intensity
        // （intensity 0.5~1.5；1.0 时与改造前完全一致）
        float k = ClientAtmosphereConfig.intensity();
        // 压蓝绿、留一点红，偏"脏"的冷灰；驱动值越高压得越狠
        event.setRed(event.getRed() * (1.0F + (colorForDrive(fogDrive, 0.0F) - 1.0F) * k));
        event.setGreen(event.getGreen() * (1.0F + (colorForDrive(fogDrive, 0.0F) - 1.0F) * k));
        event.setBlue(event.getBlue() * (1.0F + (colorForDrive(fogDrive, 0.06F) - 1.0F) * k));
    }

    /** 视距压缩：波次中把地形雾拉到 96 格，制造"看不见远处"的压迫。 */
    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!ClientAtmosphereConfig.fogEnabled()) return;
        if (event.getType() != net.minecraft.world.level.material.FogType.ATMOSPHERIC) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!inOverworld(mc)) return;
        // 【v0.2.171】预兆期也压视距（原来只判 threatStrength > 0，所以雾是触发后「啪」一下出现的）。
        // far 随驱动值减小 → 远处地形先被雾吞没，雾的边界从远及近向玩家推移。
        if (fogDrive <= 0.0F) return;

        // 【26.1 等价实现 · 源码核对 2026-12-19】26.x 的 FogData 拆成两组雾，fog.glsl 取两者最大值：
        //   total = max( linear(球面距离, environmentalStart, environmentalEnd),
        //                linear(柱面距离, renderDistanceStart, renderDistanceEnd) )
        //   - environmentalStart/End：环境雾（AtmosphericFogEnvironment 写；主世界晴天默认 0~1024，
        //     水/岩浆/细雪/致盲等由各自 FogEnvironment 写）。RenderFog 的 setNearPlaneDistance /
        //     setFarPlaneDistance 改的就是这一组。
        //   - renderDistanceStart/End：地形视距雾（柱面距离）。FogRenderer.setupFog 在触发 RenderFog
        //     **之前**已写好：end = 视距块数 R（有效视距区块 × 16），start = R - clamp(R/10, 4, 64)。
        // 1.21.1 的 FOG_TERRAIN 雾 = 柱面 + smoothstep，near=8、far=farForDrive(...)，setCanceled(true)
        // 把整组雾替换成这一条曲线。26.x 没有 cancel，但只要把柱面这条曲线的区间改成 [8, far]，
        // 取 max 后它在 d>8 全程压过环境雾（环境雾 d/1024 ≤ 0.16，柱面雾 8→far 线性到 1），
        // 效果与 1.21.1 等价（衰减曲线由 smoothstep 变线性，是原版着色器差异，无法改）。
        // 注：天空用 skyEnd、云用 cloudEnd（各自独立字段），改 renderDistance* 不影响天空/云。
        // 【v0.2.205-26.1.2 恢复】移植时曾「临时停用」（当时旧存档天空全黑，压缩雾后画面发黑误判为
        // 26.x 不支持）；新存档天空/雾色正常，按上面的等价实现恢复。
        FogData fog = event.getFogData();
        float originalFar = fog.renderDistanceEnd;   // = 视距块数 R
        if (originalFar <= 0.0F) return;
        float k = ClientAtmosphereConfig.intensity();
        float targetFar = farForDrive(fogDrive, originalFar);
        fog.renderDistanceStart = 8.0F;
        fog.renderDistanceEnd = originalFar + (targetFar - originalFar) * k;
    }

    /** 触发瞬间的镜头轻微下沉，1 秒内正弦回位。 */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        // 【v0.2.163 修 #319】补维度守卫与玩家判空：与雾色/视距/闪烁同口径。
        // 触发瞬间立刻穿过传送门进下界/末地时，雾与闪烁会立即停，镜头却还在抖 → 音画不一致。
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !inOverworld(mc)) return;
        if (isCreativeOrSpectator(mc)) return;   // 【v0.2.209】创造/旁观不参与氛围（含镜头下沉）
        if (!ClientAtmosphereConfig.cameraShakeEnabled()) return;
        int since = clientTicks - waveStartTick;
        if (since < 0 || since > TRIGGER_SHAKE_TICKS) return;
        float t = since / (float) TRIGGER_SHAKE_TICKS;
        float offset = (float) Math.sin(t * Math.PI) * TRIGGER_SHAKE_DEGREES;
        event.setPitch(event.getPitch() + offset);
    }

    /**
     * 触发瞬间的暗红闪烁（画在 HUD 之下）。
     * <p>用 {@code RenderGuiEvent.Pre} 而不是 Post——这样闪烁压在世界之上、HUD 之下，不会遮住文字。
     */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        // 【v0.2.75】主世界守卫：与音频侧口径一致，下界/末地不显示任何尸潮氛围
        // （包括触发闪烁——触发后立刻进传送门也不该在下界看到红屏）。
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !inOverworld(mc)) return;
        // 【v0.2.209】创造/旁观完全不参与氛围：红边、触发闪烁、血月天空/地面红光、暗角全部不画
        if (isCreativeOrSpectator(mc)) return;

        var g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();

        // 本事件（Pre）里画的内容都在 HUD 之下，不会遮住文字。
        // 触发闪烁的实现见 flash 渲染段（v0.2.171 起双脉冲，非线性衰减）。
        // 【v0.2.117】常驻红色边框：强度随威胁强度（= 附近 64 格内尸潮僵尸数量）实时变化。
        // 【v0.2.207】只有处于威胁态（被任意活跃尸潮僵尸锁定，不限距离）时才有 threatStrength；
        // 未被锁定（包括站在村民尸潮旁边的旁观者）为 0 → 不画。被远距离锁定、64 格内没僵尸时强度也为 0。
        // 【v0.2.179】HUD 位置编辑时不画红边：红边读真实威胁值，附近有僵尸会亮，干扰调位置
        if (ClientAtmosphereConfig.borderEnabled() && threatStrength > 0.0F && !mc.options.hideGui
                && !ZombietideHud.isLayoutPreview()) {
            int edgeW = Math.max(8, (int) (w * 0.18F));
            int edgeH = Math.max(8, (int) (h * 0.18F));
            int borderAlpha = ((int) (threatStrength * 130.0F) & 0xFF) << 24;  // 0~130（约 51%）
            int red = 0x5A0000;   // 暗红 RGB(90,0,0)
            int clear = 0x00000000;
            // 上/下：边缘暗红 → 中心透明
            g.fillGradient(0, 0, w, edgeH, borderAlpha | red, clear);
            g.fillGradient(0, h - edgeH, w, h, clear, borderAlpha | red);
            // 【v0.2.120】左右渐变覆盖整个屏幕高度（0~h），让四角与上下渐变自然衔接。
            // v0.2.119 只画中间段（edgeH~h-edgeH），导致上下角出现硬分界线。
            drawHorizontalGradient(g, 0, edgeW, 0, h, borderAlpha | red, clear);
            drawHorizontalGradient(g, w - edgeW, w, 0, h, clear, borderAlpha | red);
        }

        // 【v0.2.172 阶段 3】【v0.2.173 修正】血月：尸潮夜天空泛暗红。
        // 根因：v0.2.172 用 `fogDrive * 78` 算 alpha，但 fogDrive 在事件层基线只有 0.35~0.5，
        // 实际 alpha 只到 27~39（10~15%），叠上很暗的 0x4A0000 后**肉眼几乎看不出**。
        // 现在改用 bloodMoonStrength()（预兆期 0→1，触发时满）+ 更亮的红 + 峰值约 47%。
        float moon = bloodMoonStrength();
        if (moon > 0.0F && !mc.options.hideGui) {
            float k = ClientAtmosphereConfig.intensity();
            int skyAlpha = ((int) (Math.min(1.5F, moon * k) * 120.0F) & 0xFF) << 24;   // 峰值约 47%
            int skyBottom = (int) (h * 0.62F);   // 地平线大致位置
            g.fillGradient(0, 0, w, skyBottom, skyAlpha | 0x8A1010, 0x00000000);

            // 【v0.2.173】地面红光：全屏极淡的红雾，让**地面上的生物与方块被血月光染红**
            // （视觉上等价于环境光变红；alpha 压得很低，不影响战斗可读性）。
            int groundAlpha = ((int) (Math.min(1.5F, moon * k) * 44.0F) & 0xFF) << 24;   // 峰值约 17%
            g.fill(0, 0, w, h, groundAlpha | 0x7A0A0A);
        }

        // 【v0.2.172 阶段 3】暗角：四角轻微压暗（**独立于红边**，红边不在本次改动范围）。
        // 上/下两条纵向渐变暗带 + 左/右两条横向渐变暗带，四角叠加最暗。
        if (fogDrive > 0.0F && !mc.options.hideGui) {
            float k = ClientAtmosphereConfig.intensity();
            int darkAlpha = ((int) (Math.min(1.0F, fogDrive * k) * 96.0F) & 0xFF) << 24;  // 峰值约 38%
            int dark = darkAlpha;                 // 纯黑（RGB=0）
            int clear = 0x00000000;
            int bandH = (int) (h * 0.26F);
            int bandW = (int) (w * 0.22F);
            // 上 / 下：纵向渐变
            g.fillGradient(0, 0, w, bandH, dark, clear);
            g.fillGradient(0, h - bandH, w, h, clear, dark);
            // 左 / 右：横向渐变（复用 v0.2.119 的无竖条纹实现）
            drawHorizontalGradient(g, 0, bandW, 0, h, dark, clear);
            drawHorizontalGradient(g, w - bandW, w, 0, h, clear, dark);
        }

        // 触发瞬间的全屏暗红闪烁（短促），叠在边框之上
        if (flashUntilTick > clientTicks && ClientAtmosphereConfig.flashEnabled()) {
            int remain = flashUntilTick - clientTicks;
            float progress = remain / (float) FLASH_TICKS;   // 1 → 0
            // 【v0.2.171】改成「双脉冲」：1.2 秒内两次起伏（像心跳），比单次线性衰减更有冲击。
            // 脉冲 = |sin| 在 FLASH_TICKS 内走完两个半波；整体仍随 progress 衰减到 0。
            float pulse = Math.abs((float) Math.sin(remain * Math.PI / (FLASH_TICKS / 2.0F)));
            // 【v0.2.202 修 #526】progress 同时衰减，实际峰值约 132/255≈52%（remain=19 时），达不到 170
            int flashAlpha = ((int) (progress * (0.45F + 0.55F * pulse) * 170.0F) & 0xFF) << 24;
            g.fill(0, 0, w, h, flashAlpha | 0x3C0000);
        }
    }

    /**
     * 【v0.2.119】画纯水平渐变矩形：左边界 leftColor、右边界 rightColor，GPU 线性插值。
     * MC 自带 fillGradient 只做垂直渐变；逐列 fill 有可见竖条纹。
     * 直接塞 4 个顶点（左两个用 leftColor、右两个用 rightColor），插值天然平滑。
     */
    private static void drawHorizontalGradient(net.minecraft.client.gui.GuiGraphicsExtractor g,
                                               int x1, int x2, int y1, int y2,
                                               int leftColor, int rightColor) {
        // 【26.1 迁移】GuiGraphicsExtractor 已移除立即模式顶点绘制（bufferSource / RenderType / VertexConsumer
        // 全部删除，改为 RenderPipeline 渲染状态），且新 API 只有垂直渐变 fillGradient。
        // 这里改为分段竖条 fill 近似水平渐变：段宽 2px，在 1080p 下肉眼不可见。
        int width = x2 - x1;
        if (width <= 0) return;
        int segments = Math.max(1, width / 2);
        for (int i = 0; i < segments; i++) {
            float t = (i + 0.5F) / segments;
            int col = lerpArgb(leftColor, rightColor, t);
            int sx = x1 + width * i / segments;
            int ex = x1 + width * (i + 1) / segments;
            g.fill(sx, y1, ex, y2, col);
        }
    }

    /** ARGB 线性插值（供分段渐变用）。 */
    private static int lerpArgb(int c1, int c2, float t) {
        int a = (int) (((c1 >>> 24) & 0xFF) + ((((c2 >>> 24) & 0xFF) - ((c1 >>> 24) & 0xFF)) * t));
        int r = (int) (((c1 >> 16) & 0xFF) + ((((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * t));
        int gg = (int) (((c1 >> 8) & 0xFF) + ((((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * t));
        int b = (int) ((c1 & 0xFF) + (((c2 & 0xFF) - (c1 & 0xFF)) * t));
        return (a << 24) | (r << 16) | (gg << 8) | b;
    }
}
