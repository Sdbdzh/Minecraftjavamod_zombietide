package com.enik.zombietide.client.gui.settings;

import com.enik.zombietide.client.gui.settings.OptionEntry.SaveTarget;
import com.enik.zombietide.config.ClientAtmosphereConfig;
import com.enik.zombietide.config.ZombietideConfig;
import com.enik.zombietide.config.ZombietideConfig.HudConfig;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * 设置页全部选项的**声明式定义**（按分类组织的静态表；具体项数见 {@link #rowsFor}）。
 * <p>这是 P1 重构的核心：把原来散落在屏幕类 {@code init()} 里约 460 行的命令式
 * {@code addCheckbox/addIntField} 调用，收敛成一张按分类组织的静态表。
 * <p>新增一个设置项只需要在这里加一行，不用碰任何布局/渲染代码。
 * <p><b>顺序即渲染顺序</b>，分区标题与注释也作为行参与排序，保证与旧实现 100% 一致。
 */
public final class SettingsRegistry {

    private SettingsRegistry() {
    }

    /** 默认配置实例：选项默认值直接从这里读，避免硬编码走样 */
    private static final ZombietideConfig DEF_CFG = ZombietideConfig.defaults();
    private static final HudConfig DEF_HUD = HudConfig.defaults();

    // ==================== 对外入口 ====================

    /**
     * 可见行列表 = 权限过滤 -> 条件可见过滤 -> 空分区剪枝。
     * <p>权限：{@code canWorld=false} 时整段跳过 {@link SettingRow.SectionRow#requiresOp()} 分区。
     * <p>条件：【v0.2.156】{@link SettingRow.OptionRow#visibleFor} 为 false 的行隐藏（父开关关闭）。
     * <p>渲染、搜索、侧栏项数统计、草稿基线等多处必须统一用它，否则会出现
     * 「看到 15 项但只重置了 12 项」或「搜索能搜到已隐藏的参数」。
     */
    public static List<SettingRow> visibleRowsFor(SettingsCategory category, boolean canWorld, SettingsHost host) {
        List<SettingRow> all = rowsFor(category);
        List<SettingRow> out = new java.util.ArrayList<>(all.size());
        boolean skip = false;
        for (SettingRow row : all) {
            if (row instanceof SettingRow.SectionRow s) {
                skip = s.requiresOp() && !canWorld;
                if (skip) continue;
                out.add(row);
                continue;
            }
            if (skip) continue;
            if (row instanceof SettingRow.OptionRow o && !o.visibleFor(host, canWorld)) continue;
            out.add(row);
        }
        return dropEmptySections(out);
    }

    /**
     * 第二遍：去掉「只剩标题 + 横线」的空分区（子项被条件隐藏后可能出现）。
     * <p>分区存活条件：到下一个分区标题之前至少有一个 {@link SettingRow.OptionRow}；
     * 注释行不算存活依据（HUD 顶部的说明行在第一个分区之前，不受影响）。
     */
    private static List<SettingRow> dropEmptySections(List<SettingRow> rows) {
        List<SettingRow> out = new java.util.ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof SettingRow.SectionRow) {
                boolean alive = false;
                for (int j = i + 1; j < rows.size(); j++) {
                    SettingRow next = rows.get(j);
                    if (next instanceof SettingRow.SectionRow) break;
                    if (next instanceof SettingRow.OptionRow) {
                        alive = true;
                        break;
                    }
                }
                if (!alive) continue;
            }
            out.add(rows.get(i));
        }
        return out;
    }

    /** 取某个分类的全部行（顺序即渲染顺序） */
    public static List<SettingRow> rowsFor(SettingsCategory category) {
        return switch (category) {
            case PRESET -> PRESET_ROWS;
            case PLAYER -> PLAYER_ROWS;
            case VILLAGER -> VILLAGER_ROWS;
            case SPAWN -> SPAWN_ROWS;
            case WORLD -> WORLD_ROWS;
            case WARNING -> WARNING_ROWS;
            case HUD -> HUD_ROWS;
            case ATMO -> ATMO_ROWS;
            case LOG -> LOG_ROWS;
        };
    }

    // ==================== 预设（v0.2.174） ====================

    /**
     * 难度预设：一键调整尸潮规模与压力的 5 个档位（数量 / 间隔 / 血债上限 / 全局上限）。
     * <p>{@link #ORDINARY} 与 {@code ZombietideConfig.defaults()} 完全一致，新存档默认显示「普通」。
     * <p>只改这 7 个参数，**不碰**刷新节奏（那是性能预设）与氛围/HUD。
     */
    public enum DifficultyPreset {
        EASY("zombietide.settings.preset.easy", 8, 16, 4, 8, 10, 32, 192),
        NORMAL("zombietide.settings.preset.normal", 16, 32, 8, 16, 8, 48, 320),
        ORDINARY("zombietide.settings.preset.ordinary", 32, 64, 16, 32, 7, 64, 512),
        HARD("zombietide.settings.preset.hard", 48, 96, 24, 48, 5, 96, 768),
        EXTREME("zombietide.settings.preset.extreme", 64, 128, 32, 64, 3, 128, 1024);

        public final String key;
        public final int playerMin, playerMax, villagerMin, villagerMax, intervalDays, debtCap, globalCap;

        DifficultyPreset(String key, int playerMin, int playerMax, int villagerMin, int villagerMax,
                         int intervalDays, int debtCap, int globalCap) {
            this.key = key;
            this.playerMin = playerMin;
            this.playerMax = playerMax;
            this.villagerMin = villagerMin;
            this.villagerMax = villagerMax;
            this.intervalDays = intervalDays;
            this.debtCap = debtCap;
            this.globalCap = globalCap;
        }
    }

    /**
     * 性能预设：只调刷怪节奏（批次间隔 / 每批数量 / 尝试次数），**不改变场上僵尸总数**。
     * <p>{@link #MID} 与默认值一致。与难度预设参数完全不重叠，互不干扰。
     */
    public enum PerfPreset {
        LOW("zombietide.settings.preset.perf.low", 300, 2, 1, 60),
        MID("zombietide.settings.preset.perf.mid", 200, 4, 2, 120),
        HIGH("zombietide.settings.preset.perf.high", 150, 6, 3, 160);

        public final String key;
        public final int batchTick, batchSize, villagerBatchSize, spawnAttempts;

        PerfPreset(String key, int batchTick, int batchSize, int villagerBatchSize, int spawnAttempts) {
            this.key = key;
            this.batchTick = batchTick;
            this.batchSize = batchSize;
            this.villagerBatchSize = villagerBatchSize;
            this.spawnAttempts = spawnAttempts;
        }
    }

    /** 应用难度预设到 draft（不落盘）：玩家/村民数量强制随机模式 + 上下限、间隔、血债上限、全局上限 */
    public static ZombietideConfig applyDifficulty(ZombietideConfig c, DifficultyPreset p) {
        return c.withPlayer(c.player()
                        .withCountRandom(true)
                        .withCountMin(p.playerMin)
                        .withCountMax(p.playerMax)
                        .withIntervalRandom(false)
                        .withIntervalDays(p.intervalDays))
                .withVillager(c.villager()
                        .withCountRandom(true)
                        .withCountMin(p.villagerMin)
                        .withCountMax(p.villagerMax)
                        // 【v0.2.202 修 #506】预设的「触发间隔」同时作用于玩家与村民尸潮
                        .withIntervalRandom(false)
                        .withIntervalDays(p.intervalDays))
                .withWorld(c.world()
                        .withDebtCap(p.debtCap)
                        .withGlobalCap(p.globalCap));
    }

    /** 应用性能预设到 draft（不落盘）：只改刷怪节奏，不动数量 */
    public static ZombietideConfig applyPerf(ZombietideConfig c, PerfPreset p) {
        return c.withSpawn(c.spawn()
                .withBatchTick(p.batchTick)
                .withBatchSize(p.batchSize)
                .withVillagerBatchSize(p.villagerBatchSize)
                .withSpawnAttempts(p.spawnAttempts));
    }

    /** 当前配置匹配哪个难度档；都不匹配返回 null（自定义） */
    public static DifficultyPreset currentDifficulty(ZombietideConfig c) {
        // 【v0.2.198 修 #483】必须连 applyDifficulty 会改的开关一起比：
        // applyDifficulty 会把 countRandom 置 true、intervalRandom 置 false，
        // 原先这里只比 7 个数值字段 —— 关掉随机数量/间隔后预设仍显示勾选，
        // 与《玩法说明》「手动改了其中任一项就不再显示勾选」不符。
        // 口径与同文件的 currentPerf 一致（比 applyPerf 改动的全部字段）。
        for (DifficultyPreset p : DifficultyPreset.values()) {
            if (c.player().countRandom() && !c.player().intervalRandom()
                    && c.player().countMin() == p.playerMin && c.player().countMax() == p.playerMax
                    && c.player().intervalDays() == p.intervalDays
                    && c.villager().countRandom()
                    && c.villager().countMin() == p.villagerMin && c.villager().countMax() == p.villagerMax
                    // 【v0.2.202 修 #506】村民间隔同样属于预设改动范围，必须一起校验
                    && !c.villager().intervalRandom() && c.villager().intervalDays() == p.intervalDays
                    && c.world().debtCap() == p.debtCap && c.world().globalCap() == p.globalCap) {
                return p;
            }
        }
        return null;
    }

    /** 当前配置匹配哪个性能档；都不匹配返回 null（自定义） */
    public static PerfPreset currentPerf(ZombietideConfig c) {
        for (PerfPreset p : PerfPreset.values()) {
            if (c.spawn().batchTick() == p.batchTick && c.spawn().batchSize() == p.batchSize
                    && c.spawn().villagerBatchSize() == p.villagerBatchSize
                    && c.spawn().spawnAttempts() == p.spawnAttempts) {
                return p;
            }
        }
        return null;
    }

    /** 难度档单选行：点击应用到 draft 并标 dirty；label 动态显示档位名 + 当前标记 */
    private static OptionEntry difficultyTier(DifficultyPreset p) {
        return new OptionEntry(p.key + ".name", OptionScope.WORLD, ControlType.CYCLE, 0, 0, 0,
                SaveTarget.WORLD,
                h -> 0,
                (h, v) -> { },   // writer 仅供「重置」用，已移除；单项放弃走 baselineReader（本项为 null）
                h -> (p == currentDifficulty(h.config()) ? "§a✓ " : "§7  ") + tr(p.key),
                h -> {
                    h.setConfig(applyDifficulty(h.config(), p));
                    h.markDirty();
                },
                null);            // 预设行不支持单项放弃
    }

    /** 性能档单选行 */
    private static OptionEntry perfTier(PerfPreset p) {
        return new OptionEntry(p.key + ".name", OptionScope.WORLD, ControlType.CYCLE, 0, 0, 0,
                SaveTarget.WORLD,
                h -> 0,
                (h, v) -> { },
                h -> (p == currentPerf(h.config()) ? "§a✓ " : "§7  ") + tr(p.key),
                h -> {
                    h.setConfig(applyPerf(h.config(), p));
                    h.markDirty();
                },
                null);
    }

    private static final List<SettingRow> PRESET_ROWS = List.of(
            note("zombietide.settings.preset.note"),
            section("zombietide.settings.common.text24"),
            opt(difficultyTier(DifficultyPreset.EASY)),
            opt(difficultyTier(DifficultyPreset.NORMAL)),
            opt(difficultyTier(DifficultyPreset.ORDINARY)),
            opt(difficultyTier(DifficultyPreset.HARD)),
            opt(difficultyTier(DifficultyPreset.EXTREME)),
            section("zombietide.settings.common.text25"),
            opt(perfTier(PerfPreset.LOW)),
            opt(perfTier(PerfPreset.MID)),
            opt(perfTier(PerfPreset.HIGH)),
            note("zombietide.settings.preset.hint")
    );

    // ==================== 玩家尸潮 ====================

    /** 【v0.2.156】总开关：关闭后整页参数隐藏 */
    private static final java.util.function.Predicate<SettingsHost> PLAYER_ON =
            when(ZombietideConfig::playerHordeEnabled);
    /** 随机间隔模式：显示间隔上下限 */
    private static final java.util.function.Predicate<SettingsHost> PLAYER_INTERVAL_RANDOM =
            all(PLAYER_ON, when(ZombietideConfig::playerIntervalRandom));
    /** 随机数量模式：显示数量上下限 */
    private static final java.util.function.Predicate<SettingsHost> PLAYER_COUNT_RANDOM =
            all(PLAYER_ON, when(ZombietideConfig::playerCountRandom));
    /** 固定间隔模式：「间隔天数」仅在未开随机间隔时有意义 */
    private static final java.util.function.Predicate<SettingsHost> PLAYER_FIXED_INTERVAL =
            all(PLAYER_ON, when(c -> !c.playerIntervalRandom()));
    /** 固定数量模式：「每次生成数量」仅在未开随机数量时有意义 */
    private static final java.util.function.Predicate<SettingsHost> PLAYER_FIXED_COUNT =
            all(PLAYER_ON, when(c -> !c.playerCountRandom()));

    private static final List<SettingRow> PLAYER_ROWS = List.of(
            section("zombietide.settings.common.text1"),
            opt(wBool("zombietide.settings.player.item1.name", OptionScope.PLAYER,
                    ZombietideConfig::playerHordeEnabled, ZombietideConfig::withPlayerHordeEnabled)),

            section("zombietide.settings.common.text2"),
            opt(wInt("zombietide.settings.player.item2.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalDays, ZombietideConfig::withPlayerIntervalDays),
                    PLAYER_FIXED_INTERVAL),
            opt(wBool("zombietide.settings.player.item3.name", OptionScope.PLAYER,
                    ZombietideConfig::playerIntervalRandom, ZombietideConfig::withPlayerIntervalRandom),
                    PLAYER_ON),
            opt(wInt("zombietide.settings.player.item4.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalMin, ZombietideConfig::withPlayerIntervalMin),
                    PLAYER_INTERVAL_RANDOM),
            opt(wInt("zombietide.settings.player.item5.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalMax, ZombietideConfig::withPlayerIntervalMax),
                    PLAYER_INTERVAL_RANDOM),

            section("zombietide.settings.common.text3"),
            opt(wInt("zombietide.settings.player.item6.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCount, ZombietideConfig::withPlayerCount),
                    PLAYER_FIXED_COUNT),
            opt(wBool("zombietide.settings.player.item7.name", OptionScope.PLAYER,
                    ZombietideConfig::playerCountRandom, ZombietideConfig::withPlayerCountRandom),
                    PLAYER_ON),
            opt(wInt("zombietide.settings.player.item8.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCountMin, ZombietideConfig::withPlayerCountMin),
                    PLAYER_COUNT_RANDOM),
            opt(wInt("zombietide.settings.player.item9.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCountMax, ZombietideConfig::withPlayerCountMax),
                    PLAYER_COUNT_RANDOM)
    );

    // ==================== 村民尸潮 ====================

    /** 【v0.2.156】总开关：关闭后整页参数隐藏 */
    private static final java.util.function.Predicate<SettingsHost> VILLAGER_ON =
            when(ZombietideConfig::villagerHordeEnabled);
    private static final java.util.function.Predicate<SettingsHost> VILLAGER_INTERVAL_RANDOM =
            all(VILLAGER_ON, when(ZombietideConfig::villagerIntervalRandom));
    private static final java.util.function.Predicate<SettingsHost> VILLAGER_COUNT_RANDOM =
            all(VILLAGER_ON, when(ZombietideConfig::villagerCountRandom));
    private static final java.util.function.Predicate<SettingsHost> VILLAGER_FIXED_INTERVAL =
            all(VILLAGER_ON, when(c -> !c.villagerIntervalRandom()));
    private static final java.util.function.Predicate<SettingsHost> VILLAGER_FIXED_COUNT =
            all(VILLAGER_ON, when(c -> !c.villagerCountRandom()));

    private static final List<SettingRow> VILLAGER_ROWS = List.of(
            section("zombietide.settings.common.text4"),
            opt(wBool("zombietide.settings.villager.item1.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerHordeEnabled, ZombietideConfig::withVillagerHordeEnabled)),

            section("zombietide.settings.common.text5"),
            opt(wInt("zombietide.settings.villager.item2.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalDays, ZombietideConfig::withVillagerIntervalDays),
                    VILLAGER_FIXED_INTERVAL),
            opt(wBool("zombietide.settings.villager.item3.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerIntervalRandom, ZombietideConfig::withVillagerIntervalRandom),
                    VILLAGER_ON),
            opt(wInt("zombietide.settings.villager.item4.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalMin, ZombietideConfig::withVillagerIntervalMin),
                    VILLAGER_INTERVAL_RANDOM),
            opt(wInt("zombietide.settings.villager.item5.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalMax, ZombietideConfig::withVillagerIntervalMax),
                    VILLAGER_INTERVAL_RANDOM),

            section("zombietide.settings.common.text6"),
            opt(wInt("zombietide.settings.villager.item6.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCount, ZombietideConfig::withVillagerCount),
                    VILLAGER_FIXED_COUNT),
            opt(wBool("zombietide.settings.villager.item7.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerCountRandom, ZombietideConfig::withVillagerCountRandom),
                    VILLAGER_ON),
            opt(wInt("zombietide.settings.villager.item8.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCountMin, ZombietideConfig::withVillagerCountMin),
                    VILLAGER_COUNT_RANDOM),
            opt(wInt("zombietide.settings.villager.item9.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCountMax, ZombietideConfig::withVillagerCountMax),
                    VILLAGER_COUNT_RANDOM)
    );

    // ==================== 生成性能 ====================

    private static final int MAX_RADIUS = 512;

    /** 【v0.2.210】两种尸潮都关闭时，生成性能页的共享项（分批节奏/生成范围/权重/上限）整段隐藏 */
    private static final java.util.function.Predicate<SettingsHost> ANY_HORDE_ON =
            when(c -> c.playerHordeEnabled() || c.villagerHordeEnabled());

    private static final List<SettingRow> SPAWN_ROWS = List.of(
            section("zombietide.settings.common.text7"),
            opt(wInt("zombietide.settings.spawn.item1.name", OptionScope.WORLD, 1, 2000,
                    ZombietideConfig::batchTick, ZombietideConfig::withBatchTick), ANY_HORDE_ON),
            // 【v0.2.210】父子级：玩家/村民批量大小与生成半径分别跟随各自尸潮总开关
            opt(wInt("zombietide.settings.spawn.item2.name", OptionScope.WORLD, 1, 64,
                    ZombietideConfig::batchSize, ZombietideConfig::withBatchSize), PLAYER_ON),
            opt(wInt("zombietide.settings.spawn.item3.name", OptionScope.WORLD, 1, 64,
                    ZombietideConfig::villagerBatchSize, ZombietideConfig::withVillagerBatchSize), VILLAGER_ON),

            section("zombietide.settings.common.text8"),
            opt(wInt("zombietide.settings.spawn.item4.name", OptionScope.WORLD, 1, MAX_RADIUS,
                    ZombietideConfig::playerRadius, ZombietideConfig::withPlayerRadius), PLAYER_ON),
            opt(wInt("zombietide.settings.spawn.item5.name", OptionScope.WORLD, 1, MAX_RADIUS,
                    ZombietideConfig::villagerRadius, ZombietideConfig::withVillagerRadius), VILLAGER_ON),
            opt(wInt("zombietide.settings.spawn.item6.name", OptionScope.WORLD, 1, 512,
                    ZombietideConfig::minSpawnDist, ZombietideConfig::withMinSpawnDist), ANY_HORDE_ON),
            // 【v0.2.161 修 #296】上限对齐运行期硬钳（MAX_SPAWN_ATTEMPTS=500）
            opt(wInt("zombietide.settings.spawn.item7.name", OptionScope.WORLD, 1,
                    com.enik.zombietide.horde.HordeSpawner.MAX_SPAWN_ATTEMPTS,
                    ZombietideConfig::spawnAttempts, ZombietideConfig::withSpawnAttempts), ANY_HORDE_ON),

            section("zombietide.settings.common.text9"),
            // 【v0.2.156】权重无条件服务所有尸潮落点（findSpawnPos），与「按生物群系生成」无关，
            // 因此保持常显；把群系开关挪到分区末尾，避免被误读成父开关。
            // 【v0.2.210】改为跟随 ANY_HORDE_ON：两种尸潮都关了，落点权重/群系变种也无意义
            // 权重在配置里是 0.0~1.0 的 float，界面上按 ×100 展示与编辑
            opt(wInt("zombietide.settings.spawn.item9.name", OptionScope.WORLD, 0, 100,
                    cfg -> Math.round(cfg.distanceWeight() * 100),
                    (cfg, v) -> cfg.withDistanceWeight(v / 100.0f)), ANY_HORDE_ON),
            opt(wInt("zombietide.settings.spawn.item10.name", OptionScope.WORLD, 0, 100,
                    cfg -> Math.round(cfg.darkWeight() * 100),
                    (cfg, v) -> cfg.withDarkWeight(v / 100.0f)), ANY_HORDE_ON),
            opt(wBool("zombietide.settings.spawn.item8.name", OptionScope.WORLD,
                    ZombietideConfig::spawnByBiome, ZombietideConfig::withSpawnByBiome), ANY_HORDE_ON),

            section("zombietide.settings.common.text10"),
            opt(wInt("zombietide.settings.spawn.item11.name", OptionScope.WORLD, 1, 4096,
                    ZombietideConfig::globalCap, ZombietideConfig::withGlobalCap), ANY_HORDE_ON)
    );

    // ==================== 世界规则 ====================

    private static final List<SettingRow> WORLD_ROWS = List.of(
            section("zombietide.settings.common.text11"),
            opt(wBool("zombietide.settings.world.item1.name", OptionScope.WORLD,
                    ZombietideConfig::daylightBurn, ZombietideConfig::withDaylightBurn)),
            opt(wBool("zombietide.settings.world.item2.name", OptionScope.WORLD,
                    ZombietideConfig::blockSleep, ZombietideConfig::withBlockSleep)),
            // 【v0.2.156】禁睡范围：仅在「禁止睡觉」开启且有村民尸潮时才有作用
            // （与 ZombietideServerEvents 的两级 if 完全一致）
            opt(wInt("zombietide.settings.world.item3.name", OptionScope.VILLAGER, 1, 512,
                    ZombietideConfig::villagerSleepBlockRange, ZombietideConfig::withVillagerSleepBlockRange),
                    all(when(ZombietideConfig::blockSleep), VILLAGER_ON)),

            section("zombietide.settings.common.text12"),
            // 【v0.2.210】血债只属于玩家尸潮（村民尸潮不结血债）：玩家尸潮关闭时模式与上限一起隐藏
            opt(debtModeEntry(), PLAYER_ON),
            // 【v0.2.156】「不结转」模式血债恒为 0，上限无意义
            opt(wInt("zombietide.settings.world.item5.name", OptionScope.PLAYER, 0, 1024,
                    ZombietideConfig::debtCap, ZombietideConfig::withDebtCap),
                    all(PLAYER_ON, when(c -> !"none".equals(c.debtMode())))),

            section("zombietide.settings.common.text13"),
            opt(wInt("zombietide.settings.world.item6.name", OptionScope.WORLD, 1, ZombietideConfig.MAX_DESPAWN_SECONDS,
                    ZombietideConfig::despawnSeconds, ZombietideConfig::withDespawnSeconds)),
            // 上限用 MAX_DESPAWN_SECONDS（472）而非 600：访问器会钳到 472，
            // 界面若允许 600 会出现「显示 600、实际生效 473」的不一致（修 #273）。

            section("zombietide.settings.common.text14"),
            opt(wBool("zombietide.settings.world.item7.name", OptionScope.WORLD,
                    ZombietideConfig::blockNaturalSpawn, ZombietideConfig::withBlockNaturalSpawn))
    );

    // ==================== 警告提示 ====================

    /** 【v0.2.156】警告总开关：关闭后本页其余项全部隐藏 */
    private static final java.util.function.Predicate<SettingsHost> WARNING_ON =
            when(ZombietideConfig::warningEnabled);

    private static final List<SettingRow> WARNING_ROWS = List.of(
            section("zombietide.settings.common.text15"),
            opt(wBool("zombietide.settings.warning.item1.name", OptionScope.WORLD,
                    ZombietideConfig::warningEnabled, ZombietideConfig::withWarningEnabled)),
            opt(wBool("zombietide.settings.warning.item2.name", OptionScope.WORLD,
                    ZombietideConfig::warningTitle, ZombietideConfig::withWarningTitle),
                    WARNING_ON),

            section("zombietide.settings.common.text16"),
            opt(wBool("zombietide.settings.warning.item3.name", OptionScope.WORLD,
                    ZombietideConfig::warningSound, ZombietideConfig::withWarningSound),
                    WARNING_ON),
            opt(wBool("zombietide.settings.warning.item4.name", OptionScope.WORLD,
                    ZombietideConfig::morningWarningSound, ZombietideConfig::withMorningWarningSound),
                    WARNING_ON),
            opt(wBool("zombietide.settings.warning.item5.name", OptionScope.WORLD,
                    ZombietideConfig::scatterSound, ZombietideConfig::withScatterSound),
                    WARNING_ON),
            opt(wBool("zombietide.settings.warning.item6.name", OptionScope.WORLD,
                    ZombietideConfig::hordeBgmSound, ZombietideConfig::withHordeBgmSound),
                    WARNING_ON),
            opt(wBool("zombietide.settings.warning.item8.name", OptionScope.WORLD,
                    ZombietideConfig::spawnCallSound, ZombietideConfig::withSpawnCallSound),
                    WARNING_ON),

            section("zombietide.settings.common.text17"),
            // 【v0.2.210】村民警告范围：启用警告 且 村民尸潮开启 才有意义
            opt(wInt("zombietide.settings.warning.item7.name", OptionScope.VILLAGER, 1, 512,
                    ZombietideConfig::villagerWarningRange, ZombietideConfig::withVillagerWarningRange),
                    all(WARNING_ON, VILLAGER_ON))
    );

    // ==================== HUD ====================

    /** 【v0.2.156】HUD 总开关：关闭后整页其余项隐藏 */
    private static final java.util.function.Predicate<SettingsHost> HUD_ON =
            whenHud(HudConfig::hudEnabled);
    /** HUD 开启 + 村民列表开启：村民列表相关项（含位置/缩放）才显示 */
    private static final java.util.function.Predicate<SettingsHost> HUD_LIST_ON =
            all(HUD_ON, when(ZombietideConfig::villagerListEnabled));

    // ---------- 【v0.2.189】僵尸脸相关项的联动可见性 ----------

    /** 僵尸脸总开关（复用「僵尸脸与剩余数量」项）开启时才显示其下的所有参数 */
    private static final java.util.function.Predicate<SettingsHost> ZOMBIE_FACE_ON =
            all(HUD_ON, h -> h.showAliveCount());

    /** 手动定位（{@code zombieFaceX >= 0}）时才显示 X/Y 坐标；自动居中时坐标无意义 */
    private static final java.util.function.Predicate<SettingsHost> ZOMBIE_FACE_MANUAL =
            all(ZOMBIE_FACE_ON, whenHud(h -> h.zombieFaceX() >= 0));

    /** 自动居中：写入 -1；取消时落到当前屏幕的水平居中坐标，避免跳到 0 */
    private static OptionEntry zombieAutoCenterEntry() {
        return new OptionEntry("zombietide.settings.hud.item19.name", null, ControlType.TOGGLE, 0, 0,
                1, SaveTarget.CLIENT_HUD,
                h -> h.hud().zombieFaceX() < 0 ? 1 : 0,
                (h, v) -> {
                    if (v != 0) {
                        h.setHud(h.hud().withZombieFaceX(-1));
                    } else {
                        var mc = net.minecraft.client.Minecraft.getInstance();
                        // 【v0.2.201】zombieFaceX 存的是基准画布坐标：用「屏幕 GUI 宽 ÷ k」换算回基准宽度
                        float k = mc == null ? 1.0F : com.enik.zombietide.client.ZombietideHud.adaptiveScale(mc);
                        int w = mc == null ? 320 : Math.round(mc.getWindow().getGuiScaledWidth() / k);
                        int size = Math.max(8, h.hud().zombieFaceSize());
                        h.setHud(h.hud().withZombieFaceX(Math.max(0, (w - size) / 2)));
                    }
                },
                null, null,
                h -> h.baselineHud().zombieFaceX() < 0 ? 1 : 0);
    }

    private static final List<SettingRow> HUD_ROWS = List.of(
            note("zombietide.settings.common.text18"),
            // 【v0.2.176】进入 HUD 拖拽编辑界面（点一下关设置页、进专门的拖动界面）
            // 【v0.2.210】HUD 总开关关闭时入口隐藏（HUD 都没开，拖位置无意义）
            opt(hudLayoutEntry(), HUD_ON),

            section("zombietide.settings.common.text19"),
            opt(hBool("zombietide.settings.hud.item1.name", HudConfig::hudEnabled, HudConfig::withHudEnabled)),
            opt(hBool("zombietide.settings.hud.item3.name", HudConfig::hudBold, HudConfig::withHudBold), HUD_ON),
            opt(dayGradientRedEntry(), HUD_ON),
            opt(showDebtEntry(), HUD_ON),
            opt(showAliveCountEntry(), HUD_ON),
            // 【v0.2.182】僵尸脸大小（20~80 像素）
            // 【v0.2.189】联动：仅「僵尸脸与剩余数量」开启时显示
            opt(hInt("zombietide.settings.hud.item18.name", 20, 80,
                    HudConfig::zombieFaceSize, HudConfig::withZombieFaceSize), ZOMBIE_FACE_ON),
            // 【v0.2.189】自动居中（-1）；关闭后才出现可编辑的 X/Y
            opt(zombieAutoCenterEntry(), ZOMBIE_FACE_ON),
            opt(hInt("zombietide.settings.hud.item20.name", 0, 3840,
                    HudConfig::zombieFaceX, HudConfig::withZombieFaceX), ZOMBIE_FACE_MANUAL),
            opt(hInt("zombietide.settings.hud.item21.name", 0, 2160,
                    HudConfig::zombieFaceY, HudConfig::withZombieFaceY), ZOMBIE_FACE_MANUAL),
            // 【v0.2.157】村民粗体属纯 UI 偏好：列表开启后普通玩家可自行调整
            opt(hBool("zombietide.settings.hud.item4.name", HudConfig::villagerHordeBold, HudConfig::withVillagerHordeBold),
                    HUD_LIST_ON),

            section("zombietide.settings.common.text20"),
            opt(hInt("zombietide.settings.hud.item5.name", 0, 3840, HudConfig::hudX, HudConfig::withHudX), HUD_ON),
            opt(hInt("zombietide.settings.hud.item6.name", 0, 2160, HudConfig::hudY, HudConfig::withHudY), HUD_ON),
            // 缩放是 float，界面按 ×10 展示
            opt(hInt("zombietide.settings.hud.item7.name", 1, 100,
                    hud -> Math.round(hud.hudScale() * 10),
                    (hud, v) -> hud.withHudScale(v / 10.0f)), HUD_ON),
            opt(hInt("zombietide.settings.hud.item8.name", 0, 3840, HudConfig::villagerHordeX, HudConfig::withVillagerHordeX),
                    HUD_LIST_ON),
            opt(hInt("zombietide.settings.hud.item9.name", 0, 2160, HudConfig::villagerHordeY, HudConfig::withVillagerHordeY),
                    HUD_LIST_ON),
            opt(hInt("zombietide.settings.hud.item10.name", 1, 100,
                    hud -> Math.round(hud.villagerHordeScale() * 10),
                    (hud, v) -> hud.withVillagerHordeScale(v / 10.0f)),
                    HUD_LIST_ON),

            // 【v0.2.157】「村民列表」分区：第一项即总开关（与「玩家尸潮/村民尸潮/警告提示」同构）。
            // 权限按项区分（策划定义）：
            //   - 开关「显示附近村民尸潮信息」= OP 专属（普通玩家不能开，防透视）
            //   - 「显示距离」= OP 专属（决定能看多远，属公平性参数）
            //   - 「最大显示数量」= 普通玩家可调（纯 UI 偏好：列表最多列几条）
            section("zombietide.settings.common.text21"),
            optOp(wBool("zombietide.settings.hud.item2.name", OptionScope.WORLD,
                    ZombietideConfig::villagerListEnabled, ZombietideConfig::withVillagerListEnabled),
                    HUD_ON),
            // 【v0.2.168 修 #373】上限必须等于服务端广播半径 128：服务端所有下发村民数据的路径
            // （ModMessages / HordeTimer / HordeSpawner）都固定按 128 格过滤，
            // 设到 129~512 的部分是静默无效的（设计文档 §8.1「宽广播、窄显示」）。
            optOp(hInt("zombietide.settings.hud.item11.name", 1, 128,
                    HudConfig::villagerHordeDisplayRange, HudConfig::withVillagerHordeDisplayRange),
                    HUD_LIST_ON),
            opt(hInt("zombietide.settings.hud.item12.name", 1, 200,
                    HudConfig::villagerHordeMaxEntries, HudConfig::withVillagerHordeMaxEntries),
                    HUD_LIST_ON)
    );

    // ==================== 日志（世界级，需 OP） ====================

    private static final List<SettingRow> LOG_ROWS = List.of(
            section("zombietide.settings.common.text23"),
            opt(wBool("zombietide.settings.log.item1.name", OptionScope.WORLD,
                    ZombietideConfig::logInfo, ZombietideConfig::withLogInfo)),
            opt(wBool("zombietide.settings.log.item2.name", OptionScope.WORLD,
                    ZombietideConfig::logWarn, ZombietideConfig::withLogWarn)),
            opt(wBool("zombietide.settings.log.item3.name", OptionScope.WORLD,
                    ZombietideConfig::logDebug, ZombietideConfig::withLogDebug))
    );

    // ==================== 氛围（纯客户端视觉，独立分类） ====================

    /**
     * 【v0.2.156】氛围总开关可见性谓词。
     * <p>不能用 fogEnabled() 等派生 getter——它们带总开关 AND，关闭期间子项读数为 false，
     * 重开时会被写回 false（v0.2.74 老 bug）。
     * <p>【v0.2.202 修 #508】必须读设置页**草稿** {@code host.atmo().atmosphere()}，不能读已落盘静态值：
     * 否则切换总开关后子项不会即时隐藏/恢复，要等「应用」落盘后才变。
     */
    private static final java.util.function.Predicate<SettingsHost> ATMO_ON =
            host -> host.atmo().atmosphere();

    private static final List<SettingRow> ATMO_ROWS = List.of(
            section("zombietide.settings.common.text22"),
            opt(aBool("zombietide.settings.atmo.item1.name", AtmoToggle.ATMOSPHERE)),
            opt(aBool("zombietide.settings.atmo.item2.name", AtmoToggle.FOG), ATMO_ON),
            opt(aBool("zombietide.settings.atmo.item4.name", AtmoToggle.CAMERA_SHAKE), ATMO_ON),
            opt(aBool("zombietide.settings.atmo.item5.name", AtmoToggle.FLASH), ATMO_ON),
            opt(aBool("zombietide.settings.atmo.item6.name", AtmoToggle.BORDER), ATMO_ON),
            // 【v0.2.172 阶段 3】血月开关
            opt(aBool("zombietide.settings.atmo.item8.name", AtmoToggle.BLOOD_MOON), ATMO_ON),
            // 【v0.2.172 阶段 4】氛围强度（×10 展示）
            opt(aIntensity("zombietide.settings.atmo.item7.name"), ATMO_ON)
    );

    // ==================== 世界级配置辅助 ====================

    private static OptionEntry wBool(String nameKey, OptionScope scope,
                                     Predicate<ZombietideConfig> get,
                                     BiFunction<ZombietideConfig, Boolean, ZombietideConfig> set) {
        return new OptionEntry(nameKey, scope, ControlType.TOGGLE, 0, 0,
                get.test(DEF_CFG) ? 1 : 0, SaveTarget.WORLD,
                h -> get.test(h.config()) ? 1 : 0,
                (h, v) -> h.setConfig(set.apply(h.config(), v != 0)),
                null, null,
                h -> get.test(h.baselineConfig()) ? 1 : 0);
    }

    private static OptionEntry wInt(String nameKey, OptionScope scope, int min, int max,
                                    ToIntFunction<ZombietideConfig> get,
                                    BiFunction<ZombietideConfig, Integer, ZombietideConfig> set) {
        return new OptionEntry(nameKey, scope, ControlType.INT, min, max,
                get.applyAsInt(DEF_CFG), SaveTarget.WORLD,
                h -> get.applyAsInt(h.config()),
                (h, v) -> h.setConfig(set.apply(h.config(), v)),
                null, null,
                h -> get.applyAsInt(h.baselineConfig()));
    }

    // ==================== HUD 配置辅助 ====================

    private static OptionEntry hBool(String nameKey,
                                     Predicate<HudConfig> get,
                                     BiFunction<HudConfig, Boolean, HudConfig> set) {
        return new OptionEntry(nameKey, null, ControlType.TOGGLE, 0, 0,
                get.test(DEF_HUD) ? 1 : 0, SaveTarget.CLIENT_HUD,
                h -> get.test(h.hud()) ? 1 : 0,
                (h, v) -> h.setHud(set.apply(h.hud(), v != 0)),
                null, null,
                h -> get.test(h.baselineHud()) ? 1 : 0);
    }

    private static OptionEntry hInt(String nameKey, int min, int max,
                                    ToIntFunction<HudConfig> get,
                                    BiFunction<HudConfig, Integer, HudConfig> set) {
        return new OptionEntry(nameKey, null, ControlType.INT, min, max,
                get.applyAsInt(DEF_HUD), SaveTarget.CLIENT_HUD,
                h -> get.applyAsInt(h.hud()),
                (h, v) -> h.setHud(set.apply(h.hud(), v)),
                null, null,
                h -> get.applyAsInt(h.baselineHud()));
    }

    /**
     * 【v0.2.176】「调整 HUD 位置」入口：点击关闭设置页并打开拖拽编辑界面。
     * <p>用 CYCLE 类型只是为了复用现有的扁平按钮控件（它需要 onPress 回调）；
     * 点击不改变任何配置值，所以不会让 hasChanges() 变真。
     */
    private static OptionEntry hudLayoutEntry() {
        return new OptionEntry("zombietide.settings.hud.item17.name", null, ControlType.CYCLE, 0, 0, 0,
                SaveTarget.CLIENT_HUD,
                h -> 0,
                (h, v) -> { },
                h -> tr("zombietide.settings.hud.item17.action"),
                h -> {
                    if (h instanceof net.minecraft.client.gui.screens.Screen screen
                            && screen instanceof com.enik.zombietide.client.ZombietideSettingsScreen st) {
                        st.openHudLayout();
                    }
                },
                null);
    }

    /** DAY X 渐进红：字段在屏幕/ClientHudConfig 上，不在 HudConfig record 里 */
    private static OptionEntry dayGradientRedEntry() {
        return new OptionEntry("zombietide.settings.hud.item14.name", null, ControlType.TOGGLE, 0, 0,
                1, SaveTarget.CLIENT_HUD,   // ClientHudConfig 默认开启
                h -> h.dayGradientRed() ? 1 : 0,
                (h, v) -> h.setDayGradientRed(v != 0),
                null, null,
                h -> h.baselineDayGradientRed() ? 1 : 0);
    }

    /** 【v0.2.138】DAY X 次行：血债显示开关 */
    private static OptionEntry showDebtEntry() {
        return new OptionEntry("zombietide.settings.hud.item15.name", null, ControlType.TOGGLE, 0, 0,
                1, SaveTarget.CLIENT_HUD,
                h -> h.showDebt() ? 1 : 0,
                (h, v) -> h.setShowDebt(v != 0),
                null, null,
                h -> h.baselineShowDebt() ? 1 : 0);
    }

    /** 【v0.2.138】DAY X 次行：存活僵尸数显示开关 */
    private static OptionEntry showAliveCountEntry() {
        return new OptionEntry("zombietide.settings.hud.item16.name", null, ControlType.TOGGLE, 0, 0,
                1, SaveTarget.CLIENT_HUD,
                h -> h.showAliveCount() ? 1 : 0,
                (h, v) -> h.setShowAliveCount(v != 0),
                null, null,
                h -> h.baselineShowAliveCount() ? 1 : 0);
    }

    // ==================== 氛围（纯客户端静态配置） ====================

    private enum AtmoToggle { ATMOSPHERE, FOG, CAMERA_SHAKE, FLASH, BORDER, BLOOD_MOON }

    private static OptionEntry aBool(String nameKey, AtmoToggle which) {
        // 氛围开关默认全部开启（与 ClientAtmosphereConfig 初始值一致）
        int def = 1;
        // 【v0.2.162 修 #312】氛围项自己落盘（writeAtmo 调 ClientAtmosphereConfig.set），
        // 提交时只需提示，不能走 commitClientHud（会重写 HUD 配置并弹「HUD 设置已保存」）。
        return new OptionEntry(nameKey, null, ControlType.TOGGLE, 0, 0, def, SaveTarget.CLIENT_ATMO,
                h -> readAtmo(h.atmo(), which) ? 1 : 0,
                (h, v) -> h.setAtmo(writeAtmo(h.atmo(), which, v != 0)),
                null, null,
                h -> readAtmo(h.baselineAtmo(), which) ? 1 : 0);
    }

    /**
     * 【v0.2.172 阶段 4】氛围强度滑块（界面按 ×10 展示：5~15 对应 0.5~1.5）。
     * <p>与 aBool 一样直接读写 {@code ClientAtmosphereConfig}，不经过 SettingsHost。
     */
    private static OptionEntry aIntensity(String nameKey) {
        return new OptionEntry(nameKey, null, ControlType.INT, 5, 15, 10, SaveTarget.CLIENT_ATMO,
                h -> Math.round(h.atmo().intensity() * 10),
                (h, v) -> h.setAtmo(h.atmo().withIntensity(v / 10.0F)),
                null, null,
                h -> Math.round(h.baselineAtmo().intensity() * 10));
    }

    /** 【v0.2.174】读**草稿**（不再是已落盘单例）：两阶段提交下改动不能立刻落盘，否则「放弃」撤销不了 */
    private static boolean readAtmo(com.enik.zombietide.config.ClientAtmosphereConfig.Draft d,
                                    AtmoToggle which) {
        return switch (which) {
            case ATMOSPHERE -> d.atmosphere();
            case FOG -> d.fog();
            case CAMERA_SHAKE -> d.shake();
            case FLASH -> d.flash();
            case BORDER -> d.border();
            case BLOOD_MOON -> d.bloodMoon();
        };
    }

    /** 【v0.2.174】返回改完后的**草稿**（不落盘）：应用/完成时由 {@code Draft.apply()} 一次性写盘 */
    private static com.enik.zombietide.config.ClientAtmosphereConfig.Draft writeAtmo(
            com.enik.zombietide.config.ClientAtmosphereConfig.Draft d, AtmoToggle which, boolean value) {
        return switch (which) {
            case ATMOSPHERE -> d.withAtmosphere(value);
            case FOG -> d.withFog(value);
            case CAMERA_SHAKE -> d.withShake(value);
            case FLASH -> d.withFlash(value);
            case BORDER -> d.withBorder(value);
            case BLOOD_MOON -> d.withBloodMoon(value);
        };
    }

    // ==================== 血债模式（CYCLE） ====================

    private static OptionEntry debtModeEntry() {
        // 【v0.2.198 修 #479】reader / baselineReader / writer 三者必须同口径（都用 debtModeIndex）：
        // 原先 reader 恒 0、baselineReader 返回 0/1、writer 忽略入参写死 cumulative ——
        // ① 右键「放弃此项」喂 baselineReader 的值给 writer，writer 不看入参 → 固定回到累积制；
        // ② 橙点判定 reader != baselineReader：baseline=cumulative 时恒亮，其余恒不亮。
        return new OptionEntry("zombietide.settings.world.item4.name", OptionScope.PLAYER,
                ControlType.CYCLE, 0, 0, 0, SaveTarget.WORLD,
                h -> debtModeIndex(h.config().debtMode()),
                // writer 供「放弃此项」用：按 baselineReader 给的序号写回对应模式
                (h, v) -> h.setConfig(h.config().withDebtMode(debtModeByIndex(v))),
                h -> tr("zombietide.settings.debt.prefix") + debtModeLabel(h.config().debtMode()),
                h -> h.setConfig(h.config().withDebtMode(nextDebtMode(h.config().debtMode()))),
                h -> debtModeIndex(h.baselineConfig().debtMode()));
    }

    /**
     * 血债模式 → 序号。顺序与 {@link #nextDebtMode} 的循环一致：cumulative → last_only → none。
     * <p>【v0.2.198 修 #479】reader / baselineReader / writer 共用此映射，保证三者同口径。
     */
    private static int debtModeIndex(String mode) {
        return switch (mode == null ? "" : mode) {
            case "last_only" -> 1;
            case "none" -> 2;
            default -> 0;
        };
    }

    /** 序号 → 血债模式（{@link #debtModeIndex} 的逆映射）。 */
    private static String debtModeByIndex(int idx) {
        return switch (idx) {
            case 1 -> "last_only";
            case 2 -> "none";
            default -> "cumulative";
        };
    }

    /** 血债模式的中文显示名 */
    public static String debtModeLabel(String mode) {
        return switch (mode == null ? "" : mode) {
            case "last_only" -> tr("zombietide.settings.debt.last_only");
            case "none" -> tr("zombietide.settings.debt.none");
            default -> tr("zombietide.settings.debt.cumulative");
        };
    }

    /** 循环顺序：cumulative → last_only → none → cumulative */
    public static String nextDebtMode(String mode) {
        return switch (mode == null ? "" : mode) {
            case "cumulative" -> "last_only";
            case "last_only" -> "none";
            default -> "cumulative";
        };
    }

    // ==================== 行构造辅助 ====================

    // ==================== 可见性谓词（v0.2.156） ====================

    /** 恒显：opt(entry) 的默认条件，保证「新增一项只写一行」 */
    private static final java.util.function.Predicate<SettingsHost> ALWAYS = host -> true;

    /** 存档级布尔门控 */
    private static java.util.function.Predicate<SettingsHost> when(
            java.util.function.Predicate<ZombietideConfig> gate) {
        return host -> gate.test(host.config());
    }

    /** 本机 HUD 布尔门控 */
    private static java.util.function.Predicate<SettingsHost> whenHud(
            java.util.function.Predicate<HudConfig> gate) {
        return host -> gate.test(host.hud());
    }

    /** 多条件与 */
    @SafeVarargs
    private static java.util.function.Predicate<SettingsHost> all(
            java.util.function.Predicate<SettingsHost>... parts) {
        return host -> {
            for (java.util.function.Predicate<SettingsHost> p : parts) {
                if (!p.test(host)) return false;
            }
            return true;
        };
    }

    private static SettingRow section(String titleKey) {
        return new SettingRow.SectionRow(titleKey, false);
    }

    /**
     * 【v0.2.155】仅 OP 可见的分区：普通玩家整段（标题 + 后续项）都不渲染。
     * <p>【当前无调用点，保留备查】v0.2.157 起村民列表分区改为普通 {@code section} + 行级 {@code optOp}
     * （因为「最大显示数量」等项普通玩家要能看到）。将来若有整段都要 OP 专属的分区，直接用本工厂。
     */
    @SuppressWarnings("unused")
    private static SettingRow sectionOp(String titleKey) {
        return new SettingRow.SectionRow(titleKey, true);
    }

    private static SettingRow note(String textKey) {
        return new SettingRow.NoteRow(textKey);
    }

    private static SettingRow opt(OptionEntry entry) {
        return new SettingRow.OptionRow(entry, ALWAYS, false);
    }

    /** 【v0.2.156】条件可见：visibleWhen 为 false 时该行从列表消失 */
    private static SettingRow opt(OptionEntry entry,
                                  java.util.function.Predicate<SettingsHost> visibleWhen) {
        return new SettingRow.OptionRow(entry, visibleWhen, false);
    }

    /**
     * 【v0.2.157】OP 专属行：普通玩家无条件看不到，与 visibleWhen 是「与」关系。
     * <p>用于混在本机页里的世界级/管理级配置（如 HUD 页的村民列表整组）——
     * 普通玩家既不该开启，也不该调参数，无论 OP 是否已开启该功能。
     */
    private static SettingRow optOp(OptionEntry entry,
                                    java.util.function.Predicate<SettingsHost> visibleWhen) {
        return new SettingRow.OptionRow(entry, visibleWhen, true);
    }

    private static String tr(String key) {
        return I18n.get(key);
    }
}
