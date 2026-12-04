package com.enik.zombietide.client.gui.settings;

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
     * 【v0.2.155】按权限过滤后的行列表：{@code canWorld=false} 时整段跳过
     * {@link SettingRow.SectionRow#requiresOp()} 为 true 的分区（标题及其后所有项，
     * 直到下一个分区标题）。
     * <p>渲染、侧栏项数统计、重置本页三处必须统一用它，否则会出现「看到 15 项但只重置了 12 项」。
     */
    public static List<SettingRow> visibleRowsFor(SettingsCategory category, boolean canWorld) {
        List<SettingRow> all = rowsFor(category);
        if (canWorld) return all;
        java.util.List<SettingRow> out = new java.util.ArrayList<>(all.size());
        boolean skip = false;
        for (SettingRow row : all) {
            if (row instanceof SettingRow.SectionRow s) {
                skip = s.requiresOp();
                if (skip) continue;
            }
            if (!skip) out.add(row);
        }
        return out;
    }

    /** 取某个分类的全部行（顺序即渲染顺序） */
    public static List<SettingRow> rowsFor(SettingsCategory category) {
        return switch (category) {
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

    // ==================== 玩家尸潮 ====================

    private static final List<SettingRow> PLAYER_ROWS = List.of(
            section("zombietide.settings.common.text1"),
            opt(wBool("zombietide.settings.player.item1.name", OptionScope.PLAYER,
                    ZombietideConfig::playerHordeEnabled, ZombietideConfig::withPlayerHordeEnabled)),

            section("zombietide.settings.common.text2"),
            opt(wInt("zombietide.settings.player.item2.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalDays, ZombietideConfig::withPlayerIntervalDays)),
            opt(wBool("zombietide.settings.player.item3.name", OptionScope.PLAYER,
                    ZombietideConfig::playerIntervalRandom, ZombietideConfig::withPlayerIntervalRandom)),
            opt(wInt("zombietide.settings.player.item4.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalMin, ZombietideConfig::withPlayerIntervalMin)),
            opt(wInt("zombietide.settings.player.item5.name", OptionScope.PLAYER, 1, 100,
                    ZombietideConfig::playerIntervalMax, ZombietideConfig::withPlayerIntervalMax)),

            section("zombietide.settings.common.text3"),
            opt(wInt("zombietide.settings.player.item6.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCount, ZombietideConfig::withPlayerCount)),
            opt(wBool("zombietide.settings.player.item7.name", OptionScope.PLAYER,
                    ZombietideConfig::playerCountRandom, ZombietideConfig::withPlayerCountRandom)),
            opt(wInt("zombietide.settings.player.item8.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCountMin, ZombietideConfig::withPlayerCountMin)),
            opt(wInt("zombietide.settings.player.item9.name", OptionScope.PLAYER, 1, 1024,
                    ZombietideConfig::playerCountMax, ZombietideConfig::withPlayerCountMax))
    );

    // ==================== 村民尸潮 ====================

    private static final List<SettingRow> VILLAGER_ROWS = List.of(
            section("zombietide.settings.common.text4"),
            opt(wBool("zombietide.settings.villager.item1.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerHordeEnabled, ZombietideConfig::withVillagerHordeEnabled)),

            section("zombietide.settings.common.text5"),
            opt(wInt("zombietide.settings.villager.item2.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalDays, ZombietideConfig::withVillagerIntervalDays)),
            opt(wBool("zombietide.settings.villager.item3.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerIntervalRandom, ZombietideConfig::withVillagerIntervalRandom)),
            opt(wInt("zombietide.settings.villager.item4.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalMin, ZombietideConfig::withVillagerIntervalMin)),
            opt(wInt("zombietide.settings.villager.item5.name", OptionScope.VILLAGER, 1, 100,
                    ZombietideConfig::villagerIntervalMax, ZombietideConfig::withVillagerIntervalMax)),

            section("zombietide.settings.common.text6"),
            opt(wInt("zombietide.settings.villager.item6.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCount, ZombietideConfig::withVillagerCount)),
            opt(wBool("zombietide.settings.villager.item7.name", OptionScope.VILLAGER,
                    ZombietideConfig::villagerCountRandom, ZombietideConfig::withVillagerCountRandom)),
            opt(wInt("zombietide.settings.villager.item8.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCountMin, ZombietideConfig::withVillagerCountMin)),
            opt(wInt("zombietide.settings.villager.item9.name", OptionScope.VILLAGER, 1, 1024,
                    ZombietideConfig::villagerCountMax, ZombietideConfig::withVillagerCountMax))
    );

    // ==================== 生成性能 ====================

    private static final int MAX_RADIUS = 512;

    private static final List<SettingRow> SPAWN_ROWS = List.of(
            section("zombietide.settings.common.text7"),
            opt(wInt("zombietide.settings.spawn.item1.name", OptionScope.WORLD, 1, 2000,
                    ZombietideConfig::batchTick, ZombietideConfig::withBatchTick)),
            opt(wInt("zombietide.settings.spawn.item2.name", OptionScope.WORLD, 1, 64,
                    ZombietideConfig::batchSize, ZombietideConfig::withBatchSize)),
            opt(wInt("zombietide.settings.spawn.item3.name", OptionScope.WORLD, 1, 64,
                    ZombietideConfig::villagerBatchSize, ZombietideConfig::withVillagerBatchSize)),

            section("zombietide.settings.common.text8"),
            opt(wInt("zombietide.settings.spawn.item4.name", OptionScope.WORLD, 1, MAX_RADIUS,
                    ZombietideConfig::playerRadius, ZombietideConfig::withPlayerRadius)),
            opt(wInt("zombietide.settings.spawn.item5.name", OptionScope.WORLD, 1, MAX_RADIUS,
                    ZombietideConfig::villagerRadius, ZombietideConfig::withVillagerRadius)),
            opt(wInt("zombietide.settings.spawn.item6.name", OptionScope.WORLD, 1, 512,
                    ZombietideConfig::minSpawnDist, ZombietideConfig::withMinSpawnDist)),
            opt(wInt("zombietide.settings.spawn.item7.name", OptionScope.WORLD, 1, 1000,
                    ZombietideConfig::spawnAttempts, ZombietideConfig::withSpawnAttempts)),

            section("zombietide.settings.common.text9"),
            opt(wBool("zombietide.settings.spawn.item12.name", OptionScope.WORLD,
                    ZombietideConfig::screamerEnabled, ZombietideConfig::withScreamerEnabled)),
            opt(wInt("zombietide.settings.spawn.item13.name", OptionScope.WORLD, 10, 600,
                    ZombietideConfig::screamerCooldownMin, ZombietideConfig::withScreamerCooldownMin)),
            opt(wInt("zombietide.settings.spawn.item14.name", OptionScope.WORLD, 10, 600,
                    ZombietideConfig::screamerCooldownMax, ZombietideConfig::withScreamerCooldownMax)),
            opt(wBool("zombietide.settings.spawn.item8.name", OptionScope.WORLD,
                    ZombietideConfig::spawnByBiome, ZombietideConfig::withSpawnByBiome)),
            // 权重在配置里是 0.0~1.0 的 float，界面上按 ×100 展示与编辑
            opt(wInt("zombietide.settings.spawn.item9.name", OptionScope.WORLD, 0, 100,
                    cfg -> Math.round(cfg.distanceWeight() * 100),
                    (cfg, v) -> cfg.withDistanceWeight(v / 100.0f))),
            opt(wInt("zombietide.settings.spawn.item10.name", OptionScope.WORLD, 0, 100,
                    cfg -> Math.round(cfg.darkWeight() * 100),
                    (cfg, v) -> cfg.withDarkWeight(v / 100.0f))),

            section("zombietide.settings.common.text10"),
            opt(wInt("zombietide.settings.spawn.item11.name", OptionScope.WORLD, 1, 4096,
                    ZombietideConfig::globalCap, ZombietideConfig::withGlobalCap))
    );

    // ==================== 世界规则 ====================

    private static final List<SettingRow> WORLD_ROWS = List.of(
            section("zombietide.settings.common.text11"),
            opt(wBool("zombietide.settings.world.item1.name", OptionScope.WORLD,
                    ZombietideConfig::daylightBurn, ZombietideConfig::withDaylightBurn)),
            opt(wBool("zombietide.settings.world.item2.name", OptionScope.WORLD,
                    ZombietideConfig::blockSleep, ZombietideConfig::withBlockSleep)),
            opt(wInt("zombietide.settings.world.item3.name", OptionScope.VILLAGER, 1, 512,
                    ZombietideConfig::villagerSleepBlockRange, ZombietideConfig::withVillagerSleepBlockRange)),

            section("zombietide.settings.common.text12"),
            opt(debtModeEntry()),
            opt(wInt("zombietide.settings.world.item5.name", OptionScope.PLAYER, 0, 1024,
                    ZombietideConfig::debtCap, ZombietideConfig::withDebtCap)),

            section("zombietide.settings.common.text13"),
            opt(wInt("zombietide.settings.world.item6.name", OptionScope.WORLD, 1, ZombietideConfig.MAX_DESPAWN_SECONDS,
                    ZombietideConfig::despawnSeconds, ZombietideConfig::withDespawnSeconds)),
            // 上限用 MAX_DESPAWN_SECONDS（473）而非 600：访问器会钳到 473，
            // 界面若允许 600 会出现「显示 600、实际生效 473」的不一致（修 #273）。

            section("zombietide.settings.common.text14"),
            opt(wBool("zombietide.settings.world.item7.name", OptionScope.WORLD,
                    ZombietideConfig::blockNaturalSpawn, ZombietideConfig::withBlockNaturalSpawn))
    );

    // ==================== 警告提示 ====================

    private static final List<SettingRow> WARNING_ROWS = List.of(
            section("zombietide.settings.common.text15"),
            opt(wBool("zombietide.settings.warning.item1.name", OptionScope.WORLD,
                    ZombietideConfig::warningEnabled, ZombietideConfig::withWarningEnabled)),
            opt(wBool("zombietide.settings.warning.item2.name", OptionScope.WORLD,
                    ZombietideConfig::warningTitle, ZombietideConfig::withWarningTitle)),

            section("zombietide.settings.common.text16"),
            opt(wBool("zombietide.settings.warning.item3.name", OptionScope.WORLD,
                    ZombietideConfig::warningSound, ZombietideConfig::withWarningSound)),
            opt(wBool("zombietide.settings.warning.item4.name", OptionScope.WORLD,
                    ZombietideConfig::morningWarningSound, ZombietideConfig::withMorningWarningSound)),
            opt(wBool("zombietide.settings.warning.item5.name", OptionScope.WORLD,
                    ZombietideConfig::scatterSound, ZombietideConfig::withScatterSound)),
            opt(wBool("zombietide.settings.warning.item6.name", OptionScope.WORLD,
                    ZombietideConfig::hordeBgmSound, ZombietideConfig::withHordeBgmSound)),
            opt(wBool("zombietide.settings.warning.item8.name", OptionScope.WORLD,
                    ZombietideConfig::spawnCallSound, ZombietideConfig::withSpawnCallSound)),

            section("zombietide.settings.common.text17"),
            opt(wInt("zombietide.settings.warning.item7.name", OptionScope.VILLAGER, 1, 512,
                    ZombietideConfig::villagerWarningRange, ZombietideConfig::withVillagerWarningRange))
    );

    // ==================== HUD ====================

    private static final List<SettingRow> HUD_ROWS = List.of(
            note("zombietide.settings.common.text18"),

            section("zombietide.settings.common.text19"),
            opt(hBool("zombietide.settings.hud.item1.name", HudConfig::hudEnabled, HudConfig::withHudEnabled)),
            // 【v0.2.144】「显示附近村民尸潮信息」已迁移到「村民尸潮」分类，改为世界级 OP 开关
            opt(hBool("zombietide.settings.hud.item3.name", HudConfig::hudBold, HudConfig::withHudBold)),
            opt(dayGradientRedEntry()),
            opt(showDebtEntry()),
            opt(showAliveCountEntry()),
            opt(hBool("zombietide.settings.hud.item4.name", HudConfig::villagerHordeBold, HudConfig::withVillagerHordeBold)),

            section("zombietide.settings.common.text20"),
            opt(hInt("zombietide.settings.hud.item5.name", 0, 3840, HudConfig::hudX, HudConfig::withHudX)),
            opt(hInt("zombietide.settings.hud.item6.name", 0, 2160, HudConfig::hudY, HudConfig::withHudY)),
            // 缩放是 float，界面按 ×10 展示
            opt(hInt("zombietide.settings.hud.item7.name", 1, 100,
                    hud -> Math.round(hud.hudScale() * 10),
                    (hud, v) -> hud.withHudScale(v / 10.0f))),
            opt(hInt("zombietide.settings.hud.item8.name", 0, 3840, HudConfig::villagerHordeX, HudConfig::withVillagerHordeX)),
            opt(hInt("zombietide.settings.hud.item9.name", 0, 2160, HudConfig::villagerHordeY, HudConfig::withVillagerHordeY)),
            opt(hInt("zombietide.settings.hud.item10.name", 1, 100,
                    hud -> Math.round(hud.villagerHordeScale() * 10),
                    (hud, v) -> hud.withVillagerHordeScale(v / 10.0f))),

            // 【v0.2.155】「村民列表」分区：第一项即总开关（与「玩家尸潮/村民尸潮/警告提示」同构），
            // 后面才是列表参数。整段仅 OP 可见——普通玩家既改不了，也不该看到列表入口（等同透视）。
            sectionOp("zombietide.settings.common.text21"),
            opt(wBool("zombietide.settings.hud.item2.name", OptionScope.WORLD,
                    ZombietideConfig::villagerListEnabled, ZombietideConfig::withVillagerListEnabled)),
            opt(hInt("zombietide.settings.hud.item11.name", 1, 512,
                    HudConfig::villagerHordeDisplayRange, HudConfig::withVillagerHordeDisplayRange)),
            opt(hInt("zombietide.settings.hud.item12.name", 1, 200,
                    HudConfig::villagerHordeMaxEntries, HudConfig::withVillagerHordeMaxEntries))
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

    private static final List<SettingRow> ATMO_ROWS = List.of(
            section("zombietide.settings.common.text22"),
            opt(aBool("zombietide.settings.atmo.item1.name", AtmoToggle.ATMOSPHERE)),
            opt(aBool("zombietide.settings.atmo.item2.name", AtmoToggle.FOG)),
            opt(aBool("zombietide.settings.atmo.item4.name", AtmoToggle.CAMERA_SHAKE)),
            opt(aBool("zombietide.settings.atmo.item5.name", AtmoToggle.FLASH)),
            opt(aBool("zombietide.settings.atmo.item6.name", AtmoToggle.BORDER))
    );

    // ==================== 世界级配置辅助 ====================

    private static OptionEntry wBool(String nameKey, OptionScope scope,
                                     Predicate<ZombietideConfig> get,
                                     BiFunction<ZombietideConfig, Boolean, ZombietideConfig> set) {
        return new OptionEntry(nameKey, scope, ControlType.TOGGLE, 0, 0,
                get.test(DEF_CFG) ? 1 : 0, false,
                h -> get.test(h.config()) ? 1 : 0,
                (h, v) -> h.setConfig(set.apply(h.config(), v != 0)),
                null, null);
    }

    private static OptionEntry wInt(String nameKey, OptionScope scope, int min, int max,
                                    ToIntFunction<ZombietideConfig> get,
                                    BiFunction<ZombietideConfig, Integer, ZombietideConfig> set) {
        return new OptionEntry(nameKey, scope, ControlType.INT, min, max,
                get.applyAsInt(DEF_CFG), false,
                h -> get.applyAsInt(h.config()),
                (h, v) -> h.setConfig(set.apply(h.config(), v)),
                null, null);
    }

    // ==================== HUD 配置辅助 ====================

    private static OptionEntry hBool(String nameKey,
                                     Predicate<HudConfig> get,
                                     BiFunction<HudConfig, Boolean, HudConfig> set) {
        return new OptionEntry(nameKey, null, ControlType.TOGGLE, 0, 0,
                get.test(DEF_HUD) ? 1 : 0, true,
                h -> get.test(h.hud()) ? 1 : 0,
                (h, v) -> h.setHud(set.apply(h.hud(), v != 0)),
                null, null);
    }

    private static OptionEntry hInt(String nameKey, int min, int max,
                                    ToIntFunction<HudConfig> get,
                                    BiFunction<HudConfig, Integer, HudConfig> set) {
        return new OptionEntry(nameKey, null, ControlType.INT, min, max,
                get.applyAsInt(DEF_HUD), true,
                h -> get.applyAsInt(h.hud()),
                (h, v) -> h.setHud(set.apply(h.hud(), v)),
                null, null);
    }

    /** DAY X 渐进红：字段在屏幕/ClientHudConfig 上，不在 HudConfig record 里 */
    private static OptionEntry dayGradientRedEntry() {
        return new OptionEntry("zombietide.settings.hud.item14.name", null, ControlType.TOGGLE, 0, 0,
                1, true,   // ClientHudConfig 默认开启
                h -> h.dayGradientRed() ? 1 : 0,
                (h, v) -> h.setDayGradientRed(v != 0),
                null, null);
    }

    /** 【v0.2.138】DAY X 次行：血债显示开关 */
    private static OptionEntry showDebtEntry() {
        return new OptionEntry("zombietide.settings.hud.item15.name", null, ControlType.TOGGLE, 0, 0,
                1, true,
                h -> h.showDebt() ? 1 : 0,
                (h, v) -> h.setShowDebt(v != 0),
                null, null);
    }

    /** 【v0.2.138】DAY X 次行：存活僵尸数显示开关 */
    private static OptionEntry showAliveCountEntry() {
        return new OptionEntry("zombietide.settings.hud.item16.name", null, ControlType.TOGGLE, 0, 0,
                1, true,
                h -> h.showAliveCount() ? 1 : 0,
                (h, v) -> h.setShowAliveCount(v != 0),
                null, null);
    }

    // ==================== 氛围（纯客户端静态配置） ====================

    private enum AtmoToggle { ATMOSPHERE, FOG, CAMERA_SHAKE, FLASH, BORDER }

    private static OptionEntry aBool(String nameKey, AtmoToggle which) {
        // 除镜头下沉默认关闭外，其余氛围开关默认开启（与 ClientAtmosphereConfig 初始值一致）
        int def = which == AtmoToggle.CAMERA_SHAKE ? 0 : 1;
        return new OptionEntry(nameKey, null, ControlType.TOGGLE, 0, 0, def, true,
                h -> readAtmo(which) ? 1 : 0,
                (h, v) -> writeAtmo(which, v != 0),
                null, null);
    }

    private static boolean readAtmo(AtmoToggle which) {
        return switch (which) {
            case ATMOSPHERE -> ClientAtmosphereConfig.atmosphereEnabled();
            case FOG -> ClientAtmosphereConfig.rawFogEnabled();
            case CAMERA_SHAKE -> ClientAtmosphereConfig.rawCameraShakeEnabled();
            case FLASH -> ClientAtmosphereConfig.rawFlashEnabled();
            case BORDER -> ClientAtmosphereConfig.rawBorderEnabled();
        };
    }

    /** 5 个开关共用一次 {@code set()}，改动某一项时其余项必须传原始值，避免被总开关 AND 清空。 */
    private static void writeAtmo(AtmoToggle which, boolean value) {
        boolean atmo = which == AtmoToggle.ATMOSPHERE ? value : ClientAtmosphereConfig.atmosphereEnabled();
        boolean fog = which == AtmoToggle.FOG ? value : ClientAtmosphereConfig.rawFogEnabled();
        boolean shake = which == AtmoToggle.CAMERA_SHAKE ? value : ClientAtmosphereConfig.rawCameraShakeEnabled();
        boolean flash = which == AtmoToggle.FLASH ? value : ClientAtmosphereConfig.rawFlashEnabled();
        boolean border = which == AtmoToggle.BORDER ? value : ClientAtmosphereConfig.rawBorderEnabled();
        ClientAtmosphereConfig.set(atmo, fog, shake, flash, border);
    }

    // ==================== 血债模式（CYCLE） ====================

    private static OptionEntry debtModeEntry() {
        return new OptionEntry("zombietide.settings.world.item4.name", OptionScope.PLAYER,
                ControlType.CYCLE, 0, 0, 0, false,
                h -> 0,
                // writer 只用于「重置」：血债模式默认 cumulative（值由 cycleAction 推进）
                (h, v) -> h.setConfig(h.config().withDebtMode("cumulative")),
                h -> tr("zombietide.settings.debt.prefix") + debtModeLabel(h.config().debtMode()),
                h -> h.setConfig(h.config().withDebtMode(nextDebtMode(h.config().debtMode()))));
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

    private static SettingRow section(String titleKey) {
        return new SettingRow.SectionRow(titleKey, false);
    }

    /** 【v0.2.155】仅 OP 可见的分区：普通玩家整段（标题 + 后续项）都不渲染 */
    private static SettingRow sectionOp(String titleKey) {
        return new SettingRow.SectionRow(titleKey, true);
    }

    private static SettingRow note(String textKey) {
        return new SettingRow.NoteRow(textKey);
    }

    private static SettingRow opt(OptionEntry entry) {
        return new SettingRow.OptionRow(entry);
    }

    private static String tr(String key) {
        return I18n.get(key);
    }
}
