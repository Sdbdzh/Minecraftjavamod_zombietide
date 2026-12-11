package com.enik.zombietide.client.gui;

import com.enik.zombietide.client.ZombietideHud;
import com.enik.zombietide.client.gui.settings.control.FlatButton;
import com.enik.zombietide.config.ClientHudConfig;
import com.enik.zombietide.config.ZombietideConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * 【v0.2.176】HUD 拖拽编辑界面。
 * <p>由设置页「HUD → 调整位置」进入：显示真实 HUD（用当前内存配置渲染，所见即所得），
 * 鼠标可直接拖动两个部件：
 * <ul>
 *   <li>① DAY X 主 HUD（{@code hudX/hudY}）</li>
 *   <li>② 村民尸潮列表（{@code villagerHordeX/villagerHordeY}）</li>
 * </ul>
 * <b>不含</b>「用命令开启的信息面板」（{@code infoOverlayEnabled}）——它的位置固定，不参与拖动。
 * <p>拖动期间坐标只写内存（{@link ClientHudConfig#setInMemory}），点「保存」才落盘；
 * 「取消」用 {@link ClientHudConfig#set} 把打开时的配置原样写回。
 * <p>按钮是设置页同款 {@link FlatButton}（自绘扁平），不用原版 widget。
 */
public class HudLayoutScreen extends Screen {

    private final Screen parent;
    /** 打开时的配置：取消时原样恢复 */
    private final ZombietideConfig.HudConfig baseline;

    private int hudX;
    private int hudY;
    private int villagerX;
    private int villagerY;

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
        this.baseline = ClientHudConfig.get();
        this.hudX = baseline.hudX();
        this.hudY = baseline.hudY();
        this.villagerX = baseline.villagerHordeX();
        this.villagerY = baseline.villagerHordeY();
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
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 半透明黑遮罩：压暗世界但不完全挡住，便于对齐
        g.fill(0, 0, this.width, this.height, 0x99000000);

        // 顶部提示
        g.drawString(this.font, tr("zombietide.hudlayout.hint"), 8, 8, 0xFFFF55, true);

        // 真实 HUD（位置来自内存配置）——实现真正的「所见即所得」
        ZombietideHud.render(g, this.minecraft);

        // 可拖动区域描边（淡青），让玩家知道哪里能按
        drawDragBox(g, this.hudX, this.hudY, mainW(), mainH(), 0x6600FFFF);
        drawDragBox(g, this.villagerX, this.villagerY, villagerW(), villagerH(), 0x6600FFFF);

        this.cancelBtn.render(g, mouseX, mouseY, partialTick);
        this.saveBtn.render(g, mouseX, mouseY, partialTick);
    }

    /** 画一个 1px 淡色框 */
    private static void drawDragBox(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** 主 HUD 的近似包围盒宽高（含缩放） */
    private int mainW() {
        return (int) (120 * this.baseline.hudScale());
    }

    private int mainH() {
        return (int) (28 * this.baseline.hudScale());
    }

    /** 村民列表包围盒（宽度按最长行估，高度按最大条数） */
    private int villagerW() {
        return (int) (240 * this.baseline.villagerHordeScale());
    }

    private int villagerH() {
        int rows = Math.max(1, this.baseline.villagerHordeMaxEntries());
        return (int) (rows * (this.font.lineHeight + 2) * this.baseline.villagerHordeScale());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        // 按钮优先（在屏幕中心，可能压住 HUD）
        if (isInside(this.saveBtn, mouseX, mouseY)) {
            this.saveBtn.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (isInside(this.cancelBtn, mouseX, mouseY)) {
            this.cancelBtn.mouseClicked(mouseX, mouseY, button);
            return true;
        }

        // 命中主 HUD
        if (inside(mouseX, mouseY, this.hudX, this.hudY, mainW(), mainH())) {
            this.dragging = 1;
            this.grabDx = (int) mouseX - this.hudX;
            this.grabDy = (int) mouseY - this.hudY;
            return true;
        }
        // 命中村民列表
        if (inside(mouseX, mouseY, this.villagerX, this.villagerY, villagerW(), villagerH())) {
            this.dragging = 2;
            this.grabDx = (int) mouseX - this.villagerX;
            this.grabDy = (int) mouseY - this.villagerY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.dragging == 0) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        int nx = (int) mouseX - this.grabDx;
        int ny = (int) mouseY - this.grabDy;

        if (this.dragging == 1) {
            this.hudX = clampX(nx, mainW());
            this.hudY = clampY(ny, mainH());
            // 只写内存：HUD 立即在新位置重绘，但不落盘
            ClientHudConfig.setInMemory(ClientHudConfig.get().withHudX(this.hudX).withHudY(this.hudY));
        } else {
            this.villagerX = clampX(nx, villagerW());
            this.villagerY = clampY(ny, villagerH());
            ClientHudConfig.setInMemory(ClientHudConfig.get()
                    .withVillagerHordeX(this.villagerX).withVillagerHordeY(this.villagerY));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragging != 0) {
            this.dragging = 0;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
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

    /** 保存：把内存里的坐标落盘，回到设置页 */
    private void onSave() {
        ClientHudConfig.flush();
        this.minecraft.setScreen(this.parent);
    }

    /** 取消：恢复打开时的配置并落盘（set 会一并写盘，覆盖掉拖动期间的临时值） */
    private void onCancel() {
        ClientHudConfig.set(this.baseline);
        this.minecraft.setScreen(this.parent);
    }

    @Override
    public void onClose() {
        // Esc 等同「取消」，避免误保存
        onCancel();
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
