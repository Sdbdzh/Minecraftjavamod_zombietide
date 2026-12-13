package com.enik.zombietide.client.gui.settings.control;

import net.minecraft.client.input.MouseButtonEvent;


import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

/**
 * 【P3】整数滑块：拖动调值、点击轨道跳转、按住 Shift 精调。
 * <p>替换原版 {@code EditBox} —— 82 个选项里 38 个是 INT 项，手输要全选重打，滑块直观得多。
 * <p>数值文字画在滑块右侧；与默认值不同时由屏幕侧用橙色标出。
 * <p><b>提交策略</b>：拖动过程中只回调 {@code onValueChanged}（改内存状态，不发包）；
 * 松开鼠标或点击跳转后才回调 {@code onCommit}（两阶段提交：只写草稿并标 dirty），
 * 避免拖动时每帧发一个配置包。
 */
public class IntSliderControl extends AbstractWidget {

    /** 右侧数值文字的保留宽度 */
    private static final int VALUE_W = 38;

    private final int min;
    private final int max;
    private final IntConsumer onValueChanged;
    private final Runnable onCommit;
    private int value;

    private boolean dragging;
    /** 本次拖动是否按住 Shift（精调） */
    private boolean fineDrag;
    private int dragStartX;
    private int dragStartValue;
    /**
     * 【v0.2.161 修 #302】已提交过的值。
     * <p>旧实现：单击轨道时 mouseClicked 提交一次、mouseReleased 又提交一次；
     * 现在松手时只在与「已提交值」不同时提交，单击只发一次包。
     */
    private int committedValue;

    // ==================== 【v0.2.193】数值内联编辑 + 滚轮微调 ====================

    /** 双击判定窗口（毫秒）与位置容差 */
    private static final long DOUBLE_CLICK_MS = 260L;
    private static final int DOUBLE_CLICK_TOL = 3;

    /** 是否处于内联编辑（双击数值进入，回车提交 / ESC 取消） */
    private boolean editing;
    /** 编辑缓冲区（原始输入，未 clamp） */
    private String editBuffer = "";
    /** 上一次点击数值区的时刻与位置（双击判定） */
    private long lastValueClickMs;
    private int lastValueClickX;
    private int lastValueClickY;

    public IntSliderControl(int x, int y, int width, int height,
                            int min, int max, int value,
                            IntConsumer onValueChanged, Runnable onCommit) {
        super(x, y, width, height, Component.empty());
        this.min = min;
        this.max = Math.max(min, max);
        this.value = clamp(value);
        // 【v0.2.168 修 #372】必须初始化成初始值：留默认 0 时，
        // 第一次把滑块拖到 0（血债上限/权重/HUD 坐标等 min=0 的项）会因为
        // `nv == committedValue` 而静默不提交，配置丢失。
        this.committedValue = this.value;
        this.onValueChanged = onValueChanged;
        this.onCommit = onCommit;
    }

    /** 【当前无调用点，保留备查】当前值（提交走 onCommit 回调） */
    public int value() {
        return value;
    }

    private int clamp(int v) {
        return Math.max(min, Math.min(max, v));
    }

    private int trackWidth() {
        return Math.max(12, getWidth() - VALUE_W);
    }

    private float ratio() {
        if (max <= min) return 0.0F;
        return (value - min) / (float) (max - min);
    }

    private int thumbX() {
        return getX() + Math.round(ratio() * (trackWidth() - 2));
    }

    /** 由鼠标横坐标反算数值 */
    private int valueAt(double mouseX) {
        int tw = trackWidth() - 2;
        if (tw <= 0) return min;
        double t = (mouseX - getX()) / (double) tw;
        t = Math.max(0.0, Math.min(1.0, t));
        return clamp(min + (int) Math.round(t * (max - min)));
    }

    // ---------- 【v0.2.193】数值区命中与编辑状态 ----------

    /** 数值文字保留区左边界（与 extractWidgetRenderState 的右对齐绘制一致） */
    public int valueAreaLeft() {
        return getX() + getWidth() - VALUE_W;
    }

    /**
     * 鼠标是否落在**数值文字区域**（右侧 VALUE_W 宽的保留区）。
     * <p>滚轮微调与双击编辑都只在这个小矩形内生效——悬停在滑块轨道其它位置
     * 仍是正常的列表滚动，避免误触改值。
     */
    public boolean isOverValue(double mx, double my) {
        return mx >= valueAreaLeft() && mx <= getX() + getWidth()
                && my >= getY() && my <= getY() + getHeight();
    }

    public boolean isEditing() {
        return editing;
    }

    private void beginEdit() {
        this.editing = true;
        this.editBuffer = String.valueOf(value);
        this.setFocused(true);
    }

    /** 【v0.2.193】外部点击时提交编辑（屏幕点到别处用，避免编辑态残留） */
    public void finishEdit() {
        commitEdit();
    }

    private void cancelEdit() {
        this.editing = false;
        this.editBuffer = "";
        this.setFocused(false);
    }

    /** 提交编辑：空/非法输入保持原值，合法值 clamp 到 [min,max] */
    private void commitEdit() {
        if (!editing) return;
        String txt = editBuffer.trim();
        int nv = value;
        if (!txt.isEmpty()) {
            try {
                nv = clamp(Integer.parseInt(txt));
            } catch (NumberFormatException ignored) {
                nv = value;
            }
        }
        editing = false;
        editBuffer = "";
        setFocused(false);
        apply(nv, true);
    }

    /**
     * 【v0.2.193】滚轮微调：{@code dir} = +1 增大 / -1 减小；{@code big} = Shift 时步进 10。
     * <p>由屏幕的 {@code mouseScrolled} 在命中数值区时调用（本控件的滚轮事件不会自动到达）。
     */
    public void nudge(int dir, boolean big) {
        if (editing) return;
        apply(value + dir * (big ? 10 : 1), true);
    }

    private void apply(int v, boolean commit) {
        int nv = clamp(v);
        if (nv != value) {
            value = nv;
            onValueChanged.accept(nv);
        }
        if (commit && nv != committedValue) {
            committedValue = nv;
            onCommit.run();
        }
    }

    // ---------- 【v0.2.193】内联编辑的键盘输入 ----------

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int keyCode = event.key();
        if (!editing) return false;
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
            commitEdit();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            cancelEdit();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE) {
            if (!editBuffer.isEmpty()) {
                editBuffer = editBuffer.substring(0, editBuffer.length() - 1);
            }
            return true;
        }
        return true;   // 编辑中吞掉其它按键，避免触发界面快捷键
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        char c = (char) event.codepoint();
        if (!editing) return false;
        if (Character.isDigit(c) && editBuffer.length() < 9) {
            editBuffer += c;
            return true;
        }
        return false;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int cy = getY() + getHeight() / 2;
        int tw = trackWidth();
        // 轨道底色
        g.fill(getX(), cy - 1, getX() + tw, cy + 1, 0xFF2A2A2E);
        // 已填充部分
        int thumb = thumbX();
        g.fill(getX(), cy - 1, thumb, cy + 1, 0xFFFF4D4D);
        // 滑块手柄
        g.fill(thumb - 1, getY() + 2, thumb + 1, getY() + getHeight() - 2, isHoveredOrFocused() ? 0xFFFFFFFF : 0xFFDDDDDD);
        // 数值文字（右对齐保留区）
        Minecraft mc = Minecraft.getInstance();
        int textY = getY() + (getHeight() - 8) / 2 + 1;
        if (editing) {
            // 【v0.2.193】编辑态：深色底 + 琥珀色文字 + 闪烁光标，视觉上就是「这行数字可以打字」
            g.fill(valueAreaLeft(), getY() + 2, getX() + getWidth(), getY() + getHeight() - 2, 0xFF14141A);
            String shown = editBuffer.isEmpty() ? "0" : editBuffer;
            int tw2 = mc.font.width(shown);
            int tx = getX() + getWidth() - tw2;
            g.text(mc.font, shown, tx, textY, 0xFFFFD24D, false);
            if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
                g.fill(tx + tw2 + 1, textY - 1, tx + tw2 + 2, textY + 9, 0xFFFFD24D);
            }
        } else {
            String txt = String.valueOf(value);
            g.text(mc.font, txt, getX() + getWidth() - mc.font.width(txt), textY, 0xFFFFFFFF, false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (button != 0 || !this.active || !this.visible || !isMouseOver(mouseX, mouseY)) return false;

        // 【v0.2.193】编辑中：点击即提交并吞掉，不进入拖动
        if (editing) {
            commitEdit();
            return true;
        }

        // 【v0.2.193】数值区：双击进入内联编辑；单击只记录（不跳转轨道，避免误把值推到最大）
        if (isOverValue(mouseX, mouseY)) {
            long now = System.currentTimeMillis();
            boolean dbl = now - lastValueClickMs < DOUBLE_CLICK_MS
                    && Math.abs((int) mouseX - lastValueClickX) <= DOUBLE_CLICK_TOL
                    && Math.abs((int) mouseY - lastValueClickY) <= DOUBLE_CLICK_TOL;
            lastValueClickMs = now;
            lastValueClickX = (int) mouseX;
            lastValueClickY = (int) mouseY;
            if (dbl) beginEdit();
            return true;
        }

        this.dragging = true;
        // 【26.1 迁移】Screen.hasShiftDown() 静态方法已移除，改用 InputConstants 直查 GLFW
        this.fineDrag = net.minecraft.client.Minecraft.getInstance().getWindow() != null
                && (com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                        net.minecraft.client.Minecraft.getInstance().getWindow(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT)
                || com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                        net.minecraft.client.Minecraft.getInstance().getWindow(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT));
        this.dragStartX = (int) mouseX;
        this.dragStartValue = this.value;
        // 点击轨道直接跳转（精调模式下不跳转，避免起手就把值推走）
        if (!this.fineDrag) {
            apply(valueAt(mouseX), true);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (!this.dragging || button != 0) return false;
        if (this.fineDrag) {
            // 精调：按位移比例缩放，约 1/7 灵敏度
            int tw = Math.max(1, trackWidth() - 2);
            double span = Math.max(1, max - min);
            int delta = (int) Math.round((mouseX - dragStartX) * span / tw * 0.15);
            apply(dragStartValue + delta, false);
        } else {
            apply(valueAt(mouseX), false);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (!this.dragging) return false;
        this.dragging = false;
        // 【v0.2.161 修 #302】apply 内部会与 committedValue 比较，值未变则不重复提交
        apply(this.value, true);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE,
                Component.literal(String.valueOf(value)));
    }
}
