package com.enik.zombietide.client.gui.settings;

import java.util.List;
import java.util.function.Predicate;

/**
 * 设置页的一行（v0.2.212 起支持嵌套组：右侧树形目录 = GroupRow 递归，父子子层级）。
 * <p>顶层结构：页 = 若干 {@link GroupRow}（含根总开关组）+ 根级注释/选项。
 */
public sealed interface SettingRow {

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
     *                    （例如 HUD 页「村民列表」组里的开关与显示距离）。
     */
    record OptionRow(OptionEntry entry, Predicate<SettingsHost> visibleWhen, boolean requiresOp)
            implements SettingRow {

        public boolean visibleFor(SettingsHost host, boolean canWorld) {
            if (requiresOp && !canWorld) return false;
            return visibleWhen == null || visibleWhen.test(host);
        }
    }

    /**
     * 【v0.2.212】组节点 = 树形目录的文件夹（可嵌套，支持父子子层级）。
     * <p><b>可见性级联</b>（由 {@code SettingsRegistry#filterRows} 实现）：
     * <ul>
     *   <li>组行本身：{@code visibleWhen} 通过（∧ requiresOp）即显示——根总开关组恒显示，
     *       关闭时只剩根文件夹行自己；</li>
     *   <li>子树：组带 {@link #toggle} 时，开关关闭 → 全部子项隐藏（隐式级联，
     *       子项无需重复写父开关条件）；纯分区组（toggle == null）不级联，
     *       子项按各自条件显示；</li>
     *   <li>空纯分区组（无开关且过滤后无子项）被剪枝；带开关的组永不剪枝（总开关行必须保留）。</li>
     * </ul>
     *
     * @param id          组内唯一 id（与分类名/父路径组合成折叠状态键）
     * @param titleKey    标题语言键（文件夹行文字；带开关的组通常复用开关自身的 name 键）
     * @param toggle      挂在文件夹行上的开关控件；null = 纯分区组（无开关）
     * @param visibleWhen 组级可见性；null 视为恒显
     * @param requiresOp  true 时整组仅 OP 2+ / 单机房主可见
     * @param children    嵌套行（GroupRow / OptionRow / NoteRow）
     */
    record GroupRow(
            String id,
            String titleKey,
            OptionEntry toggle,
            Predicate<SettingsHost> visibleWhen,
            boolean requiresOp,
            List<SettingRow> children
    ) implements SettingRow {
    }
}
