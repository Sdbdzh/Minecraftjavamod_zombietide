package com.enik.zombietide.client.gui.settings;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * 单个设置项的**声明式定义**。
 * <p>语言键只写 {@code nameKey}，描述与提示按约定派生：
 * {@code xxx.name → xxx.desc / xxx.tip}（与现有语言文件命名完全一致）。
 * <p>布尔值统一用 int(0/1) 表达，避免为两种类型各写一套回调。
 *
 * @param nameKey     名称语言键
 * @param scope       作用域徽标，{@code null} 表示不显示徽标（HUD / 氛围）
 * @param type        控件类型
 * @param min          整数下限（TOGGLE / CYCLE 忽略）
 * @param max          整数上限（TOGGLE / CYCLE 忽略）
 * @param defaultValue 默认值（仅供显示参考；重置语义已由 baselineReader 承担；布尔为 0/1）
 * @param saveTarget  【v0.2.162 修 #312】保存目标：决定提交时写哪儿、提示哪一句
 * @param reader      读当前值
 * @param writer      写回编辑状态
 * @param cycleLabel  CYCLE 专用：按钮当前文字
 * @param cycleAction CYCLE 专用：点击后推进到下一个值
 * @param baselineReader 【v0.2.174】读「打开设置页时」的值（baseline），供右键「放弃此项」用；
 *                       {@code null} 表示该项不支持单项放弃（预设行等）
 */
public record OptionEntry(
        String nameKey,
        OptionScope scope,
        ControlType type,
        int min,
        int max,
        int defaultValue,
        SaveTarget saveTarget,
        ToIntFunction<SettingsHost> reader,
        BiConsumer<SettingsHost, Integer> writer,
        Function<SettingsHost, String> cycleLabel,
        Consumer<SettingsHost> cycleAction,
        ToIntFunction<SettingsHost> baselineReader
) {

    /**
     * 【v0.2.162 修 #312】保存目标。
     * <p>旧实现只有一个 {@code clientOnly} 布尔，于是**所有本机项**都走
     * {@code commitClientHud()}——氛围开关因此会写一遍无关的 HUD 配置文件、
     * 并弹「HUD 设置已保存」的错误提示（而它其实早已由 {@code writeAtmo} 自己落盘）。
     */
    public enum SaveTarget {
        /** 世界级：写服务端 SavedData 并广播给所有客户端 */
        WORLD,
        /** 本机 HUD：写 {@code config/enik_zombietide-client.toml} 的 {@code [hud]} 段 */
        CLIENT_HUD,
        /** 本机氛围：{@code writer} 内部已落盘（{@code ClientAtmosphereConfig.set}），提交只需提示 */
        CLIENT_ATMO
    }

    /** 【当前无调用点，保留备查】是否为本机项（不经过服务端）。
     *  v0.2.162 起提交分流改用 {@link #saveTarget()}，本方法已无调用点。 */
    public boolean clientOnly() {
        return saveTarget != SaveTarget.WORLD;
    }

    public String descKey() {
        return nameKey.replace(".name", ".desc");
    }

    public String tipKey() {
        return nameKey.replace(".name", ".tip");
    }

    /** 【当前无调用点，保留备查】 */
    public boolean isToggle() {
        return type == ControlType.TOGGLE;
    }

    public boolean isCycle() {
        return type == ControlType.CYCLE;
    }

    /** 【v0.2.174】是否支持右键「放弃此项」（需要 baselineReader） */
    public boolean supportsDiscard() {
        return baselineReader != null;
    }
}
