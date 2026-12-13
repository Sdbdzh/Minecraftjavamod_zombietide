package com.enik.zombietide.client.gui.settings.control;

import net.minecraft.client.input.MouseButtonEvent;


import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/**
 * 【v0.2.133】Sodium 风格扁平按钮：无原版纹理，仅 1px 边框 + 纯色底 + 居中文字。
 * <p>用于底栏「放弃」「应用」「完成」。
 * <ul>
 *   <li>{@code accent = true}：主按钮（完成），橙色边框与文字，悬停加深底色</li>
 *   <li>{@code accent = false}：次按钮（放弃 / 应用 / 循环按钮），白色边框与文字</li>
 * </ul>
 * <p>可选 {@code dynamicText}：每帧取一次文字。循环按钮（血债模式）靠它自动反映新值，
 * 不需要在点击后手动 {@code setMessage}（手动刷新会在重建列表时打断当前点击事件）。
 */
public class FlatButton extends AbstractWidget {

    private final boolean accent;
    private final Runnable onPress;
    /** 动态文字（可空）；非空时优先于静态 message */
    private final Supplier<Component> dynamicText;

    public FlatButton(int x, int y, int width, int height, Component text,
                      boolean accent, Runnable onPress) {
        this(x, y, width, height, text, accent, onPress, null);
    }

    public FlatButton(int x, int y, int width, int height, Component text,
                      boolean accent, Runnable onPress, Supplier<Component> dynamicText) {
        super(x, y, width, height, text);
        this.accent = accent;
        this.onPress = onPress;
        this.dynamicText = dynamicText;
    }

    /** 当前应显示的文字 */
    private Component label() {
        return dynamicText != null ? dynamicText.get() : getMessage();
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (!this.visible) return;   // 【v0.2.175】本按钮由设置页手动 render，需自己挡不可见态
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();
        // 【v0.2.175】禁用态（!active）不能有悬停高亮：原先只判 hover，
        // 「应用」按钮无改动时虽然点不动，鼠标扫过仍会亮一下，像是可点。
        boolean hover = this.active && isHoveredOrFocused();

        int fill = accent
                ? (hover ? 0x66FF4D4D : 0x33FF4D4D)
                : (hover ? 0x44FFFFFF : 0x22000000);
        int border = accent ? 0xCCFF4D4D : (hover ? 0xAAFFFFFF : 0x55FFFFFF);
        int textColor = accent ? 0xFFFFB3B3 : (hover ? 0xFFFFFFFF : 0xFFDDDDDD);

        g.fill(x, y, x + w, y + h, fill);
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);

        Minecraft mc = Minecraft.getInstance();
        Component label = label();
        int tw = mc.font.width(label);
        g.text(mc.font, label,
                x + (w - tw) / 2, y + (h - 8) / 2 + 1, textColor, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (button != 0 || !this.active || !this.visible || !isMouseOver(mouseX, mouseY)) return false;
        this.onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, label());
    }
}
