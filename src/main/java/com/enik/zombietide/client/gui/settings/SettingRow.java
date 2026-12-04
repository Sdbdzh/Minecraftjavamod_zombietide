package com.enik.zombietide.client.gui.settings;

/**
 * 设置页的一行。列表顺序即渲染顺序，保证与旧实现的分区/选项次序完全一致。
 */
public sealed interface SettingRow {

    /**
     * 分区标题（带分隔线）。
     *
     * @param requiresOp 【v0.2.155】为 true 时，整段分区（标题 + 后续项）只对
     *                   OP 2+ / 单机房主显示；普通玩家完全看不到这一段。
     *                   用于「村民列表」这类世界级功能组——普通玩家既改不了，
     *                   也不该看到其中的列表参数（等同透视信息的入口）。
     */
    record SectionRow(String titleKey, boolean requiresOp) implements SettingRow {
    }

    /** 纯文本注释行 */
    record NoteRow(String textKey) implements SettingRow {
    }

    /** 一个设置项 */
    record OptionRow(OptionEntry entry) implements SettingRow {
    }
}
