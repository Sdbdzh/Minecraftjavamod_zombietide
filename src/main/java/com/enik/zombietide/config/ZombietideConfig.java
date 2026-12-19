package com.enik.zombietide.config;

import com.enik.zombietide.EnikZombietide;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * 存档独立配置（Level Data / SavedData）。
 * 所有数值参数按存档独立保存，不同存档可以配置不同参数。
 */
public record ZombietideConfig(
        PlayerHordeConfig player,
        VillagerHordeConfig villager,
        SpawnConfig spawn,
        WorldConfig world,
        WarningConfig warning,
        HudConfig hud
) {
    public static final Codec<ZombietideConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            PlayerHordeConfig.CODEC.fieldOf("player").forGetter(ZombietideConfig::player),
            VillagerHordeConfig.CODEC.fieldOf("villager").forGetter(ZombietideConfig::villager),
            SpawnConfig.CODEC.fieldOf("spawn").forGetter(ZombietideConfig::spawn),
            WorldConfig.CODEC.fieldOf("world").forGetter(ZombietideConfig::world),
            WarningConfig.CODEC.fieldOf("warning").forGetter(ZombietideConfig::warning),
            HudConfig.CODEC.fieldOf("hud").forGetter(ZombietideConfig::hud)
    ).apply(instance, ZombietideConfig::new));

    /**
     * 默认配置 —— 与 2026-11-14 实机调参（存档「新的世界」）完全一致。
     * <p>仅影响**新存档**与缺失配置的读档；已有存档不会被覆盖。
     */
    public static ZombietideConfig defaults() {
        return new ZombietideConfig(
                PlayerHordeConfig.defaults(),
                VillagerHordeConfig.defaults(),
                SpawnConfig.defaults(),
                WorldConfig.defaults(),
                WarningConfig.defaults(),
                HudConfig.defaults()
        );
    }

    // ========== 子 record 定义 ==========

    public record PlayerHordeConfig(
            boolean hordeEnabled,
            int intervalDays,
            boolean intervalRandom,
            int intervalMin,
            int intervalMax,
            int count,
            boolean countRandom,
            int countMin,
            int countMax
    ) {
        public static final Codec<PlayerHordeConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("hordeEnabled").forGetter(PlayerHordeConfig::hordeEnabled),
                Codec.INT.fieldOf("intervalDays").forGetter(PlayerHordeConfig::intervalDays),
                Codec.BOOL.fieldOf("intervalRandom").forGetter(PlayerHordeConfig::intervalRandom),
                Codec.INT.fieldOf("intervalMin").forGetter(PlayerHordeConfig::intervalMin),
                Codec.INT.fieldOf("intervalMax").forGetter(PlayerHordeConfig::intervalMax),
                Codec.INT.fieldOf("count").forGetter(PlayerHordeConfig::count),
                Codec.BOOL.fieldOf("countRandom").forGetter(PlayerHordeConfig::countRandom),
                Codec.INT.fieldOf("countMin").forGetter(PlayerHordeConfig::countMin),
                Codec.INT.fieldOf("countMax").forGetter(PlayerHordeConfig::countMax)
        ).apply(instance, PlayerHordeConfig::new));

        public static PlayerHordeConfig defaults() {
            return new PlayerHordeConfig(true, 7, false, 5, 9, 20, true, 32, 64);
        }

        public PlayerHordeConfig withHordeEnabled(boolean v) { return new PlayerHordeConfig(v, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public PlayerHordeConfig withIntervalDays(int v) { return new PlayerHordeConfig(hordeEnabled, v, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public PlayerHordeConfig withIntervalRandom(boolean v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, v, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public PlayerHordeConfig withIntervalMin(int v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, v, intervalMax, count, countRandom, countMin, countMax); }
        public PlayerHordeConfig withIntervalMax(int v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, v, count, countRandom, countMin, countMax); }
        public PlayerHordeConfig withCount(int v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, v, countRandom, countMin, countMax); }
        public PlayerHordeConfig withCountRandom(boolean v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, v, countMin, countMax); }
        public PlayerHordeConfig withCountMin(int v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, v, countMax); }
        public PlayerHordeConfig withCountMax(int v) { return new PlayerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, v); }
    }

    public record VillagerHordeConfig(
            boolean hordeEnabled,
            int intervalDays,
            boolean intervalRandom,
            int intervalMin,
            int intervalMax,
            int count,
            boolean countRandom,
            int countMin,
            int countMax
    ) {
        public static final Codec<VillagerHordeConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("hordeEnabled").forGetter(VillagerHordeConfig::hordeEnabled),
                Codec.INT.fieldOf("intervalDays").forGetter(VillagerHordeConfig::intervalDays),
                Codec.BOOL.fieldOf("intervalRandom").forGetter(VillagerHordeConfig::intervalRandom),
                Codec.INT.fieldOf("intervalMin").forGetter(VillagerHordeConfig::intervalMin),
                Codec.INT.fieldOf("intervalMax").forGetter(VillagerHordeConfig::intervalMax),
                Codec.INT.fieldOf("count").forGetter(VillagerHordeConfig::count),
                Codec.BOOL.fieldOf("countRandom").forGetter(VillagerHordeConfig::countRandom),
                Codec.INT.fieldOf("countMin").forGetter(VillagerHordeConfig::countMin),
                Codec.INT.fieldOf("countMax").forGetter(VillagerHordeConfig::countMax)
        ).apply(instance, VillagerHordeConfig::new));

        public static VillagerHordeConfig defaults() {
            return new VillagerHordeConfig(true, 7, false, 5, 9, 16, true, 16, 32);
        }

        public VillagerHordeConfig withHordeEnabled(boolean v) { return new VillagerHordeConfig(v, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public VillagerHordeConfig withIntervalDays(int v) { return new VillagerHordeConfig(hordeEnabled, v, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public VillagerHordeConfig withIntervalRandom(boolean v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, v, intervalMin, intervalMax, count, countRandom, countMin, countMax); }
        public VillagerHordeConfig withIntervalMin(int v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, v, intervalMax, count, countRandom, countMin, countMax); }
        public VillagerHordeConfig withIntervalMax(int v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, v, count, countRandom, countMin, countMax); }
        public VillagerHordeConfig withCount(int v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, v, countRandom, countMin, countMax); }
        public VillagerHordeConfig withCountRandom(boolean v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, v, countMin, countMax); }
        public VillagerHordeConfig withCountMin(int v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, v, countMax); }
        public VillagerHordeConfig withCountMax(int v) { return new VillagerHordeConfig(hordeEnabled, intervalDays, intervalRandom, intervalMin, intervalMax, count, countRandom, countMin, v); }
    }

    public record SpawnConfig(
            int batchTick,
            int batchSize,
            int villagerBatchSize,
            int playerRadius,
            int villagerRadius,
            boolean spawnByBiome,
            int minSpawnDist,
            int spawnAttempts,
            float distanceWeight,
            float darkWeight
    ) {
        public static final Codec<SpawnConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("batchTick").forGetter(SpawnConfig::batchTick),
                Codec.INT.fieldOf("batchSize").forGetter(SpawnConfig::batchSize),
                Codec.INT.fieldOf("villagerBatchSize").forGetter(SpawnConfig::villagerBatchSize),
                Codec.INT.fieldOf("playerRadius").forGetter(SpawnConfig::playerRadius),
                Codec.INT.fieldOf("villagerRadius").forGetter(SpawnConfig::villagerRadius),
                Codec.BOOL.fieldOf("spawnByBiome").forGetter(SpawnConfig::spawnByBiome),
                Codec.INT.fieldOf("minSpawnDist").forGetter(SpawnConfig::minSpawnDist),
                Codec.INT.fieldOf("spawnAttempts").forGetter(SpawnConfig::spawnAttempts),
                Codec.FLOAT.fieldOf("distanceWeight").forGetter(SpawnConfig::distanceWeight),
                Codec.FLOAT.fieldOf("darkWeight").forGetter(SpawnConfig::darkWeight)
        ).apply(instance, SpawnConfig::new));

        /**
         * 默认值。注意：v0.1.20 起「最大生成距离」与「玩家/村民生成半径」合并为一项，
         * 半径本身就是最远落点距离。
         */
        public static SpawnConfig defaults() {
            return new SpawnConfig(200, 4, 2, 150, 150, true, 60, 120, 0.6f, 0.6f);
        }

        public SpawnConfig withBatchTick(int v) { return new SpawnConfig(v, batchSize, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withBatchSize(int v) { return new SpawnConfig(batchTick, v, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withVillagerBatchSize(int v) { return new SpawnConfig(batchTick, batchSize, v, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withPlayerRadius(int v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, v, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withVillagerRadius(int v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, v, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withSpawnByBiome(boolean v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, villagerRadius, v, minSpawnDist, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withMinSpawnDist(int v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, v, spawnAttempts, distanceWeight, darkWeight); }
        public SpawnConfig withSpawnAttempts(int v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, v, distanceWeight, darkWeight); }
        public SpawnConfig withDistanceWeight(float v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, v, darkWeight); }
        public SpawnConfig withDarkWeight(float v) { return new SpawnConfig(batchTick, batchSize, villagerBatchSize, playerRadius, villagerRadius, spawnByBiome, minSpawnDist, spawnAttempts, distanceWeight, v); }
    }

    public record WorldConfig(
            int globalCap,
            boolean daylightBurn,
            boolean blockSleep,
            String debtMode,
            int debtCap,
            int despawnSeconds,
            int villagerWarningRange,
            int villagerSleepBlockRange,
            boolean villagerListEnabled,  // 【v0.2.144】村民列表总开关（世界级，全员统一，需 OP）
            boolean logInfo,              // 【v0.2.144】服务器日志：INFO
            boolean logWarn,              // 服务器日志：WARN
            boolean logDebug,             // 服务器日志：DEBUG（默认关，排查时开）
            boolean logEnabled            // 【v0.2.212】日志总开关（关闭后三类日志都不输出；ERROR 不受影响）
    ) {
        public static final Codec<WorldConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("globalCap").forGetter(WorldConfig::globalCap),
                Codec.BOOL.fieldOf("daylightBurn").forGetter(WorldConfig::daylightBurn),
                Codec.BOOL.fieldOf("blockSleep").forGetter(WorldConfig::blockSleep),
                Codec.STRING.fieldOf("debtMode").forGetter(WorldConfig::debtMode),
                Codec.INT.fieldOf("debtCap").forGetter(WorldConfig::debtCap),
                Codec.INT.fieldOf("despawnSeconds").forGetter(WorldConfig::despawnSeconds),
                Codec.INT.fieldOf("villagerWarningRange").forGetter(WorldConfig::villagerWarningRange),
                Codec.INT.fieldOf("villagerSleepBlockRange").forGetter(WorldConfig::villagerSleepBlockRange),
                Codec.BOOL.optionalFieldOf("villagerListEnabled", false).forGetter(WorldConfig::villagerListEnabled),
                Codec.BOOL.optionalFieldOf("logInfo", true).forGetter(WorldConfig::logInfo),
                Codec.BOOL.optionalFieldOf("logWarn", true).forGetter(WorldConfig::logWarn),
                Codec.BOOL.optionalFieldOf("logDebug", false).forGetter(WorldConfig::logDebug),
                Codec.BOOL.optionalFieldOf("logEnabled", true).forGetter(WorldConfig::logEnabled)
        ).apply(instance, WorldConfig::new));

        public static WorldConfig defaults() {
            return new WorldConfig(512, true, true, "cumulative", 64, 10, 16, 128, false, true, true, false, true);
        }

        public WorldConfig withGlobalCap(int v) { return new WorldConfig(v, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withDaylightBurn(boolean v) { return new WorldConfig(globalCap, v, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withBlockSleep(boolean v) { return new WorldConfig(globalCap, daylightBurn, v, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withDebtCap(int v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, v, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withDebtMode(String v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, v, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withDespawnSeconds(int v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, v, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withVillagerWarningRange(int v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, v, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withVillagerSleepBlockRange(int v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, v, villagerListEnabled, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withVillagerListEnabled(boolean v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, v, logInfo, logWarn, logDebug, logEnabled); }
        public WorldConfig withLogInfo(boolean v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, v, logWarn, logDebug, logEnabled); }
        public WorldConfig withLogWarn(boolean v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, v, logDebug, logEnabled); }
        public WorldConfig withLogDebug(boolean v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, v, logEnabled); }
        public WorldConfig withLogEnabled(boolean v) { return new WorldConfig(globalCap, daylightBurn, blockSleep, debtMode, debtCap, despawnSeconds, villagerWarningRange, villagerSleepBlockRange, villagerListEnabled, logInfo, logWarn, logDebug, v); }
    }

    public record WarningConfig(
            boolean warningEnabled,
            boolean warningTitle,
            boolean warningSound,          // 尸潮触发音效（原「声音警告」）
            boolean blockNaturalSpawn,
            boolean morningWarningSound,   // 清晨提醒音效
            boolean scatterSound,          // 四散音效
            boolean hordeBgmSound,         // 尸潮背景音乐（威胁态驱动：64 格内有活跃尸潮僵尸即可听，不限触发者/尸潮类型）
            boolean spawnCallSound         // 【v0.2.142】僵尸出生叫声（独立开关）
    ) {
        public static final Codec<WarningConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("warningEnabled").forGetter(WarningConfig::warningEnabled),
                Codec.BOOL.fieldOf("warningTitle").forGetter(WarningConfig::warningTitle),
                Codec.BOOL.fieldOf("warningSound").forGetter(WarningConfig::warningSound),
                Codec.BOOL.fieldOf("blockNaturalSpawn").forGetter(WarningConfig::blockNaturalSpawn),
                // 新增字段用 optionalFieldOf：旧存档 NBT 缺少这些键时读取缺省值，不会解码失败。
                // 【v0.2.198 修 #482】hordeBgmSound 的缺省值必须与 defaults() 一致（false）：
                // 原先 Codec 缺省 true 而 defaults() 是 false，导致「NBT 无该键的老存档」与「新存档」
                // 加载出相反的结果；TOML 路径（ZombietideConfigToml.read）本来读的就是 false，
                // 改完后 NBT 与 TOML 两条加载路径口径统一。
                Codec.BOOL.optionalFieldOf("morningWarningSound", true).forGetter(WarningConfig::morningWarningSound),
                Codec.BOOL.optionalFieldOf("scatterSound", true).forGetter(WarningConfig::scatterSound),
                Codec.BOOL.optionalFieldOf("hordeBgmSound", false).forGetter(WarningConfig::hordeBgmSound),
                Codec.BOOL.optionalFieldOf("spawnCallSound", true).forGetter(WarningConfig::spawnCallSound)
        ).apply(instance, WarningConfig::new));

        /**
         * 默认值 —— 按 2026-12-12 实机测试存档「新的世界」的警告提示开关状态对齐：
         * 总开关开 / 标题关 / 触发音效关 / 屏蔽自然生成开 / 背景音乐关，
         * 清晨提醒、四散音效、出生叫声保持开启（这三项在老存档里无键，缺省即 true）。
         * <p>【v0.2.198 修 #482】背景音乐关 —— 其 Codec 缺省值已同步改为 false，
         * 与本方法一致；改之前老存档缺键会读成 true，与这里矛盾。
         * <p>只影响**新存档**与缺失配置的读取；已有存档不会被覆盖。
         */
        public static WarningConfig defaults() {
            return new WarningConfig(
                    true,    // warningEnabled    总开关：开
                    false,   // warningTitle      触发标题：关
                    false,   // warningSound      触发音效：关
                    true,    // blockNaturalSpawn 屏蔽自然生成：开
                    true,    // morningWarningSound 清晨提醒：开（老存档缺键默认 true）
                    true,    // scatterSound      四散音效：开（老存档缺键默认 true）
                    false,   // hordeBgmSound     尸潮背景音乐：关
                    true     // spawnCallSound    出生叫声：开（老存档缺键默认 true）
            );
        }

        public WarningConfig withWarningEnabled(boolean v) { return new WarningConfig(v, warningTitle, warningSound, blockNaturalSpawn, morningWarningSound, scatterSound, hordeBgmSound, spawnCallSound); }
        public WarningConfig withWarningTitle(boolean v) { return new WarningConfig(warningEnabled, v, warningSound, blockNaturalSpawn, morningWarningSound, scatterSound, hordeBgmSound, spawnCallSound); }
        public WarningConfig withWarningSound(boolean v) { return new WarningConfig(warningEnabled, warningTitle, v, blockNaturalSpawn, morningWarningSound, scatterSound, hordeBgmSound, spawnCallSound); }
        public WarningConfig withBlockNaturalSpawn(boolean v) { return new WarningConfig(warningEnabled, warningTitle, warningSound, v, morningWarningSound, scatterSound, hordeBgmSound, spawnCallSound); }
        public WarningConfig withMorningWarningSound(boolean v) { return new WarningConfig(warningEnabled, warningTitle, warningSound, blockNaturalSpawn, v, scatterSound, hordeBgmSound, spawnCallSound); }
        public WarningConfig withScatterSound(boolean v) { return new WarningConfig(warningEnabled, warningTitle, warningSound, blockNaturalSpawn, morningWarningSound, v, hordeBgmSound, spawnCallSound); }
        public WarningConfig withHordeBgmSound(boolean v) { return new WarningConfig(warningEnabled, warningTitle, warningSound, blockNaturalSpawn, morningWarningSound, scatterSound, v, spawnCallSound); }
        public WarningConfig withSpawnCallSound(boolean v) { return new WarningConfig(warningEnabled, warningTitle, warningSound, blockNaturalSpawn, morningWarningSound, scatterSound, hordeBgmSound, v); }
    }

    public record HudConfig(
            boolean hudEnabled,
            /** 【遗留字段，不参与显示判断】v0.2.144 起村民列表由世界级 villagerListEnabled 控制，
             *  本字段仅保留以兼容老存档与协议字段（仍有序列化/传输，但渲染与设置页都不再读取）。 */
            boolean showVillagerHorde,
            String hudPosition,
            int hudX,
            int hudY,
            int villagerHordeX,
            int villagerHordeY,
            float hudScale,
            float villagerHordeScale,
            boolean hudBold,
            boolean villagerHordeBold,
            int villagerHordeDisplayRange,
            int villagerHordeMaxEntries,
            /** 【v0.2.182】僵尸脸 X。-1 = 水平自动居中（屏幕宽度变化时仍居中）；拖动后变为具体坐标 */
            int zombieFaceX,
            /** 【v0.2.182】僵尸脸 Y（顶部偏移） */
            int zombieFaceY,
            /** 【v0.2.182】僵尸脸显示边长（正方形，像素） */
            int zombieFaceSize
    ) {
        public static final Codec<HudConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("hudEnabled").forGetter(HudConfig::hudEnabled),
                Codec.BOOL.fieldOf("showVillagerHorde").forGetter(HudConfig::showVillagerHorde),
                Codec.STRING.fieldOf("hudPosition").forGetter(HudConfig::hudPosition),
                Codec.INT.fieldOf("hudX").forGetter(HudConfig::hudX),
                Codec.INT.fieldOf("hudY").forGetter(HudConfig::hudY),
                Codec.INT.fieldOf("villagerHordeX").forGetter(HudConfig::villagerHordeX),
                Codec.INT.fieldOf("villagerHordeY").forGetter(HudConfig::villagerHordeY),
                Codec.FLOAT.fieldOf("hudScale").forGetter(HudConfig::hudScale),
                Codec.FLOAT.fieldOf("villagerHordeScale").forGetter(HudConfig::villagerHordeScale),
                Codec.BOOL.fieldOf("hudBold").forGetter(HudConfig::hudBold),
                Codec.BOOL.fieldOf("villagerHordeBold").forGetter(HudConfig::villagerHordeBold),
                Codec.INT.fieldOf("villagerHordeDisplayRange").forGetter(HudConfig::villagerHordeDisplayRange),
                Codec.INT.fieldOf("villagerHordeMaxEntries").forGetter(HudConfig::villagerHordeMaxEntries),
                Codec.INT.optionalFieldOf("zombieFaceX", -1).forGetter(HudConfig::zombieFaceX),
                Codec.INT.optionalFieldOf("zombieFaceY", 4).forGetter(HudConfig::zombieFaceY),
                Codec.INT.optionalFieldOf("zombieFaceSize", 40).forGetter(HudConfig::zombieFaceSize)
        ).apply(instance, HudConfig::new));

        public static HudConfig defaults() {
            // 村民列表默认关闭：大多数玩家只关心自己的 DAY X，开着反而挡视线
            return new HudConfig(true, false, "top_left", 5, 4, 4, 50, 5.0f, 1.0f, true, false, 16, 5, -1, 4, 40);
        }

        public HudConfig withHudEnabled(boolean v) { return new HudConfig(v, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withShowVillagerHorde(boolean v) { return new HudConfig(hudEnabled, v, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withHudPosition(String v) { return new HudConfig(hudEnabled, showVillagerHorde, v, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withHudX(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, v, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withHudY(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, v, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeX(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, v, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeY(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, v, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withHudScale(float v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, v, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeScale(float v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, v, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withHudBold(boolean v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, v, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeBold(boolean v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, v, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeDisplayRange(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, v, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withVillagerHordeMaxEntries(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, v, zombieFaceX, zombieFaceY, zombieFaceSize); }
        public HudConfig withZombieFaceX(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, v, zombieFaceY, zombieFaceSize); }
        public HudConfig withZombieFaceY(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, v, zombieFaceSize); }
        public HudConfig withZombieFaceSize(int v) { return new HudConfig(hudEnabled, showVillagerHorde, hudPosition, hudX, hudY, villagerHordeX, villagerHordeY, hudScale, villagerHordeScale, hudBold, villagerHordeBold, villagerHordeDisplayRange, villagerHordeMaxEntries, zombieFaceX, zombieFaceY, v); }
    }

    // ========== 访问器（兼容旧的 flat 字段访问） ==========

    public boolean playerHordeEnabled() { return player.hordeEnabled(); }
    public int playerIntervalDays() { return player.intervalDays(); }
    public boolean playerIntervalRandom() { return player.intervalRandom(); }
    public int playerIntervalMin() { return player.intervalMin(); }
    public int playerIntervalMax() { return player.intervalMax(); }
    public int playerCount() { return player.count(); }
    public boolean playerCountRandom() { return player.countRandom(); }
    public int playerCountMin() { return player.countMin(); }
    public int playerCountMax() { return player.countMax(); }

    public boolean villagerHordeEnabled() { return villager.hordeEnabled(); }
    public int villagerIntervalDays() { return villager.intervalDays(); }
    public boolean villagerIntervalRandom() { return villager.intervalRandom(); }
    public int villagerIntervalMin() { return villager.intervalMin(); }
    public int villagerIntervalMax() { return villager.intervalMax(); }
    public int villagerCount() { return villager.count(); }
    public boolean villagerCountRandom() { return villager.countRandom(); }
    public int villagerCountMin() { return villager.countMin(); }
    public int villagerCountMax() { return villager.countMax(); }

    public int batchTick() { return spawn.batchTick(); }
    public int batchSize() { return spawn.batchSize(); }
    public int villagerBatchSize() { return spawn.villagerBatchSize(); }
    public int playerRadius() { return spawn.playerRadius(); }
    public int villagerRadius() { return spawn.villagerRadius(); }
    public boolean spawnByBiome() { return spawn.spawnByBiome(); }

    // 新增 SpawnConfig 访问器
    public int minSpawnDist() { return spawn.minSpawnDist(); }
    public int spawnAttempts() { return spawn.spawnAttempts(); }
    public float distanceWeight() { return spawn.distanceWeight(); }
    public float darkWeight() { return spawn.darkWeight(); }

    public int globalCap() { return world.globalCap(); }
    public boolean daylightBurn() { return world.daylightBurn(); }
    public boolean blockSleep() { return world.blockSleep(); }
    public String debtMode() { return world.debtMode(); }
    public int debtCap() { return world.debtCap(); }
    /**
     * 四散提前秒数（已钳制到安全范围）。
     *
     * <p>四散开始时刻 = {@code 23460 - despawnSeconds * 20}。若不钳制，用户在设置界面填大值会让
     * 「四散窗口」覆盖全天：
     * <ul>
     *   <li>{@code despawnSeconds >= 1173} → 起始时刻 {@code <= 0}，判定恒真；</li>
     *   <li>配合 {@code HordeSpawner} 的四散窗口兜底，{@code update()} 会立即作废所有批次，
     *       导致<b>尸潮永远刷不出僵尸</b>（核心玩法静默失效）。</li>
     * </ul>
     *
     * <p>上限取 <b>472</b>：黄昏触发窗口是半开区间 {@code [13000, 14000)}，要求四散开始**严格晚于**它
     * （{@code 23460 - 472*20 = 14020 > 14000}），否则尸潮刚触发就进入四散，同样刷不出来。
     * <p>【v0.2.164 修 #323】旧上限 473 会让四散起点恰好等于窗口上界 14000（{@code >=} 判定），
     * 该 tick 自然触发会开出一只都刷不出的幽灵波。
     * 下限取 1（0 或负值会让四散永不触发）。
     *
     * <p>用访问器钳制而非 Codec：旧存档若已写入非法值，改 Codec 会让存档直接加载失败；
     * 钳制在读取侧则始终安全，且设置界面回显的也是生效值。
     */
    public int despawnSeconds() {
        int raw = world.despawnSeconds();
        if (raw < 1) return 1;
        return Math.min(raw, MAX_DESPAWN_SECONDS);
    }

    /** 四散提前秒数的安全上限，见 {@link #despawnSeconds()} */
    public static final int MAX_DESPAWN_SECONDS = 472;
    public int villagerWarningRange() { return world.villagerWarningRange(); }
    public int villagerSleepBlockRange() { return world.villagerSleepBlockRange(); }
    /** 【v0.2.144】村民列表总开关（世界级，全员统一） */
    public boolean villagerListEnabled() { return world.villagerListEnabled(); }
    /** 【v0.2.144】服务器日志开关 */
    public boolean logInfo() { return world.logInfo(); }
    public boolean logWarn() { return world.logWarn(); }
    public boolean logDebug() { return world.logDebug(); }
    /** 【v0.2.212】日志总开关（关闭后三类日志都不输出；ERROR 不受影响） */
    public boolean logEnabled() { return world.logEnabled(); }

    public boolean warningEnabled() { return warning.warningEnabled(); }
    public boolean warningTitle() { return warning.warningTitle(); }
    public boolean warningSound() { return warning.warningSound(); }
    public boolean blockNaturalSpawn() { return warning.blockNaturalSpawn(); }
    public boolean morningWarningSound() { return warning.morningWarningSound(); }
    public boolean scatterSound() { return warning.scatterSound(); }
    public boolean hordeBgmSound() { return warning.hordeBgmSound(); }
    /** 【v0.2.142】僵尸出生叫声独立开关 */
    public boolean spawnCallSound() { return warning.spawnCallSound(); }

    public boolean hudEnabled() { return hud.hudEnabled(); }
    public String hudPosition() { return hud.hudPosition(); }
    public int hudX() { return hud.hudX(); }
    public int hudY() { return hud.hudY(); }

    public boolean showVillagerHorde() { return hud.showVillagerHorde(); }
    public int villagerHordeDisplayRange() { return hud.villagerHordeDisplayRange(); }
    public int villagerHordeMaxEntries() { return hud.villagerHordeMaxEntries(); }

    public int villagerHordeX() { return hud.villagerHordeX(); }
    public int villagerHordeY() { return hud.villagerHordeY(); }
    public float hudScale() { return hud.hudScale(); }
    public float villagerHordeScale() { return hud.villagerHordeScale(); }
    public boolean hudBold() { return hud.hudBold(); }
    public boolean villagerHordeBold() { return hud.villagerHordeBold(); }

    // ========== Wither 方法（用于 GUI 编辑时创建副本） ==========

    public ZombietideConfig withPlayer(PlayerHordeConfig p) { return new ZombietideConfig(p, villager, spawn, world, warning, hud); }
    public ZombietideConfig withVillager(VillagerHordeConfig v) { return new ZombietideConfig(player, v, spawn, world, warning, hud); }
    public ZombietideConfig withSpawn(SpawnConfig s) { return new ZombietideConfig(player, villager, s, world, warning, hud); }
    public ZombietideConfig withWorld(WorldConfig w) { return new ZombietideConfig(player, villager, spawn, w, warning, hud); }
    public ZombietideConfig withWarning(WarningConfig w) { return new ZombietideConfig(player, villager, spawn, world, w, hud); }
    public ZombietideConfig withHud(HudConfig h) { return new ZombietideConfig(player, villager, spawn, world, warning, h); }

    // PlayerHordeConfig wither
    public ZombietideConfig withPlayerHordeEnabled(boolean v) { return withPlayer(player.withHordeEnabled(v)); }
    public ZombietideConfig withPlayerIntervalDays(int v) { return withPlayer(player.withIntervalDays(v)); }
    public ZombietideConfig withPlayerIntervalRandom(boolean v) { return withPlayer(player.withIntervalRandom(v)); }
    public ZombietideConfig withPlayerIntervalMin(int v) { return withPlayer(player.withIntervalMin(v)); }
    public ZombietideConfig withPlayerIntervalMax(int v) { return withPlayer(player.withIntervalMax(v)); }
    public ZombietideConfig withPlayerCount(int v) { return withPlayer(player.withCount(v)); }
    public ZombietideConfig withPlayerCountRandom(boolean v) { return withPlayer(player.withCountRandom(v)); }
    public ZombietideConfig withPlayerCountMin(int v) { return withPlayer(player.withCountMin(v)); }
    public ZombietideConfig withPlayerCountMax(int v) { return withPlayer(player.withCountMax(v)); }

    // VillagerHordeConfig wither
    public ZombietideConfig withVillagerHordeEnabled(boolean v) { return withVillager(villager.withHordeEnabled(v)); }
    public ZombietideConfig withVillagerIntervalDays(int v) { return withVillager(villager.withIntervalDays(v)); }
    public ZombietideConfig withVillagerIntervalRandom(boolean v) { return withVillager(villager.withIntervalRandom(v)); }
    public ZombietideConfig withVillagerIntervalMin(int v) { return withVillager(villager.withIntervalMin(v)); }
    public ZombietideConfig withVillagerIntervalMax(int v) { return withVillager(villager.withIntervalMax(v)); }
    public ZombietideConfig withVillagerCount(int v) { return withVillager(villager.withCount(v)); }
    public ZombietideConfig withVillagerCountRandom(boolean v) { return withVillager(villager.withCountRandom(v)); }
    public ZombietideConfig withVillagerCountMin(int v) { return withVillager(villager.withCountMin(v)); }
    public ZombietideConfig withVillagerCountMax(int v) { return withVillager(villager.withCountMax(v)); }

    // SpawnConfig wither
    public ZombietideConfig withBatchTick(int v) { return withSpawn(spawn.withBatchTick(v)); }
    public ZombietideConfig withBatchSize(int v) { return withSpawn(spawn.withBatchSize(v)); }
    public ZombietideConfig withVillagerBatchSize(int v) { return withSpawn(spawn.withVillagerBatchSize(v)); }
    public ZombietideConfig withPlayerRadius(int v) { return withSpawn(spawn.withPlayerRadius(v)); }
    public ZombietideConfig withVillagerRadius(int v) { return withSpawn(spawn.withVillagerRadius(v)); }
    public ZombietideConfig withSpawnByBiome(boolean v) { return withSpawn(spawn.withSpawnByBiome(v)); }
    public ZombietideConfig withMinSpawnDist(int v) { return withSpawn(spawn.withMinSpawnDist(v)); }
    public ZombietideConfig withSpawnAttempts(int v) { return withSpawn(spawn.withSpawnAttempts(v)); }
    public ZombietideConfig withDistanceWeight(float v) { return withSpawn(spawn.withDistanceWeight(v)); }
    public ZombietideConfig withDarkWeight(float v) { return withSpawn(spawn.withDarkWeight(v)); }

    // WorldConfig wither
    public ZombietideConfig withGlobalCap(int v) { return withWorld(world.withGlobalCap(v)); }
    public ZombietideConfig withDaylightBurn(boolean v) { return withWorld(world.withDaylightBurn(v)); }
    public ZombietideConfig withBlockSleep(boolean v) { return withWorld(world.withBlockSleep(v)); }
    public ZombietideConfig withDebtCap(int v) { return withWorld(world.withDebtCap(v)); }
    public ZombietideConfig withDebtMode(String v) { return withWorld(world.withDebtMode(v)); }
    public ZombietideConfig withDespawnSeconds(int v) { return withWorld(world.withDespawnSeconds(v)); }
    public ZombietideConfig withVillagerWarningRange(int v) { return withWorld(world.withVillagerWarningRange(v)); }
    public ZombietideConfig withVillagerSleepBlockRange(int v) { return withWorld(world.withVillagerSleepBlockRange(v)); }
    public ZombietideConfig withVillagerListEnabled(boolean v) { return withWorld(world.withVillagerListEnabled(v)); }
    public ZombietideConfig withLogInfo(boolean v) { return withWorld(world.withLogInfo(v)); }
    public ZombietideConfig withLogWarn(boolean v) { return withWorld(world.withLogWarn(v)); }
    public ZombietideConfig withLogDebug(boolean v) { return withWorld(world.withLogDebug(v)); }
    /** 【v0.2.212】日志总开关 */
    public ZombietideConfig withLogEnabled(boolean v) { return withWorld(world.withLogEnabled(v)); }

    // WarningConfig wither
    public ZombietideConfig withWarningEnabled(boolean v) { return withWarning(warning.withWarningEnabled(v)); }
    public ZombietideConfig withWarningTitle(boolean v) { return withWarning(warning.withWarningTitle(v)); }
    public ZombietideConfig withWarningSound(boolean v) { return withWarning(warning.withWarningSound(v)); }
    public ZombietideConfig withBlockNaturalSpawn(boolean v) { return withWarning(warning.withBlockNaturalSpawn(v)); }
    public ZombietideConfig withMorningWarningSound(boolean v) { return withWarning(warning.withMorningWarningSound(v)); }
    public ZombietideConfig withScatterSound(boolean v) { return withWarning(warning.withScatterSound(v)); }
    public ZombietideConfig withHordeBgmSound(boolean v) { return withWarning(warning.withHordeBgmSound(v)); }
    public ZombietideConfig withSpawnCallSound(boolean v) { return withWarning(warning.withSpawnCallSound(v)); }

    // HudConfig wither
    public ZombietideConfig withHudEnabled(boolean v) { return withHud(hud.withHudEnabled(v)); }
    public ZombietideConfig withShowVillagerHorde(boolean v) { return withHud(hud.withShowVillagerHorde(v)); }
    public ZombietideConfig withHudX(int v) { return withHud(hud.withHudX(v)); }
    public ZombietideConfig withHudY(int v) { return withHud(hud.withHudY(v)); }
    public ZombietideConfig withVillagerHordeX(int v) { return withHud(hud.withVillagerHordeX(v)); }
    public ZombietideConfig withVillagerHordeY(int v) { return withHud(hud.withVillagerHordeY(v)); }
    public ZombietideConfig withHudScale(float v) { return withHud(hud.withHudScale(v)); }
    public ZombietideConfig withVillagerHordeScale(float v) { return withHud(hud.withVillagerHordeScale(v)); }
    public ZombietideConfig withHudBold(boolean v) { return withHud(hud.withHudBold(v)); }
    public ZombietideConfig withVillagerHordeBold(boolean v) { return withHud(hud.withVillagerHordeBold(v)); }
    public ZombietideConfig withVillagerHordeDisplayRange(int v) { return withHud(hud.withVillagerHordeDisplayRange(v)); }
    public ZombietideConfig withVillagerHordeMaxEntries(int v) { return withHud(hud.withVillagerHordeMaxEntries(v)); }
}