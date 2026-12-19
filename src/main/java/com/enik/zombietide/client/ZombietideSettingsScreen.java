package com.enik.zombietide.client;

import net.minecraft.client.input.MouseButtonEvent;


import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.client.gui.settings.OptionEntry;
import com.enik.zombietide.client.gui.settings.OptionScope;
import com.enik.zombietide.client.gui.settings.SettingRow;
import com.enik.zombietide.client.gui.settings.SettingsCategory;
import com.enik.zombietide.client.gui.settings.SettingsHost;
import com.enik.zombietide.client.gui.settings.SettingsRegistry;
import com.enik.zombietide.client.gui.settings.control.FlatButton;
import com.enik.zombietide.client.gui.settings.control.FlatToggle;
import com.enik.zombietide.client.gui.settings.control.IntSliderControl;
import com.enik.zombietide.config.ClientHudConfig;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.network.ModMessages;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 尸潮配置界面。
 * <p>
 * 信息架构：
 * <ul>
 *   <li>按作用对象分为 9 个分页（预设在最前）：玩家尸潮 / 村民尸潮 / 生成性能 / 世界规则 / 警告提示 / HUD / 氛围 / 日志。</li>
 *   <li>每个分页内部再按功能分区（总开关、触发节奏、规模、范围……），带分隔线与分区标题。</li>
 *   <li>每个设置项为**紧凑单行**（P2 重构后）：一行 = 作用域标签+名称（左）+ 控件（右），
 *       说明与详细提示合并为悬停 Tooltip（【v0.2.169 修 #350】旧注释的「三行结构 + 灰色说明行」已废除）。</li>
 *   <li>HUD 分页为<b>本机全局</b>配置（{@link ClientHudConfig}），不随存档保存；其余分页写入存档级配置。</li>
 * </ul>
 * 滚动实现要点（修复历史遗留的滑动/渲染/重叠/多绘问题）：
 * <ul>
 *   <li><b>固定区域不参与滚动</b>：标题、标签页、完成按钮不加入 renderable 列表，改为手动渲染与命中。</li>
 *   <li><b>scissor 用固定屏幕坐标</b>：不叠加 scrollOffset，避免裁剪区随滚动漂移。</li>
 *   <li><b>标签只偏移一次</b>：在已平移的 pose 内按原始 y 绘制。</li>
 *   <li><b>背景只画一次</b>：render() 开头用 100% 不透明的壁纸铺满全屏（不再调用 renderBackground）；
 *       滚动内容必须手动遍历 renderables 渲染，不能调用 super.render —— 它会在 scissor+translate 下重复绘制背景。</li>
 *   <li><b>壁纸随分页左右滑动</b>：按 currentTab 计算目标水平偏移并平滑插值（类似安卓桌面壁纸）。</li>
 * </ul>
 */
public class ZombietideSettingsScreen extends Screen implements SettingsHost {

    private final Screen parent;
    private ZombietideConfig config;
    private ZombietideConfig.HudConfig hudConfig;
    private boolean worldLoaded = false;

    /** 分页：按作用对象/主题划分 */
    private SettingsCategory currentTab = SettingsCategory.PLAYER;

    /**
     * 【v0.2.195】左侧分类栏的滚动偏移。
     * <p>窗口高度不足时 9 个分类放不下，底部几个会跑到屏幕外点不到——这时才可滚动
     * （{@link #sidebarMaxScroll()} 为 0 时该值恒为 0，行为与原来完全一致）。
     */
    private int sidebarScroll = 0;
    // 【v0.2.132】侧栏改为自绘扁平项（Sodium 风格），不再持有 Button 控件；
    // 布局位置由 sidebarItemY(i) 计算，绘制在 render()、命中在 mouseClicked()。
    /** 普通文本行（设置名 + 说明） */
    private final List<LabelData> tabLabels = new ArrayList<>();
    /** 分区标题（树形目录的文件夹节点，v0.2.211） */
    private final List<SectionHeader> sectionHeaders = new ArrayList<>();
    /** 【v0.2.211→214】已展开的节点 id（分类名/父组 id 链/组 id 定位；内存态）。
     *  【v0.2.214】改为「展开集合」语义：默认空 = 全部不展开；关闭后 30 秒内再打开恢复上次集合 */
    private final java.util.Set<String> expandedSections = new java.util.HashSet<>();
    // ==================== 【v0.2.214】30 秒内重开恢复快照（静态，跨 Screen 实例） ====================
    /** 重开恢复时限：关闭后 30 秒内再次打开设置页 → 回到上次的标签页 / 滚动位置 / 展开状态 */
    private static final long REOPEN_RESTORE_MS = 30_000L;
    private static long lastClosedAtMs = 0L;
    private static SettingsCategory lastTab = null;
    private static int lastScrollOffset = 0;
    private static int lastSidebarScroll = 0;
    private static java.util.Set<String> lastExpanded = null;
    /** 【v0.2.211】树形连接线（内容坐标系，随内容滚动绘制） */
    private final List<TreeLine> treeLines = new ArrayList<>();
    /** 【v0.2.211】分区标题命中区（内容坐标系） */
    private final List<SectionHeaderBox> headerBoxes = new ArrayList<>();
    /** 【P2】每行的纵向范围 + 悬停提示内容（本屏幕不调用 super.render，tooltip 必须手绘） */
    private final List<RowBounds> rowBounds = new ArrayList<>();

    // 底部按钮（固定，不加入 renderable 列表；v0.2.133 起为自绘扁平按钮）
    private FlatButton doneBtn;
    /** 【v0.2.174】原「重置本页」按钮改为「放弃」：把草稿恢复到打开页面时的状态 */
    private FlatButton resetPageBtn;
    /** 【v0.2.174】应用：把三份草稿一次性提交（发包 + 写盘） */
    private FlatButton applyBtn;
    /** 【P4】搜索框：不放进 renderables（否则每次 rebuild 会被 clearWidgets 清掉、丢失焦点与内容） */
    private EditBox searchBox;
    private String searchQuery = "";
    /** 防止 setValue 触发 responder 造成 rebuild 递归 */
    private boolean updatingSearch = false;
    /** 搜索结果里每个选项所属分类（用于标签前缀） */
    private final Map<OptionEntry, SettingsCategory> searchCategoryOf = new IdentityHashMap<>();

    // UI 状态
    private int scrollOffset = 0;
    private int contentHeight = 0;
    private boolean draggingScrollBar = false;
    private int scrollBarStartY = 0;
    private int scrollOffsetStart = 0;

    private long lastToastMs = 0L;

    /** 【v0.2.156】值变更可能改变可见性：延迟到事件分发结束后再重建 */
    private boolean pendingRebuild = false;
    /** 当前控件集合对应的行快照（与 currentRows() 比对，判断是否需要重建） */
    private List<SettingRow> builtRows = List.of();
    /** 【v0.2.158】上次重建时的世界配置权限（权限升降必须单独判定：整页 OP 分类的行集合本身不变） */
    private boolean builtCanWorld = false;
    /**
     * 【v0.2.163 修 #315】上次已同步过的**服务端广播实例**。
     * <p>用于判断「服务端是否推了新配置」，**不能拿编辑副本 {@code this.config} 做比较**——
     * 存档级写入器（{@code wInt} 等）每次编辑都会生成新的 record 实例，
     * 于是 {@code latest != this.config} 之后每帧都为真，render 会把拖动中的值
     * 每帧覆盖回上一次广播值 → 松手提交的也是旧值（世界级数字滑块拖动全部失效）。
     */
    private com.enik.zombietide.config.ZombietideConfig lastSyncedServerConfig;

    /** 【P2】紧凑单行：一行 = 标签（左）+ 控件（右），描述改为悬停提示 */
    private static final int ROW_HEIGHT = 26;
    private static final int SECTION_HEIGHT = 22;
    /** 【v0.2.135】顶栏高度 56px（与《设置页重构方案》3.1 布局图一致） */
    /** 【v0.2.194】顶栏加高：标题 + 两行常驻操作提示（原 56 只够放标题） */
    private static final int CONTENT_TOP = 76;
    private static final int CONTENT_BOTTOM = 34;
    private static final int FIELD_HEIGHT = 16;
    private static final int FIELD_WIDTH = 150;
    /** 左侧分类栏 */
    private static final int SIDEBAR_X = 8;
    private static final int SIDEBAR_WIDTH = 130;
    private static final int SIDEBAR_ITEM_H = 22;
    private static final int SIDEBAR_ITEM_GAP = 2;
    private static final int SIDEBAR_TOP_PAD = 4;
    /** 内容区与分类栏之间的间距 */
    private static final int CONTENT_PAD = 14;
    /** 标签距内容面板左边的内边距 */
    private static final int LABEL_PAD = 10;
    // 【v0.2.211】右侧树形目录：连接线/图标全部用 fill 直绘，不用任何字符符号
    /** 子项标签相对分区标题的缩进量 */
    private static final int TREE_INDENT = 18;
    /** 主干竖线颜色 */
    private static final int TREE_TRUNK_COLOR = 0x55FFFFFF;
    /** 子项肘线颜色 */
    private static final int TREE_ELBOW_COLOR = 0x88FFFFFF;
    /** 展开/折叠三角颜色 */
    private static final int TREE_ARROW_COLOR = 0xFFCCCCCC;
    /** 分区标题行常态底色 */
    private static final int HEADER_BG_COLOR = 0x12FFFFFF;
    /** 分区标题行悬停底色 */
    private static final int HEADER_HOVER_COLOR = 0x1FFFFFFF;
    /** 控件距内容面板右边的内边距 */
    private static final int CONTROL_PAD = 8;
    private static final int SCROLLBAR_WIDTH = 6;
    private static final int SCROLLBAR_GAP = 4;
    // ==================== 背景壁纸 ====================
    /** 壁纸纹理（完整资源路径；SimpleTexture 不做前缀/后缀转换）。图片为 rgb24，无 alpha 通道。 */
    private static final Identifier BG_TEXTURE =
            Identifier.fromNamespaceAndPath(EnikZombietide.MODID, "textures/gui/settings_bg.png");
    /** 原始图片尺寸：5504×1112 的宽幅长图（超分辨率版，比例与旧版 1376×278 一致） */
    private static final int BG_TEX_W = 5504;
    private static final int BG_TEX_H = 1112;
    /** 当前水平滚动偏移（屏幕像素），切换分页时向目标平滑插值 */
    private float bgScroll = 0.0F;
    private boolean bgScrollReady = false;
    /** 记录上次渲染的窗口尺寸：尺寸变化时重新吸附背景偏移 */
    private int bgLastWidth = -1;
    private int bgLastHeight = -1;

    // ==================== 左下角封面 + 版本号 ====================
    /**
     * 3D 标题封面（"Zombie Tide" 字标）。
     * <p>原始 2311×335 大图在入包前已等比压到 1024×156，避免几 MB 的图直接进 jar；
     * 背景为透明（RGBA），叠在壁纸上不会出现方形色块。
     */
    private static final Identifier COVER_TEXTURE =
            Identifier.fromNamespaceAndPath(EnikZombietide.MODID, "textures/gui/settings_cover.png");
    /** 封面贴图的真实像素尺寸：必须与 settings_cover.png 完全一致，否则采样会错位 */
    private static final int COVER_TEX_W = 1024;
    private static final int COVER_TEX_H = 156;
    /** 封面在界面上的高度上下限（GUI 像素）：窗口越窄自动越小，避免压住「完成」按钮 */
    private static final int COVER_MAX_H = 28;
    private static final int COVER_MIN_H = 14;
    /** 封面组距屏幕左边缘 / 下边缘的留白 */
    private static final int COVER_MARGIN_LEFT = 8;
    private static final int COVER_MARGIN_BOTTOM = 5;
    /** 封面与版本号文字之间的间距 */
    private static final int COVER_TEXT_GAP = 8;
    /** 运行期缓存：mod 版本号只需从 ModList 取一次 */
    private static String cachedModVersion;

    // ==================== 历史控件引用（P1~P3 重构后已无代码读取） ====================
    // 说明：这些字段是重构前「把控件存起来方便后续读取」的产物。现在控件由 SettingsRegistry
    // 声明式创建、状态统一走 ZombietideConfig / ClientHudConfig，因此它们全部成了死字段。
    // 按项目约定「死代码保留并标注」——**保留不删**，仅作历史参考；新代码请勿再依赖。
    private Checkbox playerHordeEnabledCheckbox;
    private EditBox playerIntervalDaysEdit;
    private Checkbox playerIntervalRandomCheckbox;
    private EditBox playerIntervalMinEdit;
    private EditBox playerIntervalMaxEdit;
    private EditBox playerCountEdit;
    private Checkbox playerCountRandomCheckbox;
    private EditBox playerCountMinEdit;
    private EditBox playerCountMaxEdit;

    private Checkbox villagerHordeEnabledCheckbox;
    private EditBox villagerIntervalDaysEdit;
    private Checkbox villagerIntervalRandomCheckbox;
    private EditBox villagerIntervalMinEdit;
    private EditBox villagerIntervalMaxEdit;
    private EditBox villagerCountEdit;
    private Checkbox villagerCountRandomCheckbox;
    private EditBox villagerCountMinEdit;
    private EditBox villagerCountMaxEdit;

    private EditBox batchTickEdit;
    private EditBox batchSizeEdit;
    private EditBox villagerBatchSizeEdit;
    private EditBox playerRadiusEdit;
    private EditBox villagerRadiusEdit;
    private Checkbox spawnByBiomeCheckbox;
    private EditBox minSpawnDistEdit;
    private EditBox spawnAttemptsEdit;
    private EditBox distanceWeightEdit;
    private EditBox darkWeightEdit;
    private EditBox globalCapEdit;

    private Checkbox daylightBurnCheckbox;
    private Checkbox blockSleepCheckbox;
    private EditBox debtCapEdit;
    private EditBox despawnSecondsEdit;

    private Checkbox warningEnabledCheckbox;
    private Checkbox warningTitleCheckbox;
    private Checkbox warningSoundCheckbox;
    private EditBox villagerWarningRangeEdit;
    private EditBox villagerSleepBlockRangeEdit;
    private Checkbox blockNaturalSpawnCheckbox;

    private Checkbox hudEnabledCheckbox;
    private Checkbox showVillagerHordeCheckbox;
    private EditBox villagerRangeEdit;
    private EditBox villagerMaxEntriesEdit;
    private EditBox hudXEdit;
    private EditBox hudYEdit;
    private EditBox villagerHordeXEdit;
    private EditBox villagerHordeYEdit;
    private EditBox hudScaleEdit;
    private EditBox villagerHordeScaleEdit;
    private Checkbox hudBoldCheckbox;
    private Checkbox villagerHordeBoldCheckbox;
    /** 【v0.2.91】DAY X 渐进红（本机显示偏好，随 commitClientHud 落盘） */
    private boolean dayGradientRed;

    // ==================== 两阶段提交（v0.2.174） ====================

    /** 【v0.2.202 修 #504】草稿是否已初始化。从子屏幕（HUD 拖拽编辑）setScreen(parent) 返回时
     *  init() 会被再次调用，不能重复快照/覆盖 baseline，否则未应用的草稿会被当成 baseline 静默丢弃。 */
    private boolean draftsInitialized;

    /** 打开设置页时的世界级配置（baseline）：「放弃」恢复到它 */
    private ZombietideConfig baselineConfig;
    /** 打开设置页时的本机 HUD 配置（baseline） */
    private ZombietideConfig.HudConfig baselineHud;
    /** 打开设置页时的本机氛围配置（baseline） */
    private com.enik.zombietide.config.ClientAtmosphereConfig.Draft baselineAtmo;
    private boolean baselineDayGradientRed;
    private boolean baselineShowDebt;
    private boolean baselineShowAliveCount;

    /** 氛围草稿：界面读写它，点「应用/完成」才落盘 */
    private com.enik.zombietide.config.ClientAtmosphereConfig.Draft atmoDraft;
    /** 非 record 的本机偏好草稿（原先直接写 ClientHudConfig 单例，现在走草稿） */
    private boolean draftShowDebt;
    private boolean draftShowAliveCount;
    /** 【v0.2.174】本页面最近一次发给服务端的配置：用于区分「自己发的回包」与「别人改的下发」，避免每次应用都弹同步提示 */
    private ZombietideConfig lastPushedConfig;

    /**
     * 【v0.2.175】页面内横幅提示（替代聊天栏 toast——设置页是全屏 GUI，聊天栏被遮住根本看不见）。
     * <p>只有「别人改了服务端配置」时才显示；本页应用出去的回包静默。
     */
    private String bannerText;
    private long bannerUntilMs;

    public ZombietideSettingsScreen(Screen parent, ZombietideConfig config) {
        super(Component.literal(tr("zombietide.settings.title")));
        this.parent = parent;
        this.config = config;
    }

    @Override
    protected void init() {
        super.init();
        this.worldLoaded = this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null;
        // 【v0.2.137】兜底：单人/局域网世界若登录事件未下发权限包，本地玩家即房主。
        // 专用服务器绝不能走这条分支——权限必须由服务端下发。
        if (this.minecraft != null && this.minecraft.hasSingleplayerServer()
                && !com.enik.zombietide.network.ClientPermission.received()) {
            com.enik.zombietide.network.ClientPermission.set(4, true);
        }
        // 【v0.2.175】必须先把「上次同步的广播实例」初始化为当前值：
        // 否则字段为 null，第一次 render 必然判为「服务端推了新配置」→ 每次打开页面都弹同步提示。
        this.lastSyncedServerConfig = com.enik.zombietide.config.ConfigManager.getClientConfig();
        // 【v0.2.202 修 #504】草稿与 baseline 只在首次进入时快照。
        // 从 HUD 拖拽编辑界面返回时 init() 会再跑一次——无条件重跑会把当前未应用的草稿当成 baseline
        // （hasChanges 变 false → 点「完成」直接 return），并把 HUD/氛围草稿覆盖回磁盘值，导致改动静默丢失。
        if (!this.draftsInitialized) {
            this.draftsInitialized = true;
            this.hudConfig = ClientHudConfig.get();
            this.dayGradientRed = ClientHudConfig.dayGradientRed();
            // 【v0.2.174】草稿：非 record 的本机偏好 + 氛围配置都要先快照成 draft
            this.draftShowDebt = ClientHudConfig.showDebt();
            this.draftShowAliveCount = ClientHudConfig.showAliveCount();
            this.atmoDraft = com.enik.zombietide.config.ClientAtmosphereConfig.Draft.snapshot();
            // baseline：打开页面那一刻的真实状态，「放弃」回到这里
            this.baselineConfig = this.config;
            this.baselineHud = this.hudConfig;
            this.baselineAtmo = this.atmoDraft;
            this.baselineDayGradientRed = this.dayGradientRed;
            this.baselineShowDebt = this.draftShowDebt;
            this.baselineShowAliveCount = this.draftShowAliveCount;
            // 【v0.2.214】默认全部不展开；关闭后 30 秒内再次打开 → 恢复上次的标签页/滚动位置/展开状态；
            // 超过 30 秒 → 正常打开（全部不展开、默认标签栏位置）
            long nowMs = System.currentTimeMillis();
            if (lastClosedAtMs > 0L && lastTab != null && nowMs - lastClosedAtMs <= REOPEN_RESTORE_MS) {
                this.currentTab = isCategoryVisible(lastTab) ? lastTab : resolveInitialTab();
                this.scrollOffset = lastScrollOffset;
                this.sidebarScroll = lastSidebarScroll;
                this.expandedSections.clear();
                if (lastExpanded != null) this.expandedSections.addAll(lastExpanded);
            } else {
                // 【v0.2.137】若默认页对当前权限不可见，回退到第一个可见分类
                this.currentTab = resolveInitialTab();
                this.scrollOffset = 0;
                this.sidebarScroll = 0;
                this.expandedSections.clear();
            }
            this.lastClosedAtMs = 0L;   // 快照只消费一次
        }
        this.rebuildWidgets();
    }

    /**
     * 【v0.2.214】关闭设置页时记快照（任何关闭路径都会走到 removed：ESC / 完成 / 切到 HUD 拖拽界面）。
     * <p>切到 HUD 拖拽界面再返回是同一实例（{@code draftsInitialized} 守卫），init 不会走恢复分支，
     * 实例字段原样保留，不受快照影响。
     */
    @Override
    public void removed() {
        lastClosedAtMs = System.currentTimeMillis();
        lastTab = this.currentTab;
        lastScrollOffset = this.scrollOffset;
        lastSidebarScroll = this.sidebarScroll;
        lastExpanded = new java.util.HashSet<>(this.expandedSections);
        super.removed();
    }

    @Override
    protected void rebuildWidgets() {
        if (this.hudConfig == null) this.hudConfig = ClientHudConfig.get();
        this.tabLabels.clear();
        this.sectionHeaders.clear();
        this.rowBounds.clear();
        this.searchCategoryOf.clear();
        this.treeLines.clear();
        this.headerBoxes.clear();
        ensureSearchBox();
        this.clearWidgets();
        this.doneBtn = null;
        this.resetPageBtn = null;

        // ===== 内容控件（进入 renderable 列表，随 pose 平移） =====

        // 【P1 重构】选项定义全部收敛到 SettingsRegistry，这里只负责把「行」翻译成控件。
        // 【v0.2.211】右侧树形目录：分区 = 文件夹节点（可折叠），子项缩进 + fill 直绘连接线。
        // 【v0.2.212】GroupRow 可嵌套：递归构建，支持父子子层级；带开关的组把开关控件画在文件夹行上。
        // 搜索模式（currentRows 只返回 OptionRow）天然退化为平铺列表，无树。
        List<SettingRow> rows = currentRows();
        this.builtRows = rows;
        int y = buildTreeRows(rows, CONTENT_TOP + 8, 0, this.currentTab.name(), -1, -1);

        // ===== 固定底部按钮（手动渲染/命中）：放弃 + 应用 + 完成 =====
        int btnY = this.height - 28;
        // 【v0.2.135】按 3.1 布局图靠右下角：封面/版本在左，按钮在右
        // 【v0.2.174】[放弃] [应用] [完成]（Sodium 风格：放弃只在有改动时显示、应用只在有改动时可用）
        int rightEdge = this.width - 8;
        this.resetPageBtn = new FlatButton(rightEdge - 372, btnY, 120, 20,
                Component.literal(tr("zombietide.settings.button.undo")),
                false, this::discardAllDrafts);
        this.applyBtn = new FlatButton(rightEdge - 246, btnY, 120, 20,
                Component.literal(tr("zombietide.settings.button.apply")),
                false, this::applyAllDrafts);
        this.doneBtn = new FlatButton(rightEdge - 120, btnY, 120, 20,
                Component.literal(tr("zombietide.settings.button.done")),
                true, this::onDone);

        // 【P4】搜索无结果时给一行提示
        if (isSearching() && this.rowBounds.isEmpty()) {
            this.tabLabels.add(new LabelData("§7" + tr("zombietide.settings.search.none"),
                    contentLeft() + LABEL_PAD, CONTENT_TOP + 20));
        }

        // 内容高度：以最后一行底边为准 + 底部留白（P2 行高变小，公式同步简化）
        this.contentHeight = Math.max(ROW_HEIGHT, (y - CONTENT_TOP) + 16);
        this.scrollOffset = Math.max(0, Math.min(maxScroll(), this.scrollOffset));
        this.pendingRebuild = false;   // 任何一次重建都满足挂起的重建请求
        this.builtCanWorld = canWorldConfig();
    }

    /**
     * 【v0.2.156】值写入后调用：只有「可见行集合」真的变了才挂起重建设请求。
     * <p>只挂在开关 / 循环按钮路径，**不挂滑块 commit**——拖动中重建会销毁正在拖的控件。
     */
    private void requestRebuildIfRowsChanged() {
        if (this.pendingRebuild) return;
        if (currentRows().equals(this.builtRows)) return;
        this.pendingRebuild = true;
    }

    /**
     * 【v0.2.156】在事件分发（{@code super.mouseClicked/mouseReleased}）**返回之后**统一重建。
     * <p>不能在控件回调里同步重建：{@code ContainerEventHandler.mouseClicked} 会在回调返回后
     * 把 focused 设成刚被销毁的旧控件，而 {@code clearWidgets()} 不清 focused，
     * 会让 tooltip 的 {@code getFocused() == null} 门禁永久失效。
     * <p>此处只清 focused，绝不碰搜索框：搜索输入走 charTyped 的 responder 重建，与此路径无关。
     */
    private void flushPendingRebuild() {
        if (!this.pendingRebuild) return;
        this.pendingRebuild = false;
        this.setFocused(null);
        this.rebuildWidgets();
    }

    // ==================== 滚动几何 ====================

    private int viewHeight() {
        return Math.max(0, (this.height - CONTENT_BOTTOM) - CONTENT_TOP);
    }

    private int maxScroll() {
        return Math.max(0, this.contentHeight - viewHeight());
    }

    private int thumbHeight() {
        int vh = viewHeight();
        if (this.contentHeight <= 0 || vh <= 0) return vh;
        return Math.max(12, Math.min(vh, vh * vh / this.contentHeight));
    }

    private int thumbTop() {
        int ms = maxScroll();
        if (ms <= 0) return CONTENT_TOP;
        int range = Math.max(0, viewHeight() - thumbHeight());
        return CONTENT_TOP + (int) ((long) this.scrollOffset * range / ms);
    }

    private boolean isOverContent(double mouseY) {
        return mouseY >= CONTENT_TOP && mouseY <= this.height - CONTENT_BOTTOM;
    }

    /**
     * 【v0.2.135】鼠标是否真正在内容区（X + Y 都判）。
     * <p>此前「行悬停高亮」只判了 Y，导致鼠标停在左侧分类栏时，
     * 右边内容区同一高度的行仍被高亮，看起来像串区。tooltip 与右键重置统一改用本方法。
     */
    private boolean isOverContentArea(double mouseX, double mouseY) {
        return isOverContent(mouseY) && mouseX >= contentLeft() - 8;
    }

    private boolean isOverScrollBar(double mouseX, double mouseY) {
        if (this.contentHeight <= viewHeight() || !isOverContent(mouseY)) return false;
        int right = this.width - SCROLLBAR_GAP;
        int left = right - SCROLLBAR_WIDTH;
        return mouseX >= left - 3 && mouseX <= right + 3;
    }

    private static boolean isInside(AbstractWidget widget, double mouseX, double mouseY) {
        return mouseX >= widget.getX() && mouseX < widget.getX() + widget.getWidth()
                && mouseY >= widget.getY() && mouseY < widget.getY() + widget.getHeight();
    }

    // ==================== 渲染 ====================

    /**
     * 绘制 100% 不透明背景壁纸。
     * <ul>
     *   <li><b>放大铺满（cover）</b>：scale = max(屏宽/图宽, 屏高/图高)，额外 +2px 冗余，
     *       保证上下左右都不露黑边。图片是 5504×1112 的宽幅长图，按高度铺满后宽度远大于屏幕，
     *       正好留出左右滚动空间。</li>
     *   <li><b>不透明</b>：不再调用 renderBackground（那是半透明暗色遮罩）；
     *       整屏由 rgb24 图片覆盖（NativeImage 会把 alpha 填 255），并把 shader color 的 alpha 显式置 1。</li>
     *   <li><b>随分页左右滑动（安卓桌面壁纸式）</b>：滑动范围完全由图片绘制宽度决定
     *       —— maxScroll = drawW - 屏宽；第 1 个分页停在图片左边缘（偏移 0），
     *       最后一个分页停在图片右边缘（偏移 maxScroll），中间分页按进度落在中间。
     *       每帧平滑插值，首次打开/窗口尺寸变化时直接吸附到目标位置。</li>
     * </ul>
     */
    private void renderWallpaper(GuiGraphicsExtractor g) {
        int w = this.width;
        int h = this.height;

        // 窗口尺寸变化（改窗口大小 / GUI 缩放）时重新吸附，避免沿用旧偏移
        if (w != this.bgLastWidth || h != this.bgLastHeight) {
            this.bgLastWidth = w;
            this.bgLastHeight = h;
            this.bgScrollReady = false;
        }

        // +2 像素冗余，避免浮点取整在边缘留下 1px 缝隙
        float scale = Math.max((float) (w + 2) / BG_TEX_W, (float) (h + 2) / BG_TEX_H);
        float drawW = BG_TEX_W * scale;
        float drawH = BG_TEX_H * scale;
        // 滑动范围完全由「图片绘制宽度 - 屏幕宽度」决定
        float maxScroll = Math.max(0.0F, drawW - w);

        // 【v0.2.137】按可见分类计算进度，普通玩家只滚本机配置那一段
        java.util.List<SettingsCategory> visible = visibleCategories();
        int tabCount = visible.size();
        int tabIndex = visible.indexOf(this.currentTab);
        float progress = tabCount <= 1 ? 0.0F
                : (tabIndex < 0 ? 0 : tabIndex) / (float) (tabCount - 1);
        float target = maxScroll * progress;

        if (!this.bgScrollReady) {
            this.bgScroll = target;
            this.bgScrollReady = true;
        }
        // 平滑跟随，约十余帧到位；差值小于 0.5px 时直接吸附，避免无休止逼近
        this.bgScroll += (target - this.bgScroll) * 0.18F;
        if (Math.abs(target - this.bgScroll) < 0.5F) this.bgScroll = target;

        float scrollX = Math.max(0.0F, Math.min(maxScroll, this.bgScroll));
        float scrollY = Math.max(0.0F, (drawH - h) / 2.0F); // 垂直居中裁剪

        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        g.pose().translate(-scrollX / scale, -scrollY / scale);
        // 整张纹理按 pose 的 scale 放大；blit 的纹理采样与屏幕区域 1:1，缩放由 pose 完成
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, BG_TEXTURE, 0, 0, 0.0F, 0.0F, BG_TEX_W, BG_TEX_H, BG_TEX_W, BG_TEX_H);
        g.pose().popMatrix();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        // 【v0.2.158】实时同步外部变化：权限升降 / 服务端广播新配置（如 OP 改了村民列表开关）
        // 都会改变「可见行集合」。侧栏每帧现算所以会变，但右侧控件只在 rebuild 时生成——
        // 必须在这里比对并重建，否则会出现「页签已变、右侧仍是旧权限的内容」。
        // 【v0.2.163 修 #315】比较基准是「上次同步的广播实例」而不是编辑副本：
        // record 的 with* 每次都生成新实例，拿 this.config 比较会每帧判为「有新配置」，
        // 从而把玩家正在拖动/刚改的值覆盖回旧值。
        com.enik.zombietide.config.ZombietideConfig latest =
                com.enik.zombietide.config.ConfigManager.getClientConfig();
        if (latest != this.lastSyncedServerConfig) {
            this.lastSyncedServerConfig = latest;
            // 【v0.2.174】服务端权威：覆盖 baseline 与草稿，清空 dirty，并给出黄色显眼提示。
            // 但自己刚「应用」出去的配置会原样广播回来——那种回包静默处理，否则每次应用都弹提示。
            boolean mine = latest.equals(this.lastPushedConfig);
            this.config = latest;
            this.baselineConfig = latest;
            // 【v0.2.175】只在「确实是别人改的」且「本人是世界级配置管理员」时提示：
            // 普通玩家只有 HUD/氛围两页（纯本机），服务端配置对他们没有意义，不该被打扰。
            if (!mine && canWorldConfig()) {
                this.bannerText = tr("zombietide.settings.banner.server_synced");
                this.bannerUntilMs = System.currentTimeMillis() + 5000L;
                this.rebuildWidgets();
            }
        }
        boolean permissionChanged = canWorldConfig() != this.builtCanWorld;
        if (permissionChanged || !currentRows().equals(this.builtRows)) {
            // 权限降到看不见当前分类时回退（整页 OP 分类的行集合本身不变，必须靠 permissionChanged 触发）
            if (!isCategoryVisible(this.currentTab)) {
                this.currentTab = resolveInitialTab();
                this.scrollOffset = 0;
            }
            this.rebuildWidgets();
        }

        this.renderWallpaper(guiGraphics);

        // 标题固定在顶栏上部（y=16），下方留给两行常驻提示
        guiGraphics.centeredText(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);

        // 【v0.2.194】常驻操作提示：原先只藏在 tooltip 第三行，玩家根本不知道有滚轮微调与双击输入。
        // 现在固定显示在标题下方，内容区整体下移（CONTENT_TOP 已同步加大）。
        int hintX = contentLeft() + LABEL_PAD;
        guiGraphics.text(this.font,
                Component.literal("§8" + tr("zombietide.settings.tooltip.number_hint")),
                hintX, 36, 0xFFFFFFFF, false);
        guiGraphics.text(this.font,
                Component.literal("§8" + tr("zombietide.settings.tooltip.reset_hint")),
                hintX, 48, 0xFFFFFFFF, false);

        // 【v0.2.137】左上角权限标识：房主 / OP N / 普通玩家
        int permissionX = 8;
        int permissionY = 16;   // 【v0.2.194】与标题同高：不能再用 CONTENT_TOP 推算（加高后会掉到提示行上）
        guiGraphics.text(this.font,
                Component.literal(com.enik.zombietide.network.ClientPermission.label()),
                permissionX, permissionY, 0xFFFFFFFF, false);

        // 【P4】搜索框（固定顶栏右侧）
        if (this.searchBox != null) {
            // 搜索框垂直居中于顶栏
            this.searchBox.setY((CONTENT_TOP - 16) / 2);
            this.searchBox.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        }

        int scissorTop = CONTENT_TOP;
        int scissorBottom = this.height - CONTENT_BOTTOM;

        // 【P2】半透明深色面板：紧凑行叠在壁纸上仍然可读（壁纸本身不删不改）
        guiGraphics.fill(SIDEBAR_X - 4, scissorTop, SIDEBAR_X + SIDEBAR_WIDTH + 4,
                scissorBottom, 0x8C101014);
        guiGraphics.fill(contentLeft() - 8, scissorTop, this.width - 8,
                scissorBottom, 0x8C101014);

        // ===== 左侧分类栏：Sodium 风格扁平项（自绘，无原版按钮纹理） =====
        // 对齐《设置页重构方案》3.1：分类名左对齐 + 选项数量右对齐灰字；
        // 选中 = 淡橙底 + 左侧 3px 实橙条；未选中悬停 = 淡白底。
        // 【v0.2.195】窗口过小时分类栏放不下：裁剪到可视区 + 滚动偏移（否则会画到底栏/标题上）
        this.sidebarScroll = Math.max(0, Math.min(sidebarMaxScroll(), this.sidebarScroll));
        int sideTop = CONTENT_TOP;
        int sideBottom = this.height - CONTENT_BOTTOM;
        guiGraphics.enableScissor(SIDEBAR_X, sideTop, SIDEBAR_X + SIDEBAR_WIDTH, sideBottom);

        java.util.List<SettingsCategory> cats = visibleCategories();
        for (int i = 0; i < cats.size(); i++) {
            SettingsCategory cat = cats.get(i);
            int ix = SIDEBAR_X;
            int iy = sidebarItemY(i);
            int iw = SIDEBAR_WIDTH;
            int ih = SIDEBAR_ITEM_H;
            boolean selected = cat == this.currentTab;
            boolean hovered = mouseX >= ix && mouseX < ix + iw
                    && mouseY >= iy && mouseY < iy + ih;

            if (selected) {
                guiGraphics.fill(ix, iy, ix + iw, iy + ih, 0x4DFF4D4D);
                guiGraphics.fill(ix, iy, ix + 3, iy + ih, 0xFFFF4D4D);
            } else if (hovered) {
                guiGraphics.fill(ix, iy, ix + iw, iy + ih, 0x26FFFFFF);
            }

            guiGraphics.text(this.font, (selected ? "§f§l" : "§7") + tr(cat.key()),
                    ix + 10, iy + 7, 0xFFFFFFFF, false);
            String cnt = String.valueOf(optionCountOf(cat));
            guiGraphics.text(this.font, "§8" + cnt,
                    ix + iw - 9 - this.font.width(cnt), iy + 7, 0xFFFFFFFF, false);
        }
        guiGraphics.disableScissor();

        // 【v0.2.195】放不下时画侧栏滑条（贴右边缘 2px，不遮选项数量文字）
        int sMax = sidebarMaxScroll();
        if (sMax > 0) {
            int trackH = sidebarViewHeight();
            int trackX = SIDEBAR_X + SIDEBAR_WIDTH - 2;
            guiGraphics.fill(trackX, sideTop, trackX + 2, sideTop + trackH, 0x33FFFFFF);
            int thumbH = Math.max(14, trackH * sidebarViewHeight() / Math.max(1, sidebarContentHeight()));
            int thumbY = sideTop + (trackH - thumbH) * this.sidebarScroll / sMax;
            guiGraphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, 0xCCFFFFFF);
        }

        if (scissorBottom > scissorTop) {
            guiGraphics.enableScissor(contentLeft() - 8, scissorTop, this.width - 8, scissorBottom);
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().translate(0.0F, -this.scrollOffset);

            // 【P2 修】悬停高亮：整行淡色底；必须先确认鼠标在内容区，避免侧栏串区
            double contentCy = mouseY + this.scrollOffset;
            boolean overContent = isOverContentArea(mouseX, mouseY);
            for (RowBounds rb : this.rowBounds) {
                if (overContent && contentCy >= rb.y() && contentCy < rb.y() + rb.height()) {
                    guiGraphics.fill(contentLeft() - 6, rb.y() - 1,
                            this.width - 16, rb.y() + rb.height() - 1, 0x1FFFFFFF);
                    break;
                }
            }

            // 【P3】「已改动」标记：值 ≠ 默认值时在行尾点一个橙点（右键可单项重置）
            for (RowBounds rb : this.rowBounds) {
                OptionEntry e = rb.entry();
                // 【v0.2.174】标记语义改为「本次打开页面以来改过」（draft != baseline），
                // 不再是「≠ 默认值」——默认值语义已由预设承担。
                boolean modified = e.supportsDiscard()
                        ? e.reader().applyAsInt(this) != e.baselineReader().applyAsInt(this)
                        : false;
                if (modified) {
                    int dotY = rb.y() + rb.height() / 2;
                    guiGraphics.fill(this.width - 14, dotY - 2, this.width - 10, dotY + 2, 0xFFFF4D4D);
                }
            }

            // 【v0.2.211】树形连接线：fill 直绘（主干 + 肘线），随内容滚动
            for (TreeLine tl : this.treeLines) {
                guiGraphics.fill(tl.x1(), tl.y1(), tl.x2(), tl.y2(), tl.color());
            }

            // 【v0.2.211】分区标题 = 树形目录的文件夹节点：底色条 + fill 直绘三角 + 标题 + 项数
            // 【v0.2.213】无可见子项的组（如带开关的组关闭后子树被过滤为空）不画三角、不响应折叠/悬停
            boolean overHeader = isOverContentArea(mouseX, mouseY);
            double headerCy = mouseY + this.scrollOffset;
            for (SectionHeader h : this.sectionHeaders) {
                int screenY = h.y() - this.scrollOffset;
                if (screenY + SECTION_HEIGHT >= scissorTop && screenY <= scissorBottom) {
                    boolean hovered = overHeader && h.collapsible()
                            && mouseX >= h.x() - 6 && mouseX < contentRight()
                            && headerCy >= h.y() && headerCy < h.y() + SECTION_HEIGHT;
                    guiGraphics.fill(contentLeft() - 6, h.y(),
                            contentRight(), h.y() + SECTION_HEIGHT,
                            hovered ? HEADER_HOVER_COLOR : HEADER_BG_COLOR);
                    // 展开/折叠三角：fill 直绘（展开=向下，折叠=向右），不用字符；仅可折叠时画
                    int ax = h.x();
                    int ay = h.y() + (SECTION_HEIGHT - 9) / 2;
                    if (h.collapsible()) {
                        if (h.expanded()) {
                            for (int k = 0; k < 4; k++) {
                                guiGraphics.fill(ax + k, ay + k, ax + 9 - k, ay + k + 1, TREE_ARROW_COLOR);
                            }
                        } else {
                            for (int k = 0; k < 4; k++) {
                                guiGraphics.fill(ax + k, ay + k, ax + k + 1, ay + 9 - k, TREE_ARROW_COLOR);
                            }
                        }
                    }
                    String title = "§c§l" + h.title();
                    int textY = h.y() + (SECTION_HEIGHT - 8) / 2;
                    guiGraphics.text(this.font, Component.literal(title),
                            h.x() + 14, textY, 0xFFFFFFFF, false);
                    String cnt = "§8(" + h.childCount() + ")";
                    guiGraphics.text(this.font, Component.literal(cnt),
                            h.x() + 14 + this.font.width(title) + 6, textY, 0xFFFFFFFF, false);
                }
            }

            // 仅渲染内容控件，不能调用 super.render：
            // Screen.render 内部会再次调用 renderBackground，在 scissor+translate 下重复绘制背景。
            for (Renderable renderable : this.renderables) {
                renderable.extractRenderState(guiGraphics, mouseX, mouseY + this.scrollOffset, partialTick);
            }

            // 设置名（左对齐，只偏移一次）
            for (LabelData label : this.tabLabels) {
                int screenY = label.y() - this.scrollOffset;
                if (screenY + 9 >= scissorTop && screenY <= scissorBottom) {
                    guiGraphics.text(this.font, Component.literal(label.text()),
                            label.x(), label.y(), 0xFFFFFFFF, false);
                }
            }

            guiGraphics.pose().popMatrix();
            guiGraphics.disableScissor();
        }

        drawScrollBar(guiGraphics);

        // 【v0.2.175】页面内横幅（黄色）：替代聊天栏提示，几秒后自动消失
        if (this.bannerText != null && System.currentTimeMillis() < this.bannerUntilMs) {
            int bw = this.font.width(this.bannerText);
            int bx = Math.max(8, (this.width - bw) / 2);
            guiGraphics.fill(bx - 8, 6, bx + bw + 8, 22, 0xAA1A1400);
            guiGraphics.text(this.font, this.bannerText, bx, 10, 0xFFFFFF55, true);
        }

        // 【v0.2.174】按钮状态每帧按 hasChanges() 刷新（Sodium 的联动语义）
        boolean changed = hasChanges();
        if (this.resetPageBtn != null) {
            this.resetPageBtn.visible = changed;             // 放弃：有改动才显示
            if (this.resetPageBtn.visible) {
                this.resetPageBtn.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
            }
        }
        if (this.applyBtn != null) {
            this.applyBtn.active = changed;                  // 应用：有改动才可用
            this.applyBtn.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        }
        if (this.doneBtn != null) {
            this.doneBtn.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        }

        // 【P2】悬停提示：描述与详细说明都搬到这里。
        // 本屏幕刻意不调用 super.render（会在 scissor+translate 下重复绘制背景），
        // 因此 Screen 自带的 tooltip 渲染不会执行，必须手动绘制。
        if (this.getFocused() == null && isOverContentArea(mouseX, mouseY)) {
            double cy = mouseY + this.scrollOffset;
            for (RowBounds rb : this.rowBounds) {
                if (cy >= rb.y() && cy < rb.y() + rb.height()) {
                    List<Component> lines = new ArrayList<>();
                    lines.add(Component.literal("§f" + tr(rb.entry().descKey())));
                    lines.add(Component.literal("§7" + tr(rb.entry().tipKey())));
                    // 【v0.2.194】操作提示已移到顶栏常驻，tooltip 只保留「这项是什么 + 详细说明」
                    guiGraphics.setTooltipForNextFrame(this.font, lines,
                            java.util.Optional.empty(), mouseX, mouseY);
                    break;
                }
            }
        }

        // 左下角：3D 标题封面 + 运行期版本号（固定，不随内容滚动）
        renderCoverAndVersion(guiGraphics);
    }

    /**
     * 读取当前正在运行的 mod 版本号。
     * <p>来源是构建时由 {@code gradle.properties} 的 {@code mod_version} 注入到
     * {@code neoforge.mods.toml} 的 version 字段，运行期再从 ModList 读回，
     * 因此发版只改 gradle.properties，界面会自动跟着变，不需要动界面代码。
     */
    private static String modVersion() {
        if (cachedModVersion == null) {
            cachedModVersion = ModList.get().getMods().stream()
                    .filter(info -> EnikZombietide.MODID.equals(info.getModId()))
                    .map(info -> info.getVersion().toString())
                    .findFirst()
                    .orElse("unknown");
        }
        return cachedModVersion;
    }

    /**
     * 左下角绘制「3D 标题封面 + 版本号：xxx」。
     * <p>绘制方式与壁纸保持一致：{@code blit} 只按纹理原始像素采样，缩放全部交给 pose，
     * 这样封面能任意缩小而不会只画出左上角一块（blit 的 width/height 同时参与 UV 计算）。
     * 尺寸随窗口宽度收缩；横向空间不足时继续等比缩小，小到没有意义就整块不画。
     */
    private void renderCoverAndVersion(GuiGraphicsExtractor g) {
        String versionText = tr("zombietide.settings.version") + " " + modVersion();
        int textW = this.font.width(versionText);

        int drawH = this.width / 34;
        if (drawH > COVER_MAX_H) drawH = COVER_MAX_H;
        if (drawH < COVER_MIN_H) drawH = COVER_MIN_H;
        int drawW = Math.max(1, Math.round(drawH * (float) COVER_TEX_W / COVER_TEX_H));

        // 整组左对齐：只有「完成」按钮左缘之前才是可用空间，避免窄窗口下压住按钮
        int doneLeft = this.doneBtn != null
                ? this.doneBtn.getX()
                : this.width / 2 - 60;
        int avail = (doneLeft - 8) - COVER_MARGIN_LEFT;
        int need = drawW + COVER_TEXT_GAP + textW;
        if (need > avail) {
            int maxCoverW = avail - COVER_TEXT_GAP - textW;
            if (maxCoverW < 24) return; // 窗口太窄，画出来只会糊成一团，直接跳过
            float k = (float) maxCoverW / drawW;
            drawW = maxCoverW;
            drawH = Math.max(1, Math.round(drawH * k));
            need = drawW + COVER_TEXT_GAP + textW;
        }
        if (need > avail) return;

        int coverX = COVER_MARGIN_LEFT;
        int coverY = this.height - COVER_MARGIN_BOTTOM - drawH;

        // 封面带 alpha 通道，必须开混合，否则透明区域会渲染成黑块
        g.pose().pushMatrix();
        g.pose().translate(coverX, coverY);
        g.pose().scale((float) drawW / COVER_TEX_W, (float) drawH / COVER_TEX_H);
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, COVER_TEXTURE, 0, 0, 0.0F, 0.0F, COVER_TEX_W, COVER_TEX_H, COVER_TEX_W, COVER_TEX_H);
        g.pose().popMatrix();

        // 版本号在封面右侧，与封面垂直居中对齐
        int textX = coverX + drawW + COVER_TEXT_GAP;
        int textY = coverY + (drawH - this.font.lineHeight) / 2;
        g.text(this.font, versionText, textX, textY, 0xFFFFFFFF, true);
    }

    private void drawScrollBar(GuiGraphicsExtractor guiGraphics) {
        int vh = viewHeight();
        if (this.contentHeight <= vh || vh <= 0) return;
        int right = this.width - SCROLLBAR_GAP;
        int left = right - SCROLLBAR_WIDTH;
        int top = CONTENT_TOP;
        int bottom = this.height - CONTENT_BOTTOM;
        guiGraphics.fill(left, top, right, bottom, 0x30FFFFFF);
        int thumbTop = thumbTop();
        guiGraphics.fill(left, thumbTop, right, thumbTop + thumbHeight(), 0x90B4B2A9);
    }

    // ==================== 输入 ====================

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        // 【v0.2.193】有滑块正在内联编辑：这次点击只用来「提交并失焦」，不触发其它控件
        for (var child : this.children()) {
            if (child instanceof com.enik.zombietide.client.gui.settings.control.IntSliderControl sl
                    && sl.isEditing()) {
                sl.finishEdit();
                return true;
            }
        }
        // 【P4】搜索框优先命中
        if (this.searchBox != null && isInside(this.searchBox, mouseX, mouseY)) {
            this.setFocused(this.searchBox);
            this.searchBox.mouseClicked(event, false);
            return true;
        }

        if (button == 0 && isOverScrollBar(mouseX, mouseY)) {
            this.draggingScrollBar = true;
            this.scrollBarStartY = (int) mouseY;
            this.scrollOffsetStart = this.scrollOffset;
            return true;
        }

        if (button == 0) {
            // 侧栏分类（自绘，按矩形命中）
            java.util.List<SettingsCategory> clickCats = visibleCategories();
            // 【v0.2.195】必须先确认鼠标在侧栏可视区内：滚动后底部项可能算到可视区外，
            // 否则点底栏按钮会被当成点了那个「看不见的分类」。
            boolean overSidebar = isOverSidebar(mouseX, mouseY);
            for (int i = 0; i < clickCats.size() && overSidebar; i++) {
                int iy = sidebarItemY(i);
                if (mouseX >= SIDEBAR_X && mouseX < SIDEBAR_X + SIDEBAR_WIDTH
                        && mouseY >= iy && mouseY < iy + SIDEBAR_ITEM_H) {
                    this.setFocused(null);
                    this.currentTab = clickCats.get(i);
                    this.scrollOffset = 0;
                    clearSearch();
                    this.rebuildWidgets();
                    return true;
                }
            }
            if (this.resetPageBtn != null && this.resetPageBtn.visible
                    && isInside(this.resetPageBtn, mouseX, mouseY)) {
                this.setFocused(null);
                this.resetPageBtn.mouseClicked(event, false);
                return true;
            }
            if (this.applyBtn != null && this.applyBtn.active
                    && isInside(this.applyBtn, mouseX, mouseY)) {
                this.setFocused(null);
                this.applyBtn.mouseClicked(event, false);
                return true;
            }
            if (this.doneBtn != null && isInside(this.doneBtn, mouseX, mouseY)) {
                this.setFocused(null);
                this.doneBtn.mouseClicked(event, false);
                return true;
            }
        }

        // 【v0.2.211】树形目录：左键点分区标题 = 折叠/展开（不是控件，直接重建；同侧栏点击口径）
        if (button == 0 && isOverContentArea(mouseX, mouseY)) {
            double headerCy = mouseY + this.scrollOffset;
            for (SectionHeaderBox hb : this.headerBoxes) {
                if (mouseX >= hb.x1() && mouseX < hb.x2()
                        && headerCy >= hb.y1() && headerCy < hb.y2()) {
                    this.setFocused(null);
                    if (!this.expandedSections.remove(hb.id())) {
                        this.expandedSections.add(hb.id());
                    }
                    this.rebuildWidgets();
                    return true;
                }
            }
        }

        // 【v0.2.174】右键点某一行 = 放弃此项
        if (button == 1 && isOverContentArea(mouseX, mouseY)) {
            double cy = mouseY + this.scrollOffset;
            for (RowBounds rb : this.rowBounds) {
                if (cy >= rb.y() && cy < rb.y() + rb.height()) {
                    this.setFocused(null);
                    resetOption(rb.entry());
                    return true;
                }
            }
        }

        if (isOverContent(mouseY)) {
            boolean handled = super.mouseClicked(new MouseButtonEvent(mouseX, mouseY + this.scrollOffset,
                    new net.minecraft.client.input.MouseButtonInfo(button, 0)), doubleClick);
            flushPendingRebuild();   // 【v0.2.156】必须在 super 之后，避免焦点指向已销毁控件
            if (!handled) this.setFocused(null);
            return handled;
        }

        this.setFocused(null);
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (this.draggingScrollBar && button == 0) {
            int ms = maxScroll();
            int range = Math.max(0, viewHeight() - thumbHeight());
            if (ms > 0 && range > 0) {
                int delta = (int) mouseY - this.scrollBarStartY;
                long target = (long) this.scrollOffsetStart + (long) delta * ms / range;
                this.scrollOffset = (int) Math.max(0, Math.min(ms, target));
            }
            return true;
        }
        if (isOverContent(mouseY)) {
            return super.mouseDragged(new MouseButtonEvent(mouseX, mouseY + this.scrollOffset,
                    new net.minecraft.client.input.MouseButtonInfo(button, 0)), dragX, dragY);
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (this.draggingScrollBar && button == 0) {
            this.draggingScrollBar = false;
            return true;
        }
        // 【v0.2.161 修 #302】鼠标移出内容区再松手也要转发：否则滑块 dragging 卡住、值不提交。
        // super.mouseReleased 只看控件自身的 dragging 状态，不判 isMouseOver，安全。
        boolean handled = super.mouseReleased(new MouseButtonEvent(mouseX, mouseY + this.scrollOffset,
                new net.minecraft.client.input.MouseButtonInfo(button, 0)));
        flushPendingRebuild();   // 【v0.2.156】滑块路径通常无挂起请求，天然不触发
        return handled || isOverContent(mouseY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // 【v0.2.195】鼠标在侧栏且放不下时：滚轮滚动侧栏（优先于内容列表）
        if (isOverSidebar(mouseX, mouseY) && sidebarMaxScroll() > 0) {
            this.sidebarScroll = (int) Math.max(0, Math.min(sidebarMaxScroll(),
                    this.sidebarScroll - scrollY * 24));
            return true;
        }
        // 【v0.2.193】悬停数值文字区时滚轮 = 微调 ±1（Shift ±10），不滚动列表。
        // 只在右侧 VALUE_W 宽的小矩形内生效，悬停轨道其它位置仍是正常滚动。
        double contentY = mouseY + this.scrollOffset;
        // isOverContent：滑块滚出可视区后坐标仍可能命中，必须排除
        for (var child : this.children()) {
            if (isOverContent(mouseY)
                    && child instanceof com.enik.zombietide.client.gui.settings.control.IntSliderControl sl
                    && sl.visible && sl.active && sl.isOverValue(mouseX, contentY)) {
                boolean shift = com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                        net.minecraft.client.Minecraft.getInstance().getWindow(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT)
                || com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                        net.minecraft.client.Minecraft.getInstance().getWindow(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT);
                sl.nudge(scrollY > 0 ? 1 : -1, shift);
                return true;
            }
        }
        if (isOverContent(mouseY) && this.contentHeight > viewHeight()) {
            int ms = maxScroll();
            this.scrollOffset = (int) Math.max(0, Math.min(ms, this.scrollOffset - scrollY * 24));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    /** 【v0.2.174】Sodium 语义：Esc 关闭前先丢弃未应用的改动（onClose 本身不落盘） */
    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        // 【P4】搜索框聚焦时接收字符
        if (this.searchBox != null && this.searchBox.isFocused()
                && this.searchBox.charTyped(event)) {
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int keyCode = event.key();
        int scanCode = event.scancode();
        int modifiers = event.modifiers();
        // 【v0.2.193】数值内联编辑优先：编辑中的数字/退格/回车/ESC 全部归该滑块，
        // 否则 ESC 会直接「放弃并关闭界面」、回车会被搜索框逻辑吞掉。
        for (var child : this.children()) {
            if (child instanceof com.enik.zombietide.client.gui.settings.control.IntSliderControl sl
                    && sl.isEditing() && sl.keyPressed(event)) {
                return true;
            }
        }
        // 【v0.2.174】Sodium 语义：有未应用的改动时按 Esc = 先放弃再关闭（不落盘）
        if (keyCode == InputConstants.KEY_ESCAPE && !(this.searchBox != null && this.searchBox.isFocused())
                && hasChanges()) {
            discardAllDrafts();
            onClose();
            return true;
        }
        // 【P4】搜索框聚焦时优先接收按键：ESC 清空搜索（不关界面），回车收起焦点
        if (this.searchBox != null && this.searchBox.isFocused()) {
            if (keyCode == InputConstants.KEY_ESCAPE) {
                clearSearch();
                this.setFocused(null);
                this.rebuildWidgets();
                return true;
            }
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                this.setFocused(null);
                return true;
            }
            if (this.searchBox.keyPressed(event)) return true;
        }

        if (keyCode == InputConstants.KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    // ==================== 权限过滤（v0.2.137） ====================

    /** 【v0.2.155】当前玩家是否有世界级配置权限（OP 2+ / 单机房主） */
    private boolean canWorldConfig() {
        return com.enik.zombietide.network.ClientPermission.canModifyWorldConfig();
    }

    private boolean isCategoryVisible(SettingsCategory cat) {
        return switch (cat) {
            case PRESET, PLAYER, VILLAGER, SPAWN, WORLD, WARNING, LOG ->
                    com.enik.zombietide.network.ClientPermission.canModifyWorldConfig();
            case HUD, ATMO -> true;
        };
    }

    /** 当前玩家可见的分类（按枚举顺序） */
    private java.util.List<SettingsCategory> visibleCategories() {
        java.util.List<SettingsCategory> out = new ArrayList<>();
        for (SettingsCategory cat : SettingsCategory.values()) {
            if (isCategoryVisible(cat)) out.add(cat);
        }
        return out;
    }

    /** 若当前分类因权限不可见，回退到第一个可见分类 */
    private SettingsCategory resolveInitialTab() {
        if (isCategoryVisible(this.currentTab)) return this.currentTab;
        java.util.List<SettingsCategory> visible = visibleCategories();
        return visible.isEmpty() ? SettingsCategory.HUD : visible.get(0);
    }

    // ==================== 搜索（P4） ====================

    private boolean isSearching() {
        return !this.searchQuery.isBlank();
    }

    /**
     * 当前要渲染的行：无搜索时是当前分类；有搜索时**跨全部分类**平铺匹配项。
     * <p>跨分类是 Sodium 的做法——搜「半径」能同时看到玩家半径和村民半径。
     */
    private List<SettingRow> currentRows() {
        if (!isSearching()) {
            return SettingsRegistry.visibleRowsFor(this.currentTab, canWorldConfig(), this);
        }
        String q = this.searchQuery.trim().toLowerCase(Locale.ROOT);
        List<SettingRow> out = new ArrayList<>();
        // 【v0.2.215 修】visibleRowsFor 自 0.2.212 起返回嵌套树，必须递归收集（否则搜索永远为空）
        List<SettingRow.OptionRow> opts = new ArrayList<>();
        for (SettingsCategory cat : visibleCategories()) {
            opts.clear();
            SettingsRegistry.collectOptionRows(SettingsRegistry.visibleRowsFor(cat, canWorldConfig(), this), opts);
            for (SettingRow.OptionRow optRow : opts) {
                OptionEntry e = optRow.entry();
                if (matchesSearch(e, cat, q)) {
                    this.searchCategoryOf.put(e, cat);
                    out.add(optRow);
                }
            }
        }
        return out;
    }

    /** 匹配名称 / 描述 / 分类名（不区分大小写） */
    private boolean matchesSearch(OptionEntry e, SettingsCategory cat, String q) {
        return tr(e.nameKey()).toLowerCase(Locale.ROOT).contains(q)
                || tr(e.descKey()).toLowerCase(Locale.ROOT).contains(q)
                || tr(cat.key()).toLowerCase(Locale.ROOT).contains(q);
    }

    /** 搜索框按需创建；已存在时只更新位置（窗口尺寸变化） */
    private void ensureSearchBox() {
        int w = Math.max(110, Math.min(180, this.width / 3));
        if (this.searchBox == null) {
            this.searchBox = new EditBox(this.font, this.width - 8 - w, 4, w, 16,
                    Component.literal(tr("zombietide.settings.search.hint")));
            this.searchBox.setHint(Component.literal("§8" + tr("zombietide.settings.search.hint")));
            this.searchBox.setMaxLength(64);
            this.searchBox.setValue(this.searchQuery);
            this.searchBox.setResponder(text -> {
                if (this.updatingSearch) return;
                if (text.equals(this.searchQuery)) return;
                this.searchQuery = text;
                this.scrollOffset = 0;
                rebuildWidgets();
            });
        } else {
            this.searchBox.setX(this.width - 8 - w);
            this.searchBox.setWidth(w);
        }
    }

    /** 清空搜索（点侧栏分类时调用） */
    private void clearSearch() {
        if (this.searchQuery.isEmpty()) return;
        this.searchQuery = "";
        this.updatingSearch = true;
        if (this.searchBox != null) this.searchBox.setValue("");
        this.updatingSearch = false;
    }

    // ==================== 布局几何（P2） ====================

    /** 内容区左边界（分类栏右侧 + 间距） */
    private int contentLeft() {
        return SIDEBAR_X + SIDEBAR_WIDTH + CONTENT_PAD;
    }

    /** 内容区右边界 */
    private int contentRight() {
        return this.width - 16;
    }

    /** 侧栏第 index 项的顶部 Y（固定布局，不随滚动） */
    /**
     * 【v0.2.195】侧栏可视高度（顶栏下沿到内容区下沿）。
     * <p>分类项按这个高度裁剪：超出部分不绘制、不可点，只能靠滚动看。
     */
    private int sidebarViewHeight() {
        return Math.max(0, (this.height - CONTENT_BOTTOM) - CONTENT_TOP - SIDEBAR_TOP_PAD);
    }

    /** 侧栏内容总高（n 项 + n-1 个间隔） */
    private int sidebarContentHeight() {
        int n = visibleCategories().size();
        if (n <= 0) return 0;
        return n * (SIDEBAR_ITEM_H + SIDEBAR_ITEM_GAP) - SIDEBAR_ITEM_GAP;
    }

    /** 侧栏最大滚动量；为 0 表示放得下，不需要滚动（也不需要画滑条） */
    private int sidebarMaxScroll() {
        return Math.max(0, sidebarContentHeight() - sidebarViewHeight());
    }

    /** 鼠标是否在侧栏矩形内（滚轮滚动侧栏用） */
    private boolean isOverSidebar(double mx, double my) {
        return mx >= SIDEBAR_X && mx < SIDEBAR_X + SIDEBAR_WIDTH
                && my >= CONTENT_TOP && my < this.height - CONTENT_BOTTOM;
    }

    private int sidebarItemY(int index) {
        return CONTENT_TOP + SIDEBAR_TOP_PAD
                + index * (SIDEBAR_ITEM_H + SIDEBAR_ITEM_GAP) - this.sidebarScroll;
    }

    /** 某分类的选项数量（侧栏右侧显示，方案 3.1 布局图要求） */
    private int optionCountOf(SettingsCategory cat) {
        // 【v0.2.215 修】0.2.212 起为嵌套树，必须递归计数（否则侧栏项数恒为 0）
        return SettingsRegistry.countOptionRows(SettingsRegistry.visibleRowsFor(cat, canWorldConfig(), this));
    }

    /** 控件宽度：窗口很窄时收缩，保证标签至少留 140px */
    private int controlWidth() {
        return Math.min(FIELD_WIDTH, Math.max(70, contentRight() - contentLeft() - 140));
    }

    /** 控件左边界：右对齐 */
    private int controlX() {
        return contentRight() - controlWidth() - CONTROL_PAD;
    }

    /** 【P4】搜索模式下的标签：前面加「分类 · 」，避免「间隔天数」这类同名项分不清 */
    private String labelTextFor(OptionEntry e) {
        String base = labelText(e.scope(), e.nameKey());
        if (this.searchQuery.isBlank()) return base;
        SettingsCategory cat = this.searchCategoryOf.get(e);
        return cat == null ? base : "§8" + tr(cat.key()) + " §7· §r" + base;
    }

    /** 拼装「作用域徽标 + 名称」 */
    private String labelText(OptionScope scope, String label) {
        return (scope == null ? "" : "§l" + scope.color() + "[" + tr(scope.key()) + "] §r§f") + tr(label);
    }

    /**
     * 合并描述与详细提示为两行文本。
     * <p><b>当前未被调用</b>：P3 起 tooltip 直接从 {@code OptionEntry.descKey()/tipKey()} 取键
     * 并追加「右键重置」提示，由 render 内的 renderTooltip 直接拼装。
     * 按项目约定「死代码保留并标注」保留，未删除。
     */
    private String tooltipText(String desc, String tip) {
        return "§f" + tr(desc) + "\n§7" + tr(tip);
    }

    // ==================== 控件工厂与树形目录构建 ====================

    /** 【v0.2.212】缩进：depth × TREE_INDENT（封顶 3 级，窄窗口下避免把标签挤没） */
    private int indentX(int depth) {
        return contentLeft() + LABEL_PAD + TREE_INDENT * Math.min(depth, 3);
    }

    /**
     * 【v0.2.212】递归构建树形目录（GroupRow 可嵌套，支持父子子层级）。
     * <p>每个组节点：标题行（底色/三角/项数在 render 绘制；命中区在这里登记）+
     * 可选的开关控件（真实开关渲染在文件夹行右侧，tooltip/右键放弃/改动标记走 rowBounds）。
     * 展开时递归子层：子项标签缩进一级、登记肘线，本组主干在子层构建结束后收口
     * （从本组三角中心到最后一个直接子项的肘线）。
     *
     * @param rows        本层可见行（已过滤）
     * @param y           起始 y（内容坐标系）
     * @param depth       层级（根组 = 0）
     * @param path        折叠状态路径（分类名 + 父组 id 链）
     * @param trunkX      父组主干 X；-1 = 顶层（无父连接线）
     * @param trunkStartY 父主干起点（父组三角中心）
     * @return 结束 y
     */
    private int buildTreeRows(List<SettingRow> rows, int y, int depth, String path, int trunkX, int trunkStartY) {
        int lastElbowY = -1;   // 本层最后一个直接子项的肘线（父主干收口用）
        for (SettingRow row : rows) {
            switch (row) {
                case SettingRow.GroupRow g -> {
                    int gx = indentX(depth);
                    int children = SettingsRegistry.countOptionRows(g.children());
                    if (trunkX >= 0) {
                        int elbowY = y + SECTION_HEIGHT / 2;
                        this.treeLines.add(new TreeLine(trunkX, elbowY, gx - 5, elbowY + 1, TREE_ELBOW_COLOR));
                        lastElbowY = elbowY;
                    }
                    String id = path + "/" + g.id();
                    // 【v0.2.213】无可见子项的组不可折叠：不画三角、不登记折叠命中区（带开关的组关闭后即此状态）
                    boolean collapsible = children > 0;
                    boolean expanded = collapsible && this.expandedSections.contains(id);
                    this.sectionHeaders.add(new SectionHeader(id, tr(g.titleKey()), gx, y, children, expanded, collapsible));
                    if (collapsible) {
                        // 折叠命中区：带开关的组要避开开关控件（开关是真实控件，super 优先命中）
                        int hitX2 = g.toggle() != null ? controlX() - 6 : contentRight();
                        this.headerBoxes.add(new SectionHeaderBox(contentLeft() - 6, y, hitX2, y + SECTION_HEIGHT, id));
                    }
                    if (g.toggle() != null) {
                        this.rowBounds.add(new RowBounds(y, SECTION_HEIGHT, g.toggle()));
                        FlatToggle toggle = new FlatToggle(controlX(), y + (SECTION_HEIGHT - FIELD_HEIGHT) / 2,
                                controlWidth(), FIELD_HEIGHT,
                                g.toggle().reader().applyAsInt(this) != 0,
                                Component.literal(tr("zombietide.settings.value.on")),
                                Component.literal(tr("zombietide.settings.value.off")),
                                v -> applyOption(g.toggle(), v ? 1 : 0));
                        this.addRenderableWidget(toggle);
                    }
                    y += SECTION_HEIGHT;
                    if (expanded) {
                        y = buildTreeRows(g.children(), y, depth + 1, id, gx + 4, y - SECTION_HEIGHT + SECTION_HEIGHT / 2);
                    }
                }
                case SettingRow.NoteRow note -> y = addNote(note.textKey(), y);
                case SettingRow.OptionRow optRow -> {
                    OptionEntry e = optRow.entry();
                    int lx = indentX(depth);
                    if (trunkX >= 0) {
                        int elbowY = y + ROW_HEIGHT / 2;
                        this.treeLines.add(new TreeLine(trunkX, elbowY, lx - 5, elbowY + 1, TREE_ELBOW_COLOR));
                        lastElbowY = elbowY;
                    }
                    this.tabLabels.add(new LabelData(labelTextFor(e), lx, y + (ROW_HEIGHT - 8) / 2));
                    this.rowBounds.add(new RowBounds(y, ROW_HEIGHT, e));
                    switch (e.type()) {
                        case TOGGLE -> addToggle(e, e.reader().applyAsInt(this) != 0, y);
                        case INT -> addIntSlider(e, e.reader().applyAsInt(this), y);
                        case CYCLE -> addCycleButton(e, () -> e.cycleLabel().apply(this), y,
                                () -> e.cycleAction().accept(this));
                    }
                    y += ROW_HEIGHT;
                }
            }
        }
        if (trunkX >= 0 && lastElbowY >= 0) {
            this.treeLines.add(new TreeLine(trunkX, trunkStartY, trunkX + 1, lastElbowY, TREE_TRUNK_COLOR));
        }
        return y;
    }

    private int addNote(String text, int y) {
        this.tabLabels.add(new LabelData("§8" + tr(text), contentLeft() + LABEL_PAD, y + 4));
        return y + 18;
    }

    /** 【v0.2.133】开关改为 Sodium 风格扁平胶囊（原版 Checkbox 带方块勾选纹理，与自绘界面冲突）。
     *  标签 / 命中区由 {@link #buildTreeRows} 统一登记。 */
    private void addToggle(OptionEntry e, boolean checked, int y) {
        FlatToggle toggle = new FlatToggle(
                controlX(), y + (ROW_HEIGHT - FIELD_HEIGHT) / 2, controlWidth(), FIELD_HEIGHT,
                checked,
                Component.literal(tr("zombietide.settings.value.on")),
                Component.literal(tr("zombietide.settings.value.off")),
                v -> applyOption(e, v ? 1 : 0));
        this.addRenderableWidget(toggle);
    }

    /** 【P3】数字选项改用滑块：拖动调值 / 点击轨道跳转 / Shift 精调 */
    private void addIntSlider(OptionEntry e, int value, int y) {
        IntSliderControl slider = new IntSliderControl(
                controlX(), y + (ROW_HEIGHT - FIELD_HEIGHT) / 2, controlWidth(), FIELD_HEIGHT,
                e.min(), e.max(), value,
                // 拖动中只改内存状态，不发包
                v -> e.writer().accept(this, v),
                // 松手/跳转后提交一次
                () -> commitOption(e));
        this.addRenderableWidget(slider);
    }

    /**
     * 【v0.2.134】循环按钮改用自绘扁平按钮。
     * <p>文字走 {@code dynamicText} 每帧取值：点击后 onPress 改配置，下一帧自动显示新值，
     * 无需手动 setMessage（旧写法在重建列表时会打断当前点击）。
     */
    private void addCycleButton(OptionEntry e, java.util.function.Supplier<String> valueText,
                                int y, Runnable onPress) {
        FlatButton btn = new FlatButton(
                controlX(), y + (ROW_HEIGHT - FIELD_HEIGHT) / 2, controlWidth(), FIELD_HEIGHT,
                Component.literal(valueText.get()), false,
                () -> {
                    onPress.run();
                    markDirty();   // 【v0.2.174】不再立即 pushConfig：点「应用/完成」才提交
                    requestRebuildIfRowsChanged();   // 【v0.2.156】血债模式 → 上限可见性
                },
                () -> Component.literal(valueText.get()));
        this.addRenderableWidget(btn);
    }

    /** 【v0.2.174】只写草稿 + 标 dirty（原先这里会立即提交；两阶段提交下要点「应用/完成」才生效） */
    private void applyOption(OptionEntry entry, int value) {
        entry.writer().accept(this, value);
        markDirty();
        requestRebuildIfRowsChanged();   // 【v0.2.156】开关可能改变参数可见性
    }

    /** 【v0.2.174】两阶段提交：滑块松手只标 dirty，实际提交统一走 {@link #applyAllDrafts()} */
    private void commitOption(OptionEntry entry) {
        markDirty();
    }

    /**
     * 【当前无调用点，保留备查】v0.2.174 之前的「改一项就立刻提交」分流逻辑。
     * <p>两阶段提交后，提交统一走 {@link #applyAllDrafts()}；本方法已无调用点。
     * <p>保留它是因为它记录了三种 {@code SaveTarget} 的分流口径（WORLD 发包 / CLIENT_HUD 写盘 /
     * CLIENT_ATMO 只提示），{@code applyAllDrafts()} 的三段提交即由此合并而来——将来若要恢复
     * 「单项提交」模式可从这里起步。
     */
    @SuppressWarnings("unused")
    private void legacyCommitOption(OptionEntry entry) {
        // 【v0.2.162 修 #312】按保存目标分流，不再用「clientOnly 就写 HUD」一刀切：
        // 氛围开关自己已经落盘，这里只提示，否则会重写 HUD 配置并弹错提示。
        switch (entry.saveTarget()) {
            case WORLD -> pushConfig();
            case CLIENT_HUD -> commitClientHud();
            case CLIENT_ATMO -> toast(tr("zombietide.settings.toast.atmo_saved"));
        }
    }

    /**
     * 【v0.2.174】右键菜单入口：原「单项恢复默认值」改为「放弃此项」。
     * <p>方法名保留是历史原因（右键命中处仍调它）；实际逻辑在 {@link #discardOption(OptionEntry)}。
     */
    private void resetOption(OptionEntry entry) {
        discardOption(entry);
    }

    /**
     * 【当前无调用点，保留备查】v0.2.174 之前的「重置本页为默认值」。
     * <p>底部按钮已从「重置本页」改为「放弃」（{@link #discardAllDrafts()}，恢复到打开页面时的状态
     * 而非默认值）——默认值语义已由「预设」页承担，因此本方法无调用点。
     * <p>它依赖的 {@link #pushConfig()} / {@link #commitClientHud()} 同样只被本方法与
     * {@link #legacyCommitOption()} 调用（那两条链都已失效）。
     */
    @SuppressWarnings("unused")
    private void resetCurrentPage() {
        boolean touchedWorld = false;
        boolean touchedHud = false;
        boolean touchedAtmo = false;
        // 【v0.2.215 修】0.2.212 起为嵌套树，递归收集（本方法为死代码保留，口径与搜索一致）
        List<SettingRow.OptionRow> opts = new ArrayList<>();
        SettingsRegistry.collectOptionRows(SettingsRegistry.visibleRowsFor(this.currentTab, canWorldConfig(), this), opts);
        for (SettingRow.OptionRow optRow : opts) {
            OptionEntry e = optRow.entry();
            e.writer().accept(this, e.defaultValue());
            switch (e.saveTarget()) {   // 【v0.2.162 修 #312】三路分别记账
                case WORLD -> touchedWorld = true;
                case CLIENT_HUD -> touchedHud = true;
                case CLIENT_ATMO -> touchedAtmo = true;
            }
        }
        if (touchedHud) commitClientHud();
        if (touchedAtmo) toast(tr("zombietide.settings.toast.atmo_saved"));
        if (touchedWorld) pushConfig();
        this.rebuildWidgets();
    }

    // ==================== SettingsHost（P1） ====================
    // 给 SettingsRegistry 里的声明式选项提供最小读写面。

    @Override
    public ZombietideConfig config() {
        return this.config;
    }

    @Override
    public void setConfig(ZombietideConfig config) {
        this.config = config;
    }

    @Override
    public ZombietideConfig.HudConfig hud() {
        return this.hudConfig;
    }

    @Override
    public void setHud(ZombietideConfig.HudConfig hud) {
        this.hudConfig = hud;
    }

    @Override
    public boolean dayGradientRed() {
        return this.dayGradientRed;
    }

    @Override
    public void setDayGradientRed(boolean value) {
        this.dayGradientRed = value;
    }

    @Override
    public boolean showDebt() {
        // 【v0.2.174】读草稿（原先直接读已落盘单例，两阶段提交下必须读草稿）
        return this.draftShowDebt;
    }

    @Override
    public void setShowDebt(boolean value) {
        // 【v0.2.174】只改草稿，点「应用/完成」才写盘
        this.draftShowDebt = value;
        markDirty();
    }

    @Override
    public boolean showAliveCount() {
        return this.draftShowAliveCount;
    }

    @Override
    public void setShowAliveCount(boolean value) {
        this.draftShowAliveCount = value;
        markDirty();
    }

    // ==================== 两阶段提交实现（v0.2.174） ====================

    @Override
    public com.enik.zombietide.config.ClientAtmosphereConfig.Draft atmo() {
        return this.atmoDraft;
    }

    @Override
    public void setAtmo(com.enik.zombietide.config.ClientAtmosphereConfig.Draft draft) {
        this.atmoDraft = draft;
        markDirty();
    }

    @Override
    public ZombietideConfig baselineConfig() {
        return this.baselineConfig;
    }

    @Override
    public ZombietideConfig.HudConfig baselineHud() {
        return this.baselineHud;
    }

    @Override
    public com.enik.zombietide.config.ClientAtmosphereConfig.Draft baselineAtmo() {
        return this.baselineAtmo;
    }

    @Override
    public boolean baselineDayGradientRed() {
        return this.baselineDayGradientRed;
    }

    @Override
    public boolean baselineShowDebt() {
        return this.baselineShowDebt;
    }

    @Override
    public boolean baselineShowAliveCount() {
        return this.baselineShowAliveCount;
    }

    /** 任何改动后调用。按钮状态由 {@link #hasChanges()} 在 render 每帧动态刷新，这里只需占位。 */
    @Override
    public void markDirty() {
        // 状态是动态比较出来的（draft vs baseline），无需额外标记
    }

    /** 【v0.2.174】是否有未应用的改动：草稿与 baseline 不一致即算（放弃后自动回到 false） */
    private boolean hasChanges() {
        if (this.baselineConfig == null) return false;   // init 尚未完成
        return !this.config.equals(this.baselineConfig)
                || !this.hudConfig.equals(this.baselineHud)
                || !this.atmoDraft.equals(this.baselineAtmo)
                || this.dayGradientRed != this.baselineDayGradientRed
                || this.draftShowDebt != this.baselineShowDebt
                || this.draftShowAliveCount != this.baselineShowAliveCount;
    }

    // ==================== 提交与放弃（v0.2.174） ====================

    /**
     * 【v0.2.174】应用：把三份草稿一次性提交。
     * <p>世界级 → 发包给服务端；HUD → 写 properties（含 3 个非 record 偏好）；氛围 → Draft.apply()。
     * 提交后 baseline 同步为当前草稿，{@link #hasChanges()} 自然回到 false。
     */
    private void applyAllDrafts() {
        if (!hasChanges()) return;
        // 世界级
        // 【v0.2.200 修 #492】只有世界级配置真变化才推服务端。原来只要 hasChanges() 就推，
        // 普通玩家仅改本机 HUD/氛围也会被服务端拒绝并弹「权限不足」。
        // ZombietideConfig 含 hud 字段，故把 hud 换成基线值再整体比较，精确排除 HUD 变化。
        boolean worldChanged = this.config != null && this.baselineConfig != null
                && !this.config.withHud(this.baselineConfig.hud()).equals(this.baselineConfig);
        if (worldChanged && this.worldLoaded && this.minecraft != null && this.minecraft.player != null) {
            this.config = this.config.withHud(ClientHudConfig.get());
            this.lastPushedConfig = this.config;
            ModMessages.sendConfigToServer(this.config);
        }
        // 本机 HUD（record + 3 个非 record 偏好）
        ClientHudConfig.setDayGradientRed(this.dayGradientRed);
        ClientHudConfig.set(this.hudConfig);
        ClientHudConfig.setShowDebt(this.draftShowDebt);
        ClientHudConfig.setShowAliveCount(this.draftShowAliveCount);
        // 本机氛围
        this.atmoDraft.apply();
        // baseline 推进到当前草稿
        this.baselineConfig = this.config;
        this.baselineHud = this.hudConfig;
        this.baselineAtmo = this.atmoDraft;
        this.baselineDayGradientRed = this.dayGradientRed;
        this.baselineShowDebt = this.draftShowDebt;
        this.baselineShowAliveCount = this.draftShowAliveCount;
        toast(tr("zombietide.settings.toast.config_saved"));
    }

    /** 【v0.2.174】放弃：草稿从 baseline 整体恢复（服务端与本地都未被污染，因为改动只在草稿里） */
    private void discardAllDrafts() {
        if (!hasChanges()) return;
        this.config = this.baselineConfig;
        this.hudConfig = this.baselineHud;
        this.atmoDraft = this.baselineAtmo;
        this.dayGradientRed = this.baselineDayGradientRed;
        this.draftShowDebt = this.baselineShowDebt;
        this.draftShowAliveCount = this.baselineShowAliveCount;
        this.rebuildWidgets();
    }

    /** 【v0.2.174】右键「放弃此项」：把该项草稿恢复到打开页面时的值 */
    private void discardOption(OptionEntry entry) {
        if (!entry.supportsDiscard()) return;
        // 【v0.2.202 修 #512】「自动居中」的 baselineReader 只能给出 0/1，走 writer(0) 会按当前屏幕
        // 重新计算居中坐标，而不是恢复打开页面时的手动 X。该项放弃时直接写回 baseline 的 zombieFaceX。
        if ("zombietide.settings.hud.item19.name".equals(entry.nameKey())) {
            this.setHud(this.hud().withZombieFaceX(this.baselineHud().zombieFaceX()));
            markDirty();
            this.rebuildWidgets();
            return;
        }
        entry.writer().accept(this, entry.baselineReader().applyAsInt(this));
        markDirty();
        this.rebuildWidgets();
    }

    /** 【v0.2.176】打开 HUD 拖拽编辑界面（由 HUD 页「调整位置」入口调用） */
    public void openHudLayout() {
        if (this.minecraft == null) return;
        // 【v0.2.202 修 #504】拖拽界面以磁盘配置为基线，不读取本页未应用的 HUD 草稿；
        // 它点「保存」只落盘自己编辑的位置字段，不替用户提交设置页的其它草稿项。
        this.minecraft.setScreen(new com.enik.zombietide.client.gui.HudLayoutScreen(this));
    }

    /** 【v0.2.202 修 #504】HUD 拖拽界面点「保存」后回传结果：
     *  只合并它编辑的「位置」字段到本页 HUD 草稿与 baseline；设置页其它未应用草稿项保持不动。 */
    public void onHudLayoutSaved(ZombietideConfig.HudConfig savedHud) {
        if (savedHud == null) return;
        this.hudConfig = this.hudConfig
                .withHudX(savedHud.hudX()).withHudY(savedHud.hudY())
                .withVillagerHordeX(savedHud.villagerHordeX())
                .withVillagerHordeY(savedHud.villagerHordeY())
                .withZombieFaceX(savedHud.zombieFaceX())
                .withZombieFaceY(savedHud.zombieFaceY());
        this.baselineHud = this.baselineHud
                .withHudX(savedHud.hudX()).withHudY(savedHud.hudY())
                .withVillagerHordeX(savedHud.villagerHordeX())
                .withVillagerHordeY(savedHud.villagerHordeY())
                .withZombieFaceX(savedHud.zombieFaceX())
                .withZombieFaceY(savedHud.zombieFaceY());
        markDirty();
    }

    /** 【v0.2.174】完成 = 应用 + 关闭 */
    private void onDone() {
        applyAllDrafts();
        onClose();
    }

    /**
     * 【当前无调用点，保留备查】只提交世界级配置（发包给服务端）并提示。
     * <p>v0.2.174 改两阶段提交后，世界级提交已并入 {@link #applyAllDrafts()}；
     * 本方法仅被 {@link #legacyCommitOption()} / {@link #resetCurrentPage()} 调用（均无调用点）。
     */
    @SuppressWarnings("unused")
    private void pushConfig() {
        if (!this.worldLoaded || this.minecraft == null || this.minecraft.player == null) return;
        // 保持存档里的 HUD 字段与本机全局配置一致（仅兼容旧数据，实际渲染以本机为准）
        this.config = this.config.withHud(ClientHudConfig.get());
        ModMessages.sendConfigToServer(this.config);
        toast(tr("zombietide.settings.toast.config_saved"));
    }

    /**
     * 【当前无调用点，保留备查】只提交本机 HUD 配置（写 properties，不发服务端）。
     * <p>v0.2.174 改两阶段提交后已并入 {@link #applyAllDrafts()}（并额外补上了原先不在这里的
     * {@code showDebt} / {@code showAliveCount} 两个非 record 偏好）；
     * 本方法仅被 {@link #legacyCommitOption()} / {@link #resetCurrentPage()} 调用（均无调用点）。
     */
    @SuppressWarnings("unused")
    private void commitClientHud() {
        ClientHudConfig.setDayGradientRed(this.dayGradientRed);
        ClientHudConfig.set(this.hudConfig);
        this.config = this.config.withHud(this.hudConfig);
        toast(tr("zombietide.settings.toast.hud_saved"));
    }

    private void toast(String msg) {
        long now = System.currentTimeMillis();
        if (now - this.lastToastMs < 800L) return;
        this.lastToastMs = now;
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.sendSystemMessage(Component.literal(msg));
        }
    }

    /** 从客户端语言文件取文字；缺键时 I18n.get 原样返回键，便于发现遗漏 */
    private static String tr(String key) {
        return I18n.get(key);
    }

    private record LabelData(String text, int x, int y) {}

    /** 【P3】一行的纵向范围 + 对应选项（tooltip、重置、改动标记都用它） */
    private record RowBounds(int y, int height, OptionEntry entry) {}

    /** 【v0.2.211】树形目录的分区节点（id 用于折叠状态定位；collapsible=false 表示无可见子项，不画三角、不响应折叠） */
    private record SectionHeader(String id, String title, int x, int y, int childCount, boolean expanded, boolean collapsible) {}
    /** 【v0.2.211】树形连接线（fill 直绘段：x1/y1 → x2/y2，1px） */
    private record TreeLine(int x1, int y1, int x2, int y2, int color) {}
    /** 【v0.2.211】分区标题命中区（内容坐标系） */
    private record SectionHeaderBox(int x1, int y1, int x2, int y2, String id) {}
}
