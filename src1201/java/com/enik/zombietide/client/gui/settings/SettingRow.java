package com.enik.zombietide.client.gui.settings;

import java.util.function.Predicate;

/**
 * 设置页的一行。列表顺序即渲染顺序，保证与旧实现的分区/选项次序完全一致。
 */
public sealed interface SettingRow {

    /**
     * 分区标题（带分隔线）。
     *
     * @param requiresOp 为 true 时，整段分区（标题 + 后续项）只对 OP 2+ / 单机房主显示；
     *                   普通玩家完全看不到这一段。
     */
    record SectionRow(String titleKey, boolean requiresOp) implements SettingRow {
    }

    /** 纯文本注释行 */
    record NoteRow(String textKey) implements SettingRow {
    }

    /**
     * 一个设置项。
     *
     * @param visibleWhen 【v0.2.156】行级可见性条件：返回 false 时整行从列表消失（不是灰显）。
     *                    为 null 视为恒显。
     * @param requiresOp  【v0.2.157】行级权限：为 true 时该行只对 OP 2+ / 单机房主显示，
     *                    与 {@code visibleWhen} 是「与」关系。用于混在本机页里的 OP 专属配置项
     *                    （例如 HUD 页的「村民列表」整组——普通玩家既不该开启，也不该调参数）。
     */
    record OptionRow(OptionEntry entry, Predicate<SettingsHost> visibleWhen, boolean requiresOp)
            implements SettingRow {

        public boolean visibleFor(SettingsHost host, boolean canWorld) {
            if (requiresOp && !canWorld) return false;
            return visibleWhen == null || visibleWhen.test(host);
        }
    }
}
