package com.enik.zombietide.client.gui;

import net.minecraft.client.input.MouseButtonEvent;


import com.enik.zombietide.client.ZombietideHud;
import com.enik.zombietide.client.gui.settings.control.FlatButton;
import com.enik.zombietide.config.ClientHudConfig;
import com.enik.zombietide.config.ZombietideConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * 【v0.2.176】HUD 拖拽编辑界面。
 * <p>由设置页「HUD → 调整位置」进入：HUD 本身切到**示例数据模式**
 * （{@link ZombietideHud#enterLayoutPreview}）——**渲染代码与正式游玩完全同一套**，
 * 只是数据换成固定示例，因此字体 / 颜色 / 格式 / 行距绝对一致。
 * <p>本屏幕只负责：遮罩、提示、可拖框、居中按钮；**不自己画 HUD**（否则会与真实 HUD 重叠）。
 * <p>鼠标可直接拖动三个部件：
 * <ul>
 *   <li>① DAY X 主 HUD（{@code hudX/hudY}）</li>
 *   <li>② 村民尸潮列表（{@code villagerHordeX/villagerHordeY}）</li>
 *   <li>③ 僵尸脸（{@code zombieFaceX/zombieFaceY}，自动居中时不可拖）</li>
 * </ul>
 * <b>不含</b>「用命令开启的信息面板」（{@code infoOverlayEnabled}）——它的位置固定，不参与拖动。
 * <p>拖动期间坐标只写内存（{@link ClientHudConfig#setInMemory}），点「保存」才落盘；
 * 「取消」用 {@link ClientHudConfig#set} 把打开时的配置原样写回。
 * <p>按钮是设置页同款 {@link FlatButton}（自绘扁平），不用原版 widget。
 */
public class HudLayoutScreen extends Screen {

    private final Screen parent;
    /** 打开时的磁盘 HUD 配置：拖拽界面只以它为基线，不读取设置页未应用的 HUD 草稿；取消时原样恢复 */
    private final ZombietideConfig.HudConfig baseline;
    /** 【v0.2.202 修 #504】当前编辑中的 HUD 配置（磁盘基线 + 拖拽结果），保存时只写它 */
    private ZombietideConfig.HudConfig currentHud;

    private int hudX;
    private int hudY;
    private int villagerX;
    private int villagerY;
    /** 【v0.2.182】僵尸脸位置（配置里 -1 表示居中，这里先换算成实际坐标再拖） */
    private int faceX;
    private int faceY;

    /** 正在拖动的部件：0=无，1=主 HUD，2=村民列表 */
    private int dragging = 0;
    /** 按下点相对部件左上角的偏移，拖动时保持 */
    private int grabDx;
    private int grabDy;

    private FlatButton cancelBtn;
    private FlatButton saveBtn;

    public HudLayoutScreen(Screen parent) {
        super(Component.literal(tr("zombietide.hudlayout.title")));
        this.parent = parent;
        // 【v0.2.202 修 #504】拖拽界面只编辑「位置」，基线取自磁盘（ClientHudConfig.get()），
        // 不读取设置页未应用的 HUD 草稿——否则保存时会把设置页其它草稿项一并写盘（相当于替用户点了「应用」）。
        this.baseline = ClientHudConfig.get();
        this.currentHud = this.baseline;
        // 【v0.2.201】字段一律存「屏幕 GUI 像素」（= 基准画布坐标 × k）；写回配置时再 ÷k 换回基准坐标。
        float k = hudK();
        this.hudX = Math.round(baseline.hudX() * k);
        this.hudY = Math.round(baseline.hudY() * k);
        this.villagerX = Math.round(baseline.villagerHordeX() * k);
        this.villagerY = Math.round(baseline.villagerHordeY() * k);
        // -1 = 自动居中，换算成当前屏幕下的实际坐标
        int fs = faceSize();
        int guiW = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth();
        this.faceX = baseline.zombieFaceX() < 0 ? Math.max(0, (guiW - fs) / 2) : Math.round(baseline.zombieFaceX() * k);
        this.faceY = Math.round(baseline.zombieFaceY() * k);
    }

    /** 【v0.2.201】HUD 自适应系数（与 ZombietideHud.render 同一算法）；框与 HUD 用同一个 k 换算 */
    private static float hudK() {
        return ZombietideHud.adaptiveScale(net.minecraft.client.Minecraft.getInstance());
    }

    @Override
    protected void init() {
        super.init();
        // 两个按钮并排在**屏幕正中心**
        int bw = 120;
        int gap = 8;
        int totalW = bw * 2 + gap;
        int bx = this.width / 2 - totalW / 2;
        int by = this.height / 2;
        this.cancelBtn = new FlatButton(bx, by, bw, 20,
                Component.literal(tr("zombietide.hudlayout.cancel")), false, this::onCancel);
        this.saveBtn = new FlatButton(bx + bw + gap, by, bw, 20,
                Component.literal(tr("zombietide.hudlayout.save")), true, this::onSave);
        // 【v0.2.178】让 HUD 本身用示例数据渲染（渲染代码同一套）
        if (this.minecraft != null && this.minecraft.player != null) {
            ZombietideHud.enterLayoutPreview(this.minecraft.player.getUUID());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // 半透明黑遮罩：压暗世界但不完全挡住，便于对齐
        g.fill(0, 0, this.width, this.height, 0x99000000);

        // 顶部提示
        g.text(this.font, tr("zombietide.hudlayout.hint"), 8, 8, 0xFFFFFF55, true);

        // 【v0.2.178】HUD 由 ZombietideHud（RenderGuiEvent.Post）用示例数据渲染，
        // 本屏幕**不自己画**，只画框——这样示例与真实 HUD 是同一套代码，绝不重叠、决不串版。

        // 可拖动区域描边（淡青），尺寸按示例内容实测
        drawDragBox(g, this.hudX, this.hudY, mainW(), mainH(), 0x6600FFFF);
        drawDragBox(g, this.villagerX, this.villagerY, villagerW(), villagerH(), 0x6600FFFF);
        if (faceManual()) {
            drawDragBox(g, this.faceX, this.faceY, faceSize(), faceBoxH(), 0x6600FFFF);
        }

        this.cancelBtn.extractRenderState(g, mouseX, mouseY, partialTick);
        this.saveBtn.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    /** 画一个 1px 淡色框 */
    private static void drawDragBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    // ---------- 示例内容（固定文本，长度可控，框就按它算） ----------

    private static final String SAMPLE_DAY = "DAY 12";
    /** 次行：示例模式下 {@code waveActive=false}，所以只显示「血债 12」（与真实渲染一致） */
    private static final String SAMPLE_SUB = "血债 12";
    /**
     * 与 {@code ZombietideHud.render} 的村民行**逐字一致**的示例文本。
     * <p>真实渲染是三段拼接（空格计入前一段）：
     * {@code 职业 + " " + "DAY N" + " " + "距离M格"}，
     * 例如「图书管理员 DAY 12 距离40格」。这里必须用同样格式，
     * 否则包围盒宽度会与实际绘制对不上（v0.2.179 就错写成了 "40m"）。
     */
    private static final String[] SAMPLE_VILLAGERS = {
            "农民 DAY 12 距离12格",
            "铁匠 DAY 12 距离25格",
            "图书管理员 DAY 12 距离40格"
    };
    /** 村民示例固定 3 行：只用来标定位置，不按 maxEntries 撑高（那会把可移动范围挤没） */
    private static final int SAMPLE_VILLAGER_ROWS = 3;

    /** 主 HUD 包围盒：宽度取两行**实际显示文本**的较宽者（DAY 12 / 血债 12，都很短） */
    private int mainW() {
        int w = Math.max(this.font.width(SAMPLE_DAY), this.font.width(SAMPLE_SUB));
        float dayScale = ZombietideHud.crispScale(this.baseline.hudScale() * hudK());
        return (int) ((w + 2) * dayScale);
    }

    /**
     * 主 HUD 包围盒高度：主行随 scale×k 放大；次行字号自 v0.2.201 起也随 k 缩放，
     * 高度 = 次行下移(10×dayScale) + 次行行高(lineHeight×k) + 1px 余量。
     */
    private int mainH() {
        float k = hudK();
        float dayScale = ZombietideHud.crispScale(this.baseline.hudScale() * k);
        int subOffset = Math.round(10 * dayScale);
        return subOffset + Math.round(this.font.lineHeight * ZombietideHud.crispScale(k)) + 1;
    }

    /** 村民列表包围盒：宽度取最长示例行（文本已是真实格式） */
    private int villagerW() {
        int w = 0;
        for (String line : SAMPLE_VILLAGERS) {
            w = Math.max(w, this.font.width(line));
        }
        return (int) ((w + 2) * ZombietideHud.crispScale(this.baseline.villagerHordeScale() * hudK()));
    }

    /**
     * 村民列表包围盒高度。
     * <p>注意真实渲染的 rowOffset 与首行偏移：{@code rowY = villagerY + rowOffset * (rowCount + 1)}，
     * 即**第 1 行就在 villagerY + rowOffset**（不是 villagerY），所以总高要按 {@code rowOffset * (N + 1)} 算，
     * 否则框会少一行（v0.2.179 的偏差来源之一）。
     */
    private int villagerH() {
        float k = hudK();
        float villagerScale = ZombietideHud.crispScale(this.baseline.villagerHordeScale() * k);
        int rowOffset = (int) Math.ceil(Math.max(1, this.font.lineHeight)
                * villagerScale) + Math.max(1, Math.round(2.0F * k));
        return rowOffset * (SAMPLE_VILLAGER_ROWS + 1);
    }

    /**
     * 【v0.2.189】僵尸脸是否**手动定位**。
     * <p>配置值为 -1 表示自动水平居中——那种状态下它不需要也**不应该**出现在拖拽界面，
     * 否则拖一下就把「自动居中」变成了固定坐标（屏幕宽度变化后不再居中）。
     * <p>想改位置请先在设置页关掉「自动居中」。
     */
    private boolean faceManual() {
        return this.baseline.zombieFaceX() >= 0;
    }

    /** 僵尸脸边长（与渲染一致：吸附到 8 的整数倍） */
    private int faceSize() {
        int raw = Math.max(8, Math.round(this.baseline.zombieFaceSize() * hudK()));
        return Math.max(8, Math.round(raw / 8.0F) * 8);
    }

    /** 僵尸脸包围盒高度：脸 + 间距 + 下方「剩余僵尸：N」一行（字号吸附整数倍） */
    private int faceBoxH() {
        float textK = ZombietideHud.crispScale(hudK());
        return faceSize() + Math.round(2.0F * textK) + Math.round(this.font.lineHeight * textK);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (button != 0) return super.mouseClicked(event, doubleClick);

        // 按钮优先（在屏幕中心，可能压住 HUD）
        if (isInside(this.saveBtn, mouseX, mouseY)) {
            this.saveBtn.mouseClicked(event, false);
            return true;
        }
        if (isInside(this.cancelBtn, mouseX, mouseY)) {
            this.cancelBtn.mouseClicked(event, false);
            return true;
        }

        // 命中主 HUD：比可视框略宽 6px，方便点中（框本身仍严格贴合内容）
        if (inside(mouseX, mouseY, this.hudX - 3, this.hudY - 3, mainW() + 6, mainH() + 6)) {
            this.dragging = 1;
            this.grabDx = (int) mouseX - this.hudX;
            this.grabDy = (int) mouseY - this.hudY;
            return true;
        }
        // 命中村民列表：同样略放宽
        if (inside(mouseX, mouseY, this.villagerX - 3, this.villagerY - 3,
                villagerW() + 6, villagerH() + 6)) {
            this.dragging = 2;
            this.grabDx = (int) mouseX - this.villagerX;
            this.grabDy = (int) mouseY - this.villagerY;
            return true;
        }
        // 命中僵尸脸（自动居中时不可拖）
        if (faceManual() && inside(mouseX, mouseY, this.faceX - 3, this.faceY - 3,
                faceSize() + 6, faceBoxH() + 6)) {
            this.dragging = 3;
            this.grabDx = (int) mouseX - this.faceX;
            this.grabDy = (int) mouseY - this.faceY;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (this.dragging == 0) return super.mouseDragged(event, dragX, dragY);

        int nx = (int) mouseX - this.grabDx;
        int ny = (int) mouseY - this.grabDy;

        float k = hudK();
        if (this.dragging == 1) {
            this.hudX = clampX(nx, mainW());
            this.hudY = clampY(ny, mainH());
            // 只写内存：HUD 立即在新位置重绘，但不落盘
            // 【v0.2.201】字段是屏幕像素，写回配置要 ÷k 换回基准画布坐标
            this.currentHud = this.currentHud
                    .withHudX(Math.round(this.hudX / k)).withHudY(Math.round(this.hudY / k));
            ClientHudConfig.setInMemory(this.currentHud);
        } else if (this.dragging == 2) {
            this.villagerX = clampX(nx, villagerW());
            this.villagerY = clampY(ny, villagerH());
            this.currentHud = this.currentHud
                    .withVillagerHordeX(Math.round(this.villagerX / k))
                    .withVillagerHordeY(Math.round(this.villagerY / k));
            ClientHudConfig.setInMemory(this.currentHud);
        } else {
            // 拖动后写具体坐标（不再是 -1 居中）
            this.faceX = clampX(nx, faceSize());
            this.faceY = clampY(ny, faceBoxH());
            this.currentHud = this.currentHud
                    .withZombieFaceX(Math.round(this.faceX / k)).withZombieFaceY(Math.round(this.faceY / k));
            ClientHudConfig.setInMemory(this.currentHud);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (this.dragging != 0) {
            this.dragging = 0;
            return true;
        }
        return super.mouseReleased(event);
    }

    /** 限制在屏幕内，避免拖出边界后再也点不到 */
    private int clampX(int x, int w) {
        return Math.max(0, Math.min(Math.max(0, this.width - w), x));
    }

    private int clampY(int y, int h) {
        return Math.max(0, Math.min(Math.max(0, this.height - h - 24), y));
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static boolean isInside(FlatButton b, double mx, double my) {
        return b != null && mx >= b.getX() && mx < b.getX() + b.getWidth()
                && my >= b.getY() && my < b.getY() + b.getHeight();
    }

    /** 保存：只把拖拽界面编辑的「位置」写盘（currentHud 基于磁盘基线，只改过位置字段），并回传设置页合并位置 */
    private void onSave() {
        // 【v0.2.202 修 #504】基线取自磁盘，currentHud 只含拖拽后的位置字段；
        // 设置页的其它未应用草稿项（HUD 缩放/开关、世界级、氛围）不会被这次保存提交。
        ClientHudConfig.set(this.currentHud);
        if (this.parent instanceof com.enik.zombietide.client.ZombietideSettingsScreen s) {
            s.onHudLayoutSaved(this.currentHud);
        }
        ZombietideHud.exitLayoutPreview();
        this.minecraft.setScreen(this.parent);
    }

    /** 取消：丢弃拖动期间的临时值（只恢复内存预览，不写盘；设置页草稿原样保留） */
    private void onCancel() {
        ClientHudConfig.setInMemory(this.baseline);
        ZombietideHud.exitLayoutPreview();
        this.minecraft.setScreen(this.parent);
    }

    @Override
    public void onClose() {
        // Esc 等同「取消」，避免误保存
        onCancel();
    }

    /** 【v0.2.178】兜底：无论从哪条路径离开本屏幕，都要退出示例模式（否则假数据会残留） */
    @Override
    public void removed() {
        ZombietideHud.exitLayoutPreview();
        super.removed();
    }

    /**
     * 单人游戏暂停（玩家调整时别被僵尸打断）；多人服由原版规则决定，本返回值不生效。
     * <p>原版 {@code Screen.isPauseScreen()} 只在集成服务器（单人）时真正冻结世界。
     */
    @Override
    public boolean isPauseScreen() {
        return true;
    }

    private static String tr(String key) {
        return I18n.get(key);
    }
}
