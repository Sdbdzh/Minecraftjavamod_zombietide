package com.enik.zombietide.client;

import com.enik.zombietide.ModLog;

import com.enik.zombietide.config.ClientHudConfig;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.network.ModMessages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.npc.villager.Villager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端 HUD：在屏幕左上角显示当前模组天数（"DAY X"），可选显示附近村民列表。
 * <p>
 * - 单行显示：`DAY X`（如 `DAY 5`），X 为该玩家的模组天数
 * - 尸潮当天：`DAY X` **红色字体**显示（【v0.2.169 修 #348】红字判定只用 `syncedWaveActive`（强制红）
 *   与 `syncedHordeDayToday`（二态整天红）；窗口版 `hordeDay` 只供雾色，不参与红字）
 * - 其余天数：正常颜色；未同步到时显示 `DAY --`
 * - 模组天数来自服务端同步（`PlayerModDayPayload`），客户端不再用世界时间推算
 * - 位置完全由本机 `ClientHudConfig` 的 `hudX` / `hudY` 决定（屏幕绝对坐标，左上为原点）；
 *   `hudPosition` 是历史保留字段，**当前不参与渲染**
 * - 村民列表默认**关闭**（世界级开关 `villagerListEnabled`，v0.2.144 起由 OP 统一控制），开启后在 `villagerHordeX/Y` 处按距离列出
 */
public class ZombietideHud {

    // ==================== 【v0.2.201】HUD 自适应（尺寸/位置等比缩放） ====================

    /**
     * 基准画布（GUI 逻辑像素）：开发者实机基准 —— 3200×1800 屏幕 + 窗口最大化（有任务栏）+ 界面尺寸 4
     * → GUI 约 800×430。基准下自适应系数 k = 1.0，渲染与既有默认值逐像素一致。
     */
    public static final float HUD_REF_GUI_W = 800.0F;
    public static final float HUD_REF_GUI_H = 430.0F;
    /** 缩放下限（极小窗口时避免文字小到不可读）；上限不设，等比放大保持观感 */
    private static final float HUD_ADAPT_MIN = 0.4F;

    /** 当前窗口 GUI 尺寸相对基准画布的自适应系数 */
    public static float adaptiveScale(Minecraft minecraft) {
        if (minecraft == null || minecraft.getWindow() == null) return 1.0F;
        return adaptiveScale(minecraft.getWindow().getGuiScaledWidth(),
                minecraft.getWindow().getGuiScaledHeight());
    }

    /** 自适应系数 = min(宽比, 高比)，下限 {@link #HUD_ADAPT_MIN} */
    public static float adaptiveScale(int guiW, int guiH) {
        if (guiW <= 0 || guiH <= 0) return 1.0F;
        float k = Math.min(guiW / HUD_REF_GUI_W, guiH / HUD_REF_GUI_H);
        return Math.max(HUD_ADAPT_MIN, k);
    }

    /**
     * 【v0.2.204 修 HUD 发虚】把缩放吸附到整数倍。
     * <p>MC 字体与皮肤贴图按像素网格采样，非整数倍缩放（自适应系数 k 常见如 1.333）会让笔画/像素块
     * 采样不均，观感发虚/发糊。≥1 的值四舍五入到最近整数（至少 1）；&lt;1 的值保持原样
     * （与原实现一致，避免改变玩家已调好的小字号设定）。
     */
    public static float crispScale(float s) {
        if (s < 1.0F) return s;
        return Math.max(1.0F, Math.round(s));
    }

    /**
     * 【v0.2.178】HUD 位置编辑的「示例数据」模式。
     * <p>编辑界面不能自己另画一套示例——那会与真实 HUD（由 {@code RenderGuiEvent.Post} 每帧渲染）
     * **重叠**，且字体/颜色/格式容易对不上。正确做法是让本类用**示例数据**走**同一套渲染代码**：
     * 进入编辑时把假数据塞进同步表，退出时清掉（服务端随后会重新下发真实值）。
     * <p>仅影响当前客户端，不涉及协议。
     */
    private static boolean layoutPreview = false;

    /** 【v0.2.181】进入示例模式前的**真实村民数据备份**：示例模式必须先把真实列表清空，
     *  否则真实村民与三个假村民会混在一起显示，而包围盒只按 3 行算 → 框对不上。 */
    private static Map<UUID, Integer> backupVillagerModDays;
    private static Map<UUID, String> backupVillagerProfessions;
    private static Map<UUID, double[]> backupVillagerPos;
    private static Map<UUID, Boolean> backupVillagerWaveActive;
    private static Map<UUID, Float> backupVillagerHordeProgress;
    private static Map<UUID, Boolean> backupVillagerHordeDayToday;
    /** 【v0.2.181】进入示例模式前的本玩家 waveActive 原值（进入时强制 false） */
    private static Boolean backupWaveActive;
    /**
     * 【v0.2.192 修 #426】示例模式是否**正在进行**。
     * <p>用于保证 {@link #exitLayoutPreview()} **幂等**：保存/取消/removed 三处都会调它，
     * 第二次调用时 {@code backupWaveActive} 已置空，若不加这个标志就会把
     * 「已恢复的真实 waveActive 条目」误删——导致玩家真实波次状态丢失。
     */
    private static boolean previewActive = false;

    /** 【v0.2.178】【v0.2.179 修正】进入示例模式：只写 HUD **显示**需要的字段。
     *  <p><b>绝不能塞 {@code syncedWaveActive}</b>：它同时是氛围系统（{@code ZombietideAtmosphere}
     *  的事件层）与镜头下沉的触发源——一塞就会「屏幕变红 + 视角下沉」。
     *  <p>HUD 的红色有两个来源（与类注释一致）：{@code syncedWaveActive}（强制红）
     *  或 {@code syncedHordeDayToday}（二态整天红）；本方法把前者置 false 只为关掉预览期的强制红，
     *  后者仍置 true 以保持「尸潮日」观感；
     *  次行只显示「血债 12」（{@code waveActive=false} 时不显示僵尸数与「尸潮进行中」）。
     */
    public static void enterLayoutPreview(UUID playerUuid) {
        if (previewActive) return;   // 幂等：重复进入不覆盖备份
        previewActive = true;
        layoutPreview = true;
        // 【v0.2.181】若真实正处在尸潮中（waveActive=true），镜头下沉会继续抖动、
        // 氛围也会被事件层激活 → 进入编辑前先备份并强制置 false，退出时恢复。
        backupWaveActive = syncedWaveActive.get(playerUuid);
        syncedWaveActive.put(playerUuid, false);
        syncedModDays.put(playerUuid, 12);
        syncedHordeDayToday.put(playerUuid, true);   // 让 DAY 12 显示为尸潮日红
        syncedDebt.put(playerUuid, 12);              // 次行：血债 12
        // 【v0.2.182】僵尸脸下方的「剩余僵尸：N」也走同步表，示例值 8，
        // 否则编辑界面会显示 0（看起来像没数据）。
        syncedOwnAliveZombies.put(playerUuid, 8);
        syncedHordeProgress.put(playerUuid, 1.0F);

        // 【v0.2.181】先备份并清空**真实**村民数据——否则真实村民会留在列表里，
        // 与下面三个假村民一起渲染（框只按 3 行算，必然对不上）。
        backupVillagerModDays = new HashMap<>(villagerModDays);
        backupVillagerProfessions = new HashMap<>(villagerProfessions);
        backupVillagerPos = new HashMap<>(villagerPos);
        backupVillagerWaveActive = new HashMap<>(villagerWaveActive);
        backupVillagerHordeProgress = new HashMap<>(villagerHordeProgress);
        backupVillagerHordeDayToday = new HashMap<>(villagerHordeDayToday);
        villagerModDays.clear();
        villagerProfessions.clear();
        villagerPos.clear();
        villagerWaveActive.clear();
        villagerHordeProgress.clear();
        villagerHordeDayToday.clear();

        // 村民列表：三个假村民，位置设在玩家附近（保证落在显示距离内）
        var mc = net.minecraft.client.Minecraft.getInstance();
        double px = mc.player != null ? mc.player.getX() : 0.0;
        double py = mc.player != null ? mc.player.getY() : 0.0;
        double pz = mc.player != null ? mc.player.getZ() : 0.0;
        String[] names = {"农民", "铁匠", "图书管理员"};
        int[] dists = {12, 25, 40};
        for (int i = 0; i < 3; i++) {
            UUID vid = UUID.nameUUIDFromBytes(("zombietide_preview_villager_" + i).getBytes());
            villagerModDays.put(vid, 12);
            villagerProfessions.put(vid, names[i]);
            villagerPos.put(vid, new double[]{px + dists[i], py, pz});
            villagerWaveActive.put(vid, true);
            villagerHordeProgress.put(vid, 1.0F);
            villagerHordeDayToday.put(vid, true);
        }
    }

    /** 【v0.2.178】退出示例模式：清掉假村民，让服务端下发覆盖回主 HUD 真实值 */
    public static void exitLayoutPreview() {
        if (!previewActive) return;  // 【v0.2.192 修 #426】幂等：没进入过就别动真实数据
        previewActive = false;
        layoutPreview = false;
        // 恢复本玩家的 waveActive（进入时被强制置 false）
        var mcPlayer = net.minecraft.client.Minecraft.getInstance().player;
        if (mcPlayer != null) {
            if (backupWaveActive != null) {
                syncedWaveActive.put(mcPlayer.getUUID(), backupWaveActive);
            } else {
                syncedWaveActive.remove(mcPlayer.getUUID());
            }
        }
        backupWaveActive = null;
        // 清掉全部村民数据（含三个假村民），再把进入前的真实数据放回去
        villagerModDays.clear();
        villagerProfessions.clear();
        villagerPos.clear();
        villagerWaveActive.clear();
        villagerHordeProgress.clear();
        villagerHordeDayToday.clear();
        if (backupVillagerModDays != null) {
            villagerModDays.putAll(backupVillagerModDays);
            villagerProfessions.putAll(backupVillagerProfessions);
            villagerPos.putAll(backupVillagerPos);
            villagerWaveActive.putAll(backupVillagerWaveActive);
            villagerHordeProgress.putAll(backupVillagerHordeProgress);
            villagerHordeDayToday.putAll(backupVillagerHordeDayToday);
            backupVillagerModDays = null;
            backupVillagerProfessions = null;
            backupVillagerPos = null;
            backupVillagerWaveActive = null;
            backupVillagerHordeProgress = null;
            backupVillagerHordeDayToday = null;
        }
        // 主 HUD 的假值（modDay / hordeDayToday / debt / progress）不清：
        // 服务端每秒同步一次，下一次下发就会覆盖回真实值；清了反而会短暂显示「DAY --」。
    }

    /**
     * 【v0.2.182】绘制僵尸脸 + 下方「剩余僵尸：N」。
     * <p>贴图是 64×64 的僵尸皮肤：脸部前脸 UV (8,8) 8×8，帽子/头发层 UV (40,8) 8×8，
     * 两层叠起来才是完整脸。用 {@code pose().scale(size/8)} 放大到配置的边长。
     * <p>{@code zombieFaceX == -1} 表示水平居中（屏幕宽度变化时仍居中）。
     */
    private static void renderZombieFace(GuiGraphicsExtractor guiGraphics, Minecraft minecraft,
                                         ZombietideConfig.HudConfig hud, int aliveCount, float k) {
        net.minecraft.resources.Identifier tex = zombieFaceTexture(minecraft);
        if (tex == null) return;

        // 【v0.2.201】尺寸/位置随 k 缩放；自动居中（-1）按当前屏幕宽度与实际尺寸计算
        // 【v0.2.204 修 HUD 发虚】边长吸附到 8 的整数倍 → pose.scale(size/8) 为整数倍，皮肤贴图采样不发糊
        int rawSize = Math.max(8, Math.round(hud.zombieFaceSize() * k));
        int size = Math.max(8, Math.round(rawSize / 8.0F) * 8);
        // 【v0.2.204 修 HUD 发虚】文字缩放吸附整数倍
        float textK = crispScale(k);
        int faceX = hud.zombieFaceX() < 0
                ? (minecraft.getWindow().getGuiScaledWidth() - size) / 2
                : Math.round(hud.zombieFaceX() * k);
        int faceY = Math.round(hud.zombieFaceY() * k);

        // ---- 脸脉冲：增加时放大、减少时缩小，两者都变红（350ms 内 sin 曲线往返） ----
        long nowMs = System.currentTimeMillis();
        float pulse = 1.0F;
        float red = 0.0F;
        if (facePulseStartMs > 0L) {
            long elapsed = nowMs - facePulseStartMs;
            if (elapsed >= FACE_PULSE_MS) {
                facePulseStartMs = 0L;
            } else {
                float t = elapsed / (float) FACE_PULSE_MS;          // 0 → 1
                float s = (float) Math.sin(t * Math.PI);            // 0 → 1 → 0
                pulse = 1.0F + (facePulseDir > 0 ? 0.30F : -0.20F) * s;
                red = s;
            }
        }

        float cx = faceX + size / 2.0F;
        float cy = faceY + size / 2.0F;
        float scl = (size / 8.0F) * pulse;

        guiGraphics.pose().pushMatrix();
        guiGraphics.pose().translate(cx, cy);
        guiGraphics.pose().scale(scl, scl);
        guiGraphics.pose().translate(-4.0F, -4.0F);   // 8×8 皮肤区域中心
        // 【26.1 迁移】GuiGraphics.setColor（全局着色）已移除，但 26.x 的 blit 重载带 int color 参数，
        // 语义与旧 setColor 一致：贴图颜色 × (color 通道 / 255)。用它精确复刻「只压绿/蓝 → 偏红」。
        int tint = 0xFFFFFFFF;
        if (red > 0.0F) {
            int gb = Math.round((1.0F - 0.65F * red) * 255.0F);
            gb = Math.max(0, Math.min(255, gb));
            tint = 0xFF000000 | (0xFF << 16) | (gb << 8) | gb;
        }
        guiGraphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                tex, 0, 0, 8.0F, 8.0F, 8, 8, 64, 64, tint);    // base layer（脸，u/v=8,8 是头部正面）
        guiGraphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                tex, 0, 0, 40.0F, 8.0F, 8, 8, 64, 64, tint);   // hat layer（眼睛/嘴/头发）
        guiGraphics.pose().popMatrix();

        // ---- 剩余数量（与脸水平居中） ----
        String text = "§c剩余僵尸：" + aliveCount;
        int tw = minecraft.font.width(text);
        int twScaled = Math.round(tw * textK);
        int textX = faceX + (size - twScaled) / 2;
        int textY = faceY + size + Math.round(2.0F * textK);
        guiGraphics.pose().pushMatrix();
        guiGraphics.pose().translate(textX, textY);
        guiGraphics.pose().scale(textK, textK);
        guiGraphics.text(minecraft.font, text, 0, 0, 0xFFFFFFFF, true);
        guiGraphics.pose().popMatrix();

        // ---- +/- 符号：出现时最大最亮，随后缩小 + 下坠（先快后慢）+ 变淡，共 1 秒 ----
        if (signStartMs > 0L) {
            long elapsed = nowMs - signStartMs;
            if (elapsed >= SIGN_ANIM_MS) {
                signStartMs = 0L;
            } else {
                float t = elapsed / (float) SIGN_ANIM_MS;                 // 0 → 1
                float ease = 1.0F - (1.0F - t) * (1.0F - t);              // ease-out（先快后慢）
                float scale = 1.8F - 1.2F * ease;                          // 1.8 → 0.6
                float fallY = 22.0F * ease * textK;                        // 0 → 22px 下坠（×textK）
                float alpha = 1.0F - 0.8F * ease;                          // 1 → 0.2
                String sign = signDir > 0 ? "+" : "-";
                int rgb = signDir > 0 ? 0xFFFF55 : 0x55FF55;   // 增加黄 / 减少绿
                // 注意：rgb 必须保持 6 位（无 alpha）——下一行要用 (alpha<<24) | rgb 组合，
                // 若这里带 0xFF alpha，按位或会把 alpha 位钉死成 FF，导致淡出动画失效
                int color = ((int) (alpha * 255.0F) & 0xFF) << 24 | rgb;
                int sw = minecraft.font.width(sign);
                float ax = textX + twScaled + 3.0F * textK + sw * textK / 2.0F;
                float ay = textY + minecraft.font.lineHeight * textK / 2.0F;
                guiGraphics.pose().pushMatrix();
                guiGraphics.pose().translate(ax, ay + fallY);
                guiGraphics.pose().scale(scale * textK, scale * textK);
                guiGraphics.text(minecraft.font, sign,
                        (int) (-sw / 2.0F), (int) (-minecraft.font.lineHeight / 2.0F), color, true);
                guiGraphics.pose().popMatrix();
            }
        }
    }

    /**
     * 【v0.2.182】僵尸脸贴图探针：只缓存**实体**，贴图路径每次现取。
     * <p>贴图路径是 {@code textures/entity/zombie/zombie.png} 这类**资源路径**，
     * 实际内容由资源管理器按材质包优先级解析——所以玩家装了僵尸材质包，
     * 这里画出来的就是材质包的脸，无需特殊处理。
     */
    // ==================== 僵尸数量变化动画（v0.2.183） ====================

    /** 脸缩放 + 变红的总时长 */
    private static final long FACE_PULSE_MS = 350L;
    /** +/- 符号的下坠动画时长 */
    private static final long SIGN_ANIM_MS = 1000L;

    /** 上一帧的剩余僵尸数（-1 = 无基准） */
    private static int lastAliveCount = -1;
    /** 上一帧的玩家 UUID：换玩家必须重置基准，否则会误判成一次巨大增减 */
    private static java.util.UUID lastAliveUuid;
    /** 脸脉冲开始时刻（0 = 无动画）；方向 +1 增加 / -1 减少 */
    private static long facePulseStartMs = 0L;
    private static int facePulseDir = 0;
    /** 符号动画开始时刻（0 = 无动画） */
    private static long signStartMs = 0L;
    private static int signDir = 0;

    /** 【v0.2.183】重置动画与基准（波次结束 / 断线 / 换玩家时调用） */
    private static void resetFaceAnimation() {
        lastAliveCount = -1;
        lastAliveUuid = null;
        facePulseStartMs = 0L;
        signStartMs = 0L;
        facePulseDir = 0;
        signDir = 0;
    }

    /**
     * 取僵尸脸的贴图路径（无世界时返回 null）。
     *
     * <p>【26.1 迁移】1.21.1 通过构造一个 {@code faceProbe} 僵尸实体 + 实体渲染器的
     * {@code getTextureLocation()} 动态取纹理。26.x 的实体渲染改为渲染状态（render state）模式，
     * {@code EntityRenderer.getTextureLocation} 已移除，纹理固定在渲染器常量里。
     * 这里直接硬编码原版路径 —— 材质包只要覆盖同名 {@code zombie.png} 依然生效，
     * 同时去掉了「实体探针 + 渲染器判空」这两条可能整块不画的失败路径。
     */
    private static net.minecraft.resources.Identifier zombieFaceTexture(
            net.minecraft.client.Minecraft mc) {
        if (mc.level == null) return null;
        return net.minecraft.resources.Identifier.withDefaultNamespace("textures/entity/zombie/zombie.png");
    }

    /** 【v0.2.179】当前是否处于 HUD 位置编辑的示例模式（氛围系统据此暂停） */
    public static boolean isLayoutPreview() {
        return layoutPreview;
    }

    /** 客户端缓存的服务端配置（由 ConfigToClientPayload handler 调 {@link #onConfigReceived} 注入） */
    private static ZombietideConfig clientConfig = null;

    /** 服务端同步的玩家模组天数（UUID -> modDay） */
    private static final Map<UUID, Integer> syncedModDays = new HashMap<>();
    /** 服务端同步的玩家尸潮是否进行中（对应 PlayerHordeData.waveActive） */
    private static final Map<UUID, Boolean> syncedWaveActive = new HashMap<>();
    /** 服务端同步的玩家血债（PlayerDebtData.getDebt） */
    private static final Map<UUID, Integer> syncedDebt = new HashMap<>();
    /** 服务端同步的全局统计（所有玩家共用同一份，按 UUID 存便于保持结构一致） */
    private static final Map<UUID, Integer> syncedActivePlayerHordes = new HashMap<>();
    private static final Map<UUID, Integer> syncedActiveVillagerHordes = new HashMap<>();
    private static final Map<UUID, Integer> syncedAliveHordeZombies = new HashMap<>();
    /** 【v0.2.141】当前玩家自己的存活尸潮僵尸数（DAY X 次行用；与全局统计区分） */
    private static final Map<UUID, Integer> syncedOwnAliveZombies = new HashMap<>();
    /** 服务端算好的「今天是否为该玩家的尸潮日」（支持固定/随机间隔） */
    private static final Map<UUID, Boolean> syncedHordeDay = new HashMap<>();
    /** 服务端同步的村民模组天数（UUID -> modDay；用于 HUD 附近村民显示） */
    private static final Map<UUID, Integer> villagerModDays = new HashMap<>();
    /** 村民职业名缓存（UUID -> profession，如“村民”、“牧羊人”、“图书管理员”） */
    private static final Map<UUID, String> villagerProfessions = new HashMap<>();

    /** 村民位置缓存（UUID -> x/y/z，用于 HUD 距离过滤） */
    private static final Map<UUID, double[]> villagerPos = new HashMap<>();

    /** 村民尸潮是否进行中（UUID -> waveActive；由服务端同步，用于信息层显示真实状态） */
    private static final Map<UUID, Boolean> villagerWaveActive = new HashMap<>();
    /** 服务端算好的「今天是否为该村民的尸潮日」 */
    private static final Map<UUID, Boolean> villagerHordeDayMap = new HashMap<>();
    /** 【v0.2.91】距下次尸潮预兆期开始的进度（0~1），驱动 DAY X 渐进红 */
    private static final Map<UUID, Float> syncedHordeProgress = new HashMap<>();
    private static final Map<UUID, Float> villagerHordeProgress = new HashMap<>();
    /** 【v0.2.94】今天是否为该目标的尸潮日（5 参，整天有效）。DAY X 二态模式用。 */
    private static final Map<UUID, Boolean> syncedHordeDayToday = new HashMap<>();
    private static final Map<UUID, Boolean> villagerHordeDayToday = new HashMap<>();

    /** 客户端缓存的 mod info 常驻显示开关（由服务端通过 InfoOverlayPayload 同步） */
    private static boolean infoOverlayEnabled = false;

    /** 接收服务端广播的配置（由 {@code ModMessages} 的 {@code ConfigToClientPayload} handler 调用） */
    public static void onConfigReceived(ZombietideConfig config) {
        clientConfig = config;
    }

    /**
     * 兜底默认值：必须是**稳定单例**。
     * <p>【v0.2.158】设置页每帧用 {@code getClientConfig() != this.config} 判断是否需要同步；
     * 若这里每次 new defaults，未收到服务端配置时该比较恒为 true，会把玩家正在编辑的值覆盖掉。
     */
    private static final ZombietideConfig FALLBACK_CONFIG = ZombietideConfig.defaults();

    /** 获取客户端缓存的配置（用于设置界面初始化） */
    public static ZombietideConfig getClientConfig() {
        return clientConfig != null ? clientConfig : FALLBACK_CONFIG;
    }

    /** 接收服务端同步的玩家模组天数（PlayerModDayPayload） */
    public static void onModDayReceived(UUID playerUuid, int modDay, boolean hordeDay, boolean waveActive, int bloodDebt,
                                        int activePlayerHordes, int activeVillagerHordes, int aliveHordeZombies,
                                        float hordeProgress, boolean hordeDayToday, int ownAliveZombies) {
        // 【v0.2.198 修 #481】预览态闸门：服务端每 20 tick 下发会覆盖 enterLayoutPreview 写入的示例值
        // → 拖拽时预览失效，且 syncedWaveActive 被写回 true 会误触发氛围事件层/镜头下沉。
        // 退出预览后下一次下发自然把真实值写回（现有逻辑已满足）。
        if (layoutPreview) return;
        syncedOwnAliveZombies.put(playerUuid, ownAliveZombies);
        syncedModDays.put(playerUuid, modDay);
        syncedHordeDay.put(playerUuid, hordeDay);
        syncedHordeProgress.put(playerUuid, hordeProgress);
        syncedHordeDayToday.put(playerUuid, hordeDayToday);
        syncedWaveActive.put(playerUuid, waveActive);
        syncedDebt.put(playerUuid, bloodDebt);
        syncedActivePlayerHordes.put(playerUuid, activePlayerHordes);
        syncedActiveVillagerHordes.put(playerUuid, activeVillagerHordes);
        syncedAliveHordeZombies.put(playerUuid, aliveHordeZombies);
    }

    /** 客户端视角：该玩家今天是不是尸潮日（服务端同步的权威值，不自行推算）。 */
    public static boolean isHordeDayFor(UUID playerUuid) {
        return Boolean.TRUE.equals(syncedHordeDay.get(playerUuid));
    }

    /** 客户端视角：该玩家的尸潮波次是否进行中。 */
    /**
     * 客户端视角：该玩家的尸潮波次是否进行中。
     * <p>【v0.2.171 起】同时是氛围**事件层**的判定源：{@code ZombietideAtmosphere} 的
     * {@code updateFogDrive} 与镜头下沉每 tick 都会调用它（不是死方法）。
     */
    public static boolean isWaveActiveFor(UUID playerUuid) {
        return Boolean.TRUE.equals(syncedWaveActive.get(playerUuid));
    }

    /** 客户端视角：该玩家当前血债值（仅 HUD 次行显示用）。 */
    public static int bloodDebtFor(UUID playerUuid) {
        return syncedDebt.getOrDefault(playerUuid, 0);
    }

    /** 【v0.2.141】客户端视角：该玩家**自己**的存活尸潮僵尸数（DAY X 次行用）。 */
    public static int aliveHordeZombiesFor(UUID playerUuid) {
        return syncedOwnAliveZombies.getOrDefault(playerUuid, 0);
    }

    /** 【v0.2.91】该玩家距下次尸潮预兆期开始的进度（0~1）。 */
    public static float hordeProgressFor(UUID playerUuid) {
        return syncedHordeProgress.getOrDefault(playerUuid, 0.0F);
    }

    /**
     * 【v0.2.91】DAY X 渐进红颜色：白 0xFFFFFFFF → 深红 0xFFFF3333 线性插值。
     * <p>返回 ARGB。注意：绘制时文字里**不能带颜色色码**（§c/§6/§e 会覆盖该参数），
     * 只能保留 §l（粗体）与 §r（重置）。
     */
    public static int argbForProgress(float p) {
        float t = Math.max(0.0F, Math.min(1.0F, p));
        int r = 255;
        int g = Math.round(255.0F + (0x33 - 255.0F) * t);
        int b = Math.round(255.0F + (0x33 - 255.0F) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 接收服务端同步的村民模组天数（VillagerModDayPayload） */
    public static void onVillagerModDayReceived(UUID villagerUuid, String registryKey, int modDay, double x, double y, double z, boolean waveActive, boolean hordeDay, float hordeProgress, boolean hordeDayToday) {
        // 【v0.2.198 修 #481】预览态闸门：真实村民不能混进预览列表，
        // 否则与 enterLayoutPreview 塞的 3 个假村民一起渲染，而包围盒只按 3 行算 → 必然对不上。
        if (layoutPreview) return;
        villagerModDays.put(villagerUuid, modDay);
        villagerWaveActive.put(villagerUuid, waveActive);
        villagerHordeDayMap.put(villagerUuid, hordeDay);
        villagerHordeProgress.put(villagerUuid, hordeProgress);
        villagerHordeDayToday.put(villagerUuid, hordeDayToday);
        thisBatchVillagers.add(villagerUuid); // 记录本批次收到的村民
        // 客户端本地化：直接使用 Minecraft Java 原版标准译名（entity.minecraft.villager.*）
        String localizedProfession = ModMessages.localizeProfession(registryKey);
        // 兜底：未命中翻译时去掉命名空间，避免 HUD 显示 minecraft:xxx
        if (localizedProfession.contains(":")) {
            String path = localizedProfession.substring(localizedProfession.lastIndexOf(':') + 1);
            localizedProfession = path.replace('_', ' ');
        }
        villagerProfessions.put(villagerUuid, localizedProfession);
        villagerPos.put(villagerUuid, new double[]{x, y, z});
    }

    /** 接收服务端同步的 mod info 常驻显示开关 */
    public static void onInfoOverlayReceived(boolean enabled) {
        infoOverlayEnabled = enabled;
        com.enik.zombietide.ModLog.info("[Zombietide] InfoOverlay received: enabled={}", enabled);
    }

    /**
     * 断线时清空所有服务端同步缓存（v0.1.60 修复 #123）。
     * <p>这些 Map 是 static，退出存档后数据仍在；若接着进入一个**没装本模组**的服务器，
     * 左上角会继续显示上一局的 `DAY X`（`hudEnabled` 默认 true，没有别的东西拦住它）。
     */
    public static void clearAllSynced() {
        // 【v0.2.183】断线时动画状态一并清掉
        resetFaceAnimation();
        clearAllSynced(true);
    }

    /**
     * @param clearSessionState 是否连同**会话级**状态一起清（{@code clientConfig} / {@code infoOverlayEnabled}）。
     *   <p>【v0.2.164 修 #321】断线/退出存档传 {@code true}；**重生/跨维度传 {@code false}**——
     *   服务端只在登录时广播配置，Clone 不重发，清掉后 {@code getClientConfig()} 会退化成
     *   {@code FALLBACK_CONFIG}（全默认），此时改任意世界级选项都会把整份默认配置推给服务端、
     *   覆盖存档里的其它自定义值；面板开关也会与服务端 {@code OVERLAY_STATE} 失配（要按两次才恢复）。
     */
    public static void clearAllSynced(boolean clearSessionState) {
        syncedModDays.clear();
        syncedHordeDay.clear();
        syncedWaveActive.clear();
        syncedDebt.clear();
        syncedActivePlayerHordes.clear();
        syncedActiveVillagerHordes.clear();
        syncedAliveHordeZombies.clear();
        syncedOwnAliveZombies.clear();
        villagerModDays.clear();
        villagerProfessions.clear();
        villagerPos.clear();
        villagerWaveActive.clear();
        villagerHordeDayMap.clear();
        syncedHordeProgress.clear();
        villagerHordeProgress.clear();
        syncedHordeDayToday.clear();
        villagerHordeDayToday.clear();
        thisBatchVillagers.clear();
        // 【v0.1.62 修复 #145】断线时也要清掉这两个静态字段，否则进入
        // 未安装本模组的服务器时，配置缓存与右上角面板开关仍残留上一局的值。
        // 【v0.2.164 修 #321】但重生/跨维度不能清（见 clearSessionState 说明）。
        if (clearSessionState) {
            clientConfig = null;
            infoOverlayEnabled = false;
        }
    }

    /** 本批次收到过数据的村民（广播结束时据此清理死掉/超出范围的条目） */
    private static final Set<UUID> thisBatchVillagers = ConcurrentHashMap.newKeySet();

    /** 广播开始标记（服务端每批次调用一次） */
    public static void onVillagerBroadcastStart() {
        thisBatchVillagers.clear();
    }

    /** 广播结束标记：清理不在本批次里的村民（死掉/超出范围/已移除） */
    public static void onVillagerBroadcastEnd() {
        // 【v0.2.198 修 #481】预览态闸门：假村民不在 thisBatchVillagers 里，
        // 不加守卫会被这里的 removeIf 清掉 → 预览列表瞬间变空。
        if (layoutPreview) return;
        villagerModDays.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        villagerProfessions.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        villagerPos.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        villagerWaveActive.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        villagerHordeDayMap.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        // 【v0.2.96】v0.2.91/94 新增的两个 Map 之前漏清理：
        // 村民离开范围/死亡后 progress 或 hordeDayToday 残留旧值，
        // 下次同名 UUID 重新出现但本批次尚未收到 payload 时，会用残留值渲染 →
        // 同一面板里出现「有些村民渐进红、有些像关闭」的不一致。
        villagerHordeProgress.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
        villagerHordeDayToday.keySet().removeIf(uuid -> !thisBatchVillagers.contains(uuid));
    }

    /**
     * HUD 渲染入口（由 ZombietideClientEvents.onRenderHud 在 RenderGuiEvent.Post 阶段调用）。
     *
     * @param guiGraphics GUI 绘图上下文
     * @param minecraft   客户端实例
     */
    public static void render(GuiGraphicsExtractor guiGraphics, Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null) return;
        // F1 隐藏 GUI 时一并隐藏（原版 HUD 层用 () -> !options.hideGui 控制，自定义 HUD 需自己判断）
        if (minecraft.options.hideGui) return;
        // 【v0.2.110】F3 调试屏幕打开时也隐藏，避免模组 HUD 和调试信息重叠
        if (minecraft.getDebugOverlay().showDebugScreen()) return;

        // 服务端配置：仅用于间隔/上限等玩法参数
        // 【v0.2.168 修 #397】必须走 getClientConfig()（内部是 FALLBACK_CONFIG 稳定单例）：
        // 直接 new defaults() 会让 render 热路径每帧分配 7 个对象（1 外层 + 6 子 record），
        // 也与同文件「兜底必须是稳定单例」的约定冲突。
        ZombietideConfig config = getClientConfig();
        // HUD 布局改用本机全局配置（不随存档）
        ZombietideConfig.HudConfig hud = ClientHudConfig.get();
        if (!hud.hudEnabled()) return;

        // 【v0.2.201】HUD 自适应：所有尺寸/位置按基准画布等比缩放（基准下 k=1，与旧渲染逐像素一致）
        float k = adaptiveScale(minecraft);
        int x = Math.round(hud.hudX() * k);
        int y = Math.round(hud.hudY() * k);
        // 【v0.2.204 修 HUD 发虚】dayScale 吸附整数倍（k=1 时与原值一致）
        float dayScale = crispScale(hud.hudScale() * k);
        boolean dayBold = hud.hudBold();

        // 尸潮当天：红色粗体，其余白色
        // 判定由服务端算好并随 PlayerModDayPayload 同步（HordeTimer.isHordeDay），
        // 同时支持固定间隔与随机间隔，客户端不再自行用 modDay % interval 推算
        UUID playerUuid = minecraft.player.getUUID();
        Integer modDay = syncedModDays.get(playerUuid);
        // 【v0.2.94】今天是不是尸潮日（整天，不看黄昏窗口）——二态模式的「尸潮日红」用它。
        // 注意：syncedHordeDay（窗口版）已不再用于雾色（v0.2.171 起雾色改由 fogDrive 驱动），这里也不再引用。
        boolean hordeDayToday = Boolean.TRUE.equals(syncedHordeDayToday.get(playerUuid))
                || Boolean.TRUE.equals(syncedWaveActive.get(playerUuid));
        String dayText;
        int dayColor = 0xFFFFFFFF;
        if (modDay != null) {
            if (ClientHudConfig.dayGradientRed()) {
                // 【v0.2.91】真 RGB 渐进红：白 → 深红(0xFFFF3333)，到预兆期开始刚好全红。
                // 仅「波次进行中」强制 1.0（保持深红）；尸潮日的进度由服务端同步的进度值决定。
                // 注意：文字里绝不能带颜色色码（§c/§6/§e 会覆盖 drawString 的颜色参数），只留 §l/§r。
                float p = hordeProgressFor(playerUuid);
                // 波次中强制全红（手动触发在非尸潮日时进度可能是 0，但正在打就该红）
                if (Boolean.TRUE.equals(syncedWaveActive.get(playerUuid))) p = 1.0F;
                dayColor = argbForProgress(p);
                dayText = "§r" + (dayBold ? "§l" : "") + "DAY " + modDay + "§r";
            } else if (hordeDayToday) {
                // 【v0.2.94】开关关闭 = 严格二态：**今天整天**是尸潮日（或波次中）→ 亮红。
                // 注意用 hordeDayToday（5 参，不看时刻），不是 hordeDay（只在黄昏窗口为 true）。
                dayText = dayBold ? "§r§c§lDAY " + modDay + "§r" : "§r§cDAY " + modDay + "§r";
            } else {
                // 非尸潮日：纯白
                dayText = "§r" + (dayBold ? "§l" : "") + "DAY " + modDay + "§r";
            }
        } else {
            dayText = "DAY --";
        }
        // 【v0.2.204 修 HUD 发虚】改为「整数像素平移 + 整数倍缩放 + 局部坐标 0,0」：
        // 旧写法 (int)(x/dayScale) 在非整数倍缩放下会丢亚像素、文字发虚/偏移。
        guiGraphics.pose().pushMatrix();
        guiGraphics.pose().translate(x, y);
        guiGraphics.pose().scale(dayScale, dayScale);
        guiGraphics.text(minecraft.font, dayText, 0, 0, dayColor);
        guiGraphics.pose().popMatrix();

        // 【v0.2.138】DAY X 次行：血债 / 存活尸潮僵尸数。
        // 只在有意义时显示：血债>0 或 波次中；都为 0/非波次时保持极简（只有 DAY X）。
        int debt = bloodDebtFor(playerUuid);
        int alive = aliveHordeZombiesFor(playerUuid);
        boolean waveActive = Boolean.TRUE.equals(syncedWaveActive.get(playerUuid));
        // 【v0.2.191】次行只保留血债，且**只在非波次时显示**：
        // - 「尸潮进行中」文字已删除——僵尸脸只在波次期间出现，本身已经表达了该状态，文字是冗余；
        // - 波次中让位给僵尸脸部件，避免「当前波次」与「下一波追加」两个时间尺度挤在同一处。
        boolean showDebt = ClientHudConfig.showDebt() && debt > 0 && !waveActive;
        if (showDebt) {
            int subY = y + Math.round(10 * dayScale);
            // 【v0.2.201】次行字号随 k 缩放；【v0.2.204 修 HUD 发虚】字号吸附整数倍
            float subScale = crispScale(k);
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().translate(x, subY);
            guiGraphics.pose().scale(subScale, subScale);
            guiGraphics.text(minecraft.font, "§c血债 " + debt, 0, 0, 0xFFFFFFFF, false);
            guiGraphics.pose().popMatrix();
        }

        // ==================== 僵尸脸部件（v0.2.182） ====================
        // 常驻，但只在该玩家尸潮波次期间显示；位置 -1 = 水平自动居中。
        // 【v0.2.183】检测剩余僵尸数变化 → 触发脸脉冲与 +/- 符号动画
        boolean newPlayer = !playerUuid.equals(lastAliveUuid);
        if (layoutPreview) {
            // 编辑界面数据固定，不播放动效（否则进界面那一刻会误触发一次）
            lastAliveCount = alive;
            lastAliveUuid = playerUuid;
            facePulseStartMs = 0L;
            signStartMs = 0L;
        } else if (!waveActive) {
            // 波次结束：清基准，避免下次开波第一帧被当成「大量增加」
            resetFaceAnimation();
        } else if (newPlayer) {
            lastAliveUuid = playerUuid;
            lastAliveCount = alive;
        } else if (lastAliveCount >= 0 && alive != lastAliveCount) {
            long nowMs = System.currentTimeMillis();
            facePulseStartMs = nowMs;
            signStartMs = nowMs;
            facePulseDir = alive > lastAliveCount ? 1 : -1;
            signDir = facePulseDir;
            lastAliveCount = alive;
        } else {
            lastAliveCount = alive;
        }

        boolean faceVisible = (waveActive || layoutPreview) && ClientHudConfig.showAliveCount();
        if (faceVisible) {
            renderZombieFace(guiGraphics, minecraft, hud, alive, k);
        }

        // HUD 最多同时显示配置数量的村民条目：按距离从近到远排序
        int villagerX = Math.round(hud.villagerHordeX() * k);
        int villagerY = Math.round(hud.villagerHordeY() * k);
        // 【v0.2.204 修 HUD 发虚】≥1 时吸附整数倍；<1 保持原值（与原实现一致）
        float villagerScale = crispScale(hud.villagerHordeScale() * k);
        boolean villagerBold = hud.villagerHordeBold();
        // 【v0.2.162 修 #306】行距必须随缩放变化：屏幕像素 = 行高 × scale + 2。
        // 旧实现固定 12px，而文字高度是 font.lineHeight × scale —— scale > 1 时
        // (2.0 时文字约 18px) 相邻两行直接重叠，scale 越大叠得越狠。
        int rowOffset = (int) Math.ceil(Math.max(1, minecraft.font.lineHeight) * villagerScale)
                + Math.max(1, Math.round(2.0F * k));
        int maxRows = hud.villagerHordeMaxEntries();
        if (maxRows < 1) maxRows = 1;
        // 【v0.1.66】按 GUI 缩放后的屏幕高度限制行数：之前只受 maxEntries 控制，
        // 把条目数或 villagerY 配大后，最后几行会被画到屏幕下方之外。
        // rowOffset 已是「屏幕像素」（含 scale），可直接与 GUI 高度比较；
        // 绘制时再用 /scale 换回 pose 局部坐标，乘回去正好落在这个像素位置上。
        int guiHeight = minecraft.getWindow().getGuiScaledHeight();
        int textHeightPx = rowOffset;
        int usableHeight = guiHeight - villagerY - textHeightPx;
        int maxRowsByScreen = usableHeight <= 0 ? 0 : usableHeight / rowOffset;
        int displayRows = Math.min(maxRows, maxRowsByScreen);
        int rowCount = 0;

        // 只有开启“显示附近村民尸潮信息”时才渲染村民行
        // 【v0.2.144】村民列表改为世界级开关（全员统一，需 OP），读服务端下发的 config
        // 【v0.2.178】示例模式下强制渲染村民列表：否则「列表未开启」时看不到它，也就没法调位置
        if (config.villagerListEnabled() || layoutPreview) {
            // 收集附近村民的模组天数（服务端已同步，客户端按距离过滤，再按距离排序显示）
            double playerX = minecraft.player.getX();
            double playerY = minecraft.player.getY();
            double playerZ = minecraft.player.getZ();
            double maxDist = hud.villagerHordeDisplayRange();
            if (maxDist < 1) maxDist = 1;
            double maxDistSqr = maxDist * maxDist;
            List<Map.Entry<UUID, Integer>> nearbyVillagers = new ArrayList<>();
            for (var entry : villagerModDays.entrySet()) {
                double[] p = villagerPos.get(entry.getKey());
                if (p == null) continue;
                double dx = p[0] - playerX, dy = p[1] - playerY, dz = p[2] - playerZ;
                // 【v0.2.198 修 #480】预览态放开距离过滤：3 个假村民的距离固定 12/25/40，
                // 显示距离配小时会被过滤掉，而 HudLayoutScreen 包围盒仍按 3 行算 → 框与实际渲染不符。
                // 预览态必须 3 个全渲染，包围盒公式才成立。
                if (!layoutPreview && dx * dx + dy * dy + dz * dz > maxDistSqr) continue;
                nearbyVillagers.add(entry);
            }
            // 按距离从近到远排序（最近的优先显示）
            nearbyVillagers.sort((a, b) -> {
                double[] pa = villagerPos.get(a.getKey());
                double[] pb = villagerPos.get(b.getKey());
                double da = (pa[0] - playerX) * (pa[0] - playerX) + (pa[1] - playerY) * (pa[1] - playerY) + (pa[2] - playerZ) * (pa[2] - playerZ);
                double db = (pb[0] - playerX) * (pb[0] - playerX) + (pb[1] - playerY) * (pb[1] - playerY) + (pb[2] - playerZ) * (pb[2] - playerZ);
                return Double.compare(da, db);
            });

            for (var entry : nearbyVillagers) {
                if (rowCount >= displayRows) break;
                int villagerModDay = entry.getValue();
                String profession = villagerProfessions.getOrDefault(entry.getKey(), "村民");
                // 计算玩家到村民的直线距离（四舍五入整数）
                double[] p = villagerPos.get(entry.getKey());
                int dist = 0;
                if (p != null) {
                    double dx = p[0] - playerX, dy = p[1] - playerY, dz = p[2] - playerZ;
                    dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
                }
                // 仅 DAY X 参与颜色渐变；距离与职业名保持白色。
                // 判定由服务端算好并随 VillagerModDayPayload 同步，支持随机间隔。
                String professionSegment;
                if (villagerBold) {
                    professionSegment = "§r§l" + profession + "§r";
                } else {
                    professionSegment = profession;
                }

                String dayPartSegment;
                int daySegmentColor = 0xFFFFFFFF;
                if (ClientHudConfig.dayGradientRed()) {
                    // 【v0.2.91】每个村民按各自 lastTriggerDay/UUID 算进度，真 RGB 渐进红。
                    // 文字不能带颜色色码（会覆盖 drawString 颜色参数），只留 §l/§r。
                    float pv = villagerHordeProgress.getOrDefault(entry.getKey(), 0.0F);
                    // 【v0.2.96】与玩家侧对齐：只有「波次中」才强制全红。
                    // v0.2.94 玩家侧已从 hordeDay 改为 waveActive，村民侧漏改——
                    // 导致黄昏窗口内的村民被强制全红（看起来像二态关闭状态），
                    // 窗口外村民才按进度渐变，同一面板里两种表现混在一起。
                    if (Boolean.TRUE.equals(villagerWaveActive.get(entry.getKey()))) pv = 1.0F;
                    daySegmentColor = argbForProgress(pv);
                    dayPartSegment = "§r" + (villagerBold ? "§l" : "") + "DAY " + villagerModDay + "§r";
                } else if (Boolean.TRUE.equals(villagerHordeDayToday.get(entry.getKey()))
                        || Boolean.TRUE.equals(villagerWaveActive.get(entry.getKey()))) {
                    // 【v0.2.94】开关关闭 = 严格二态：该村民**今天整天**是尸潮日（或波次中）→ 亮红
                    dayPartSegment = villagerBold
                            ? "§r§c§lDAY " + villagerModDay + "§r"
                            : "§r§cDAY " + villagerModDay + "§r";
                } else {
                    // 非尸潮日：纯白（不再保留旧预兆黄/金渐变）
                    dayPartSegment = villagerBold
                            ? "§r§lDAY " + villagerModDay + "§r"
                            : "DAY " + villagerModDay + "§r";
                }

                String distSegment;
                // 距离永远不变红
                if (villagerBold) {
                    distSegment = "§r§l距离" + dist + "格§r";
                } else {
                    distSegment = "距离" + dist + "格";
                }

                // 【v0.2.91】三段独立绘制（颜色不同），用 font.width 推进光标。
                // 空格计入前一段宽度，避免相邻段重叠。
                guiGraphics.pose().pushMatrix();
                guiGraphics.pose().scale(villagerScale, villagerScale);
                int cursorX = (int) (villagerX / villagerScale);
                int rowY = (int) ((villagerY + rowOffset * (rowCount + 1)) / villagerScale);
                guiGraphics.text(minecraft.font, professionSegment, cursorX, rowY, 0xFFFFFFFF);
                cursorX += minecraft.font.width(professionSegment + " ");
                guiGraphics.text(minecraft.font, dayPartSegment, cursorX, rowY, daySegmentColor);
                cursorX += minecraft.font.width(dayPartSegment + " ");
                guiGraphics.text(minecraft.font, distSegment, cursorX, rowY, 0xFFFFFFFF);
                guiGraphics.pose().popMatrix();
                rowCount++;
            }
        }

        // 如果开启了 mod info 常驻显示，在右上角绘制完整信息（不重叠）
        int displayModDay = modDay != null ? modDay : 0;
        if (infoOverlayEnabled) {
            drawModInfoOverlay(guiGraphics, minecraft, config, displayModDay);
        }
        // 【v0.2.163 修 #320】删除 else 分支的 DEBUG 日志——render 每帧调用（约 60 次/秒），
        // 开 DEBUG 后会以 60 条/秒刷屏并迅速撑大日志文件，且热路径上白做 varargs 分配。
    }

    /** 间隔显示文本：固定显示「N天」，随机显示「min~max天(随机)」 */
    private static String intervalText(ZombietideConfig config, boolean isVillager) {
        boolean random = isVillager ? config.villagerIntervalRandom() : config.playerIntervalRandom();
        if (!random) {
            return (isVillager ? config.villagerIntervalDays() : config.playerIntervalDays()) + "天";
        }
        int min = isVillager ? config.villagerIntervalMin() : config.playerIntervalMin();
        int max = isVillager ? config.villagerIntervalMax() : config.playerIntervalMax();
        return min + "~" + max + "天(随机)";
    }

    /** 绘制 mod info 常驻屏幕信息（右上角，实时刷新，内容与 debug info 逐区对应） */
    private static void drawModInfoOverlay(GuiGraphicsExtractor guiGraphics, Minecraft minecraft, ZombietideConfig config, int modDay) {
        // 必须用 GUI 缩放后的宽度：drawString 用的是 GUI 坐标，用物理像素宽度会把面板推到屏幕外。
        // 宽度取 360：配置摘要在「随机间隔」模式下（如 5~9天(随机)）文字最宽，280 会被右侧裁掉。
        // Math.max 保证窄屏时贴左边，不会因为负数坐标画到屏幕外。
        int screenWidth = minecraft.getWindow().getGuiScaledWidth();
        int startX = Math.max(4, screenWidth - 360);
        int startY = 10;
        int lineHeight = 11;
        int lineCount = 0;

        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) return;
        UUID playerUuid = player.getUUID();

        // 标题
        guiGraphics.text(minecraft.font, "§r§c§l尸潮 实时信息§r", startX, startY, 0xFFFFFFFF);
        lineCount++;

        // 【v0.2.205】当前时间刻：绝对 dayTime 与日内相位（调试尸潮窗口/进度用，与 F3 同源）
        // 26.x：Level.getDayTime() 改名 getOverworldClockTime()
        long dayTime = level.getOverworldClockTime();
        long dayPhase = Math.floorMod(dayTime, 24000L);
        long dayIndex = Math.floorDiv(dayTime, 24000L);
        guiGraphics.text(minecraft.font, "§e当前时间刻: §f" + dayTime
                + " §7(DAY " + dayIndex + ", phase " + dayPhase + ")", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;

        // --- 配置摘要（与 debug info 的「配置摘要」区字段一致；间隔在各目标区单独显示）---
        guiGraphics.text(minecraft.font, "§b--- 配置摘要 ---", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;
        guiGraphics.text(minecraft.font, "§e玩家尸潮: §f" + (config.playerHordeEnabled() ? "§a开启" : "§c关闭")
                + " §e村民尸潮: §f" + (config.villagerHordeEnabled() ? "§a开启" : "§c关闭")
                + " §e全局上限: §f" + config.globalCap()
                + " §e血债模式: §f" + config.debtMode(), startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;

        // --- 玩家尸潮（字段与 /zombietide debug info 的「玩家尸潮」区一致）---
        Integer syncedModDay = syncedModDays.get(playerUuid);
        int pModDay = syncedModDay != null ? syncedModDay : modDay;
        // 用服务端同步的权威值，不自行推算（随机间隔下固定公式会错）
        boolean playerHordeDay = Boolean.TRUE.equals(syncedHordeDay.get(playerUuid));
        boolean playerWaveActive = Boolean.TRUE.equals(syncedWaveActive.get(playerUuid));
        int playerDebt = syncedDebt.getOrDefault(playerUuid, 0);

        guiGraphics.text(minecraft.font, "§b--- 玩家尸潮 ---", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;
        guiGraphics.text(minecraft.font, "§e玩家名: §f" + player.getScoreboardName()
                + " §eUUID: §f" + player.getStringUUID(), startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;
        guiGraphics.text(minecraft.font, "§eModDay: §f" + pModDay + "天"
                + (playerHordeDay ? " §c§l←尸潮日" : "")
                + " §e间隔: §f" + intervalText(config, false)
                + " §e血债: §f" + playerDebt
                + " §e进行中: §f" + (playerWaveActive ? "§a是" : "§c否"), startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;

        // --- 村民尸潮（字段与 debug info 的「村民尸潮」区一致，每个村民两行）---
        guiGraphics.text(minecraft.font, "§b--- 村民尸潮 ---", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;

        double playerX = player.getX(), playerY = player.getY(), playerZ = player.getZ();
        double maxDistSqr = 128.0 * 128.0;
        int villagerShown = 0;
        // 面板总高度上限。注意：村民列表之后还有固定的「全局统计」3 行（标题 + 2 行数据），
        // 以及村民为 0 时额外的 1 行提示。之前的写法只用 maxLines 卡村民循环，
        // 全屏时可见村民更多、行数顶到上限后，全局统计那 3 行会被画到屏幕下方之外。
        // 这里提前预留 4 行，保证任何情况下最后一行都落在屏内（非全屏同样受益）。
        int maxLines = (minecraft.getWindow().getGuiScaledHeight() - startY) / lineHeight;
        int villagerLineLimit = Math.max(0, maxLines - 4);

        for (var entry : villagerModDays.entrySet()) {
            if (lineCount + 2 > villagerLineLimit) break; // 每个村民占两行，给末尾全局统计留够行数
            double[] pos = villagerPos.get(entry.getKey());
            if (pos == null) continue;
            double dx = pos[0] - playerX, dy = pos[1] - playerY, dz = pos[2] - playerZ;
            if (dx * dx + dy * dy + dz * dz > maxDistSqr) continue;

            int vModDay = entry.getValue();
            String prof = villagerProfessions.getOrDefault(entry.getKey(), "村民");
            boolean vHordeDay = Boolean.TRUE.equals(villagerHordeDayMap.get(entry.getKey()));
            boolean vWaveActive = villagerWaveActive.getOrDefault(entry.getKey(), false);

            guiGraphics.text(minecraft.font, "§e职业名: §f" + prof
                    + " §eUUID: §f" + entry.getKey()
                    + " §e坐标: §f" + (int) Math.floor(pos[0]) + "," + (int) Math.floor(pos[1]) + "," + (int) Math.floor(pos[2]),
                    startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
            lineCount++;
            guiGraphics.text(minecraft.font, "§eModDay: §f" + vModDay + "天"
                    + (vHordeDay ? " §c§l←尸潮日" : "")
                    + " §e间隔: §f" + intervalText(config, true)
                    + " §e进行中: §f" + (vWaveActive ? "§a是" : "§c否"),
                    startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
            lineCount++;
            villagerShown++;
        }
        if (villagerShown == 0) {
            guiGraphics.text(minecraft.font, "§7(当前世界无村民)", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
            lineCount++;
        }

        // --- 全局统计 ---
        guiGraphics.text(minecraft.font, "§b--- 全局统计 ---", startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;
        guiGraphics.text(minecraft.font, "§e存活尸潮僵尸: §f" + syncedAliveHordeZombies.getOrDefault(playerUuid, 0)
                + " §e活跃玩家尸潮: §f" + syncedActivePlayerHordes.getOrDefault(playerUuid, 0)
                + " §e活跃村民尸潮: §f" + syncedActiveVillagerHordes.getOrDefault(playerUuid, 0)
                + " §e全局僵尸上限: §f" + config.globalCap(), startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
        lineCount++;
        guiGraphics.text(minecraft.font, "§e血债上限: §f" + config.debtCap() + " 只"
                + " §e自然生成屏蔽: §f" + (config.blockNaturalSpawn() ? "§a开启" : "§c关闭")
                + " §e阳光燃烧: §f" + (config.daylightBurn() ? "§a开启" : "§c关闭"), startX, startY + lineCount * lineHeight, 0xFFFFFFFF);
    }
}