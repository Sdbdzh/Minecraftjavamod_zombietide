package com.enik.zombietide.client.gui.settings;

import com.enik.zombietide.config.ZombietideConfig;

/**
 * 设置页与选项定义之间的窄接口：只暴露「读当前值 / 写回编辑状态」所需的最小状态。
 * <p>这样 {@link SettingsRegistry} 里的全部选项声明（项数以 {@code SettingsRegistry#rowsFor} 为准，
 * 不在此处写死数字——写死必然随功能增减而过时）不需要依赖具体屏幕类，
 * P2 重写布局时只需让新屏幕实现同一接口即可复用全部选项定义。
 */
public interface SettingsHost {

    /** 当前正在编辑的存档级配置 */
    ZombietideConfig config();

    void setConfig(ZombietideConfig config);

    /** 当前正在编辑的本机 HUD 配置 */
    ZombietideConfig.HudConfig hud();

    void setHud(ZombietideConfig.HudConfig hud);

    /** DAY X 渐进红（本机显示偏好，不在 HudConfig record 里） */
    boolean dayGradientRed();

    void setDayGradientRed(boolean value);

    /** 【v0.2.138】DAY X 次行：血债显示（本机偏好，不在 record 里） */
    boolean showDebt();

    void setShowDebt(boolean value);

    /** 【v0.2.138】DAY X 次行：存活尸潮僵尸数显示（本机偏好，不在 record 里） */
    boolean showAliveCount();

    void setShowAliveCount(boolean value);

    // ==================== 两阶段提交（v0.2.174） ====================

    /**
     * 【v0.2.174】氛围草稿：读写的都是**草稿**，不是已落盘的 {@code ClientAtmosphereConfig}。
     * <p>原先 {@code readAtmo} / {@code writeAtmo} 直接读写单例并落盘，导致「放弃」撤销不了。
     */
    com.enik.zombietide.config.ClientAtmosphereConfig.Draft atmo();

    void setAtmo(com.enik.zombietide.config.ClientAtmosphereConfig.Draft draft);

    /** 【v0.2.174】读「打开设置页时」的世界级配置（baseline），供单项放弃用 */
    ZombietideConfig baselineConfig();

    /** 【v0.2.174】读「打开设置页时」的本机 HUD 配置（baseline） */
    ZombietideConfig.HudConfig baselineHud();

    /** 【v0.2.174】读「打开设置页时」的本机氛围草稿（baseline） */
    com.enik.zombietide.config.ClientAtmosphereConfig.Draft baselineAtmo();

    /** 【v0.2.174】读「打开设置页时」的非 record 本机偏好（dayGradientRed / showDebt / showAliveCount） */
    boolean baselineDayGradientRed();

    boolean baselineShowDebt();

    boolean baselineShowAliveCount();

    /** 【v0.2.174】任何改动后调用：刷新按钮状态（dirty 由 draft 与 baseline 动态比较得出） */
    void markDirty();
}
