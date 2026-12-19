package com.enik.zombietide.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 【v0.2.187】世界配置的 **TOML 读写**（人类可读、带中文注释、可直接手改）。
 * <p>文件位置：{@code <存档根>/enik_zombietide_config.toml}。
 * <p>生成方式：字段列表由脚本从 {@code ZombietideConfig} 的 6 个子 record 解析而来，
 * 与 record 一一对应；新增字段时需同步本文件（读 + 写各一处）。
 */
final class ZombietideConfigToml {

    private ZombietideConfigToml() {
    }

    static void write(Path path, ZombietideConfig c) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# Zombietide 世界配置（TOML）\n");
        sb.append("# 修改后重进存档生效；游戏内改动保存时会把当前值覆盖写入本文件。\n");
        sb.append("# 删掉某个键 = 使用默认值。\n\n");
        sb.append("# ==================== 玩家尸潮 ====================\n");
        sb.append("[player]\n");
        sb.append("# 玩家尸潮总开关（关闭后完全不触发）\n");
        sb.append("hordeEnabled = ").append(c.player().hordeEnabled()).append('\n');
        sb.append("# 触发间隔：每 N 天来一次\n");
        sb.append("intervalDays = ").append(c.player().intervalDays()).append('\n');
        sb.append("# 间隔是否在 min~max 之间随机\n");
        sb.append("intervalRandom = ").append(c.player().intervalRandom()).append('\n');
        sb.append("# 随机间隔下限（天）\n");
        sb.append("intervalMin = ").append(c.player().intervalMin()).append('\n');
        sb.append("# 随机间隔上限（天）\n");
        sb.append("intervalMax = ").append(c.player().intervalMax()).append('\n');
        sb.append("# 每次生成数量（固定模式）\n");
        sb.append("count = ").append(c.player().count()).append('\n');
        sb.append("# 数量是否在 min~max 之间随机\n");
        sb.append("countRandom = ").append(c.player().countRandom()).append('\n');
        sb.append("# 随机数量下限\n");
        sb.append("countMin = ").append(c.player().countMin()).append('\n');
        sb.append("# 随机数量上限\n");
        sb.append("countMax = ").append(c.player().countMax()).append('\n');
        sb.append("\n");
        sb.append("# ==================== 村民尸潮 ====================\n");
        sb.append("[villager]\n");
        sb.append("# 村民尸潮总开关\n");
        sb.append("hordeEnabled = ").append(c.villager().hordeEnabled()).append('\n');
        sb.append("# 触发间隔：每 N 天一次\n");
        sb.append("intervalDays = ").append(c.villager().intervalDays()).append('\n');
        sb.append("# 间隔是否随机\n");
        sb.append("intervalRandom = ").append(c.villager().intervalRandom()).append('\n');
        sb.append("# 随机间隔下限（天）\n");
        sb.append("intervalMin = ").append(c.villager().intervalMin()).append('\n');
        sb.append("# 随机间隔上限（天）\n");
        sb.append("intervalMax = ").append(c.villager().intervalMax()).append('\n');
        sb.append("# 每次生成数量（固定模式）\n");
        sb.append("count = ").append(c.villager().count()).append('\n');
        sb.append("# 数量是否随机\n");
        sb.append("countRandom = ").append(c.villager().countRandom()).append('\n');
        sb.append("# 随机数量下限\n");
        sb.append("countMin = ").append(c.villager().countMin()).append('\n');
        sb.append("# 随机数量上限\n");
        sb.append("countMax = ").append(c.villager().countMax()).append('\n');
        sb.append("\n");
        sb.append("# ==================== 生成 ====================\n");
        sb.append("[spawn]\n");
        sb.append("# 分批生成间隔（tick，20 = 1 秒）\n");
        sb.append("batchTick = ").append(c.spawn().batchTick()).append('\n');
        sb.append("# 玩家尸潮每批生成数量\n");
        sb.append("batchSize = ").append(c.spawn().batchSize()).append('\n');
        sb.append("# 村民尸潮每批生成数量\n");
        sb.append("villagerBatchSize = ").append(c.spawn().villagerBatchSize()).append('\n');
        sb.append("# 玩家尸潮生成半径（格）\n");
        sb.append("playerRadius = ").append(c.spawn().playerRadius()).append('\n');
        sb.append("# 村民尸潮生成半径（格）\n");
        sb.append("villagerRadius = ").append(c.spawn().villagerRadius()).append('\n');
        sb.append("# 按生物群系挑选僵尸类型\n");
        sb.append("spawnByBiome = ").append(c.spawn().spawnByBiome()).append('\n');
        sb.append("# 最小生成距离（格，避免贴脸刷）\n");
        sb.append("minSpawnDist = ").append(c.spawn().minSpawnDist()).append('\n');
        sb.append("# 每次尝试生成的点位数（越大越易成功、越耗性能）\n");
        sb.append("spawnAttempts = ").append(c.spawn().spawnAttempts()).append('\n');
        sb.append("# 选点权重：距离倾向（0~1）\n");
        sb.append("distanceWeight = ").append(c.spawn().distanceWeight()).append('\n');
        sb.append("# 选点权重：黑暗倾向（0~1）\n");
        sb.append("darkWeight = ").append(c.spawn().darkWeight()).append('\n');
        sb.append("\n");
        sb.append("# ==================== 世界 ====================\n");
        sb.append("[world]\n");
        sb.append("# 全局僵尸上限（同时存在的尸潮僵尸总数）\n");
        sb.append("globalCap = ").append(c.world().globalCap()).append('\n');
        sb.append("# 尸潮僵尸白天是否燃烧\n");
        sb.append("daylightBurn = ").append(c.world().daylightBurn()).append('\n');
        sb.append("# 尸潮期间是否禁止睡觉\n");
        sb.append("blockSleep = ").append(c.world().blockSleep()).append('\n');
        sb.append("# 血债模式：cumulative / last_only / none\n");
        sb.append("debtMode = ").append(TomlFile.quote(c.world().debtMode())).append('\n');
        sb.append("# 血债上限（下一波额外追加的僵尸数封顶）\n");
        sb.append("debtCap = ").append(c.world().debtCap()).append('\n');
        sb.append("# 四散提前秒数：日出前 N 秒开始四散（并停止本波继续刷怪）\n");
        sb.append("despawnSeconds = ").append(c.world().despawnSeconds()).append('\n');
        sb.append("# 村民尸潮警报广播半径（格）\n");
        sb.append("villagerWarningRange = ").append(c.world().villagerWarningRange()).append('\n');
        sb.append("# 禁止睡觉判定半径（格）\n");
        sb.append("villagerSleepBlockRange = ").append(c.world().villagerSleepBlockRange()).append('\n');
        sb.append("# HUD 村民列表总开关（世界级，OP 控制）\n");
        sb.append("villagerListEnabled = ").append(c.world().villagerListEnabled()).append('\n');
        sb.append("# 服务器日志：INFO\n");
        sb.append("logInfo = ").append(c.world().logInfo()).append('\n');
        sb.append("# 服务器日志：WARN\n");
        sb.append("logWarn = ").append(c.world().logWarn()).append('\n');
        sb.append("# 服务器日志：DEBUG（排查用，默认关）\n");
        sb.append("logDebug = ").append(c.world().logDebug()).append('\n');
        sb.append("# 【v0.2.212】日志总开关（关闭后三类日志都不输出）\n");
        sb.append("logEnabled = ").append(c.world().logEnabled()).append('\n');
        sb.append("\n");
        sb.append("# ==================== 警告提示 ====================\n");
        sb.append("[warning]\n");
        sb.append("# 警告提示总开关\n");
        sb.append("warningEnabled = ").append(c.warning().warningEnabled()).append('\n');
        sb.append("# 触发时显示大标题\n");
        sb.append("warningTitle = ").append(c.warning().warningTitle()).append('\n');
        sb.append("# 触发时播放音效\n");
        sb.append("warningSound = ").append(c.warning().warningSound()).append('\n');
        sb.append("# 屏蔽原版自然生成僵尸\n");
        sb.append("blockNaturalSpawn = ").append(c.warning().blockNaturalSpawn()).append('\n');
        sb.append("# 清晨提醒音效\n");
        sb.append("morningWarningSound = ").append(c.warning().morningWarningSound()).append('\n');
        sb.append("# 四散音效\n");
        sb.append("scatterSound = ").append(c.warning().scatterSound()).append('\n');
        sb.append("# 尸潮背景音乐与低频低鸣\n");
        sb.append("hordeBgmSound = ").append(c.warning().hordeBgmSound()).append('\n');
        sb.append("# 僵尸出生叫声\n");
        sb.append("spawnCallSound = ").append(c.warning().spawnCallSound()).append('\n');
        sb.append("\n");
        sb.append("# ==================== HUD（世界存档内的兼容副本，实际显示以本机 client.toml 为准） ====================\n");
        sb.append("[hud]\n");
        sb.append("# HUD 总开关\n");
        sb.append("hudEnabled = ").append(c.hud().hudEnabled()).append('\n');
        sb.append("# （遗留字段，已不参与显示）\n");
        sb.append("showVillagerHorde = ").append(c.hud().showVillagerHorde()).append('\n');
        sb.append("# （遗留字段，位置由 hudX/hudY 决定）\n");
        sb.append("hudPosition = ").append(TomlFile.quote(c.hud().hudPosition())).append('\n');
        sb.append("# DAY X 左上角 X 坐标\n");
        sb.append("hudX = ").append(c.hud().hudX()).append('\n');
        sb.append("# DAY X 左上角 Y 坐标\n");
        sb.append("hudY = ").append(c.hud().hudY()).append('\n');
        sb.append("# 村民列表 X 坐标\n");
        sb.append("villagerHordeX = ").append(c.hud().villagerHordeX()).append('\n');
        sb.append("# 村民列表 Y 坐标\n");
        sb.append("villagerHordeY = ").append(c.hud().villagerHordeY()).append('\n');
        sb.append("# DAY X 缩放\n");
        sb.append("hudScale = ").append(c.hud().hudScale()).append('\n');
        sb.append("# 村民列表缩放\n");
        sb.append("villagerHordeScale = ").append(c.hud().villagerHordeScale()).append('\n');
        sb.append("# DAY X 粗体\n");
        sb.append("hudBold = ").append(c.hud().hudBold()).append('\n');
        sb.append("# 村民列表粗体\n");
        sb.append("villagerHordeBold = ").append(c.hud().villagerHordeBold()).append('\n');
        sb.append("# 村民列表显示距离上限（格）\n");
        sb.append("villagerHordeDisplayRange = ").append(c.hud().villagerHordeDisplayRange()).append('\n');
        sb.append("# 村民列表最多显示条目数\n");
        sb.append("villagerHordeMaxEntries = ").append(c.hud().villagerHordeMaxEntries()).append('\n');
        sb.append("# 僵尸脸 X 坐标（-1 = 水平居中）\n");
        sb.append("zombieFaceX = ").append(c.hud().zombieFaceX()).append('\n');
        sb.append("# 僵尸脸 Y 坐标\n");
        sb.append("zombieFaceY = ").append(c.hud().zombieFaceY()).append('\n');
        sb.append("# 僵尸脸边长（像素）\n");
        sb.append("zombieFaceSize = ").append(c.hud().zombieFaceSize()).append('\n');
        sb.append("\n");
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    static ZombietideConfig read(Path path) throws IOException {
        Map<String, String> m = TomlFile.parse(Files.readString(path, StandardCharsets.UTF_8));
        ZombietideConfig d = ZombietideConfig.defaults();
        return new ZombietideConfig(
                new ZombietideConfig.PlayerHordeConfig(
                TomlFile.bool(m, "player.hordeEnabled", d.player().hordeEnabled()),
                TomlFile.integer(m, "player.intervalDays", d.player().intervalDays()),
                TomlFile.bool(m, "player.intervalRandom", d.player().intervalRandom()),
                TomlFile.integer(m, "player.intervalMin", d.player().intervalMin()),
                TomlFile.integer(m, "player.intervalMax", d.player().intervalMax()),
                TomlFile.integer(m, "player.count", d.player().count()),
                TomlFile.bool(m, "player.countRandom", d.player().countRandom()),
                TomlFile.integer(m, "player.countMin", d.player().countMin()),
                TomlFile.integer(m, "player.countMax", d.player().countMax())
                ),
                new ZombietideConfig.VillagerHordeConfig(
                TomlFile.bool(m, "villager.hordeEnabled", d.villager().hordeEnabled()),
                TomlFile.integer(m, "villager.intervalDays", d.villager().intervalDays()),
                TomlFile.bool(m, "villager.intervalRandom", d.villager().intervalRandom()),
                TomlFile.integer(m, "villager.intervalMin", d.villager().intervalMin()),
                TomlFile.integer(m, "villager.intervalMax", d.villager().intervalMax()),
                TomlFile.integer(m, "villager.count", d.villager().count()),
                TomlFile.bool(m, "villager.countRandom", d.villager().countRandom()),
                TomlFile.integer(m, "villager.countMin", d.villager().countMin()),
                TomlFile.integer(m, "villager.countMax", d.villager().countMax())
                ),
                new ZombietideConfig.SpawnConfig(
                TomlFile.integer(m, "spawn.batchTick", d.spawn().batchTick()),
                TomlFile.integer(m, "spawn.batchSize", d.spawn().batchSize()),
                TomlFile.integer(m, "spawn.villagerBatchSize", d.spawn().villagerBatchSize()),
                TomlFile.integer(m, "spawn.playerRadius", d.spawn().playerRadius()),
                TomlFile.integer(m, "spawn.villagerRadius", d.spawn().villagerRadius()),
                TomlFile.bool(m, "spawn.spawnByBiome", d.spawn().spawnByBiome()),
                TomlFile.integer(m, "spawn.minSpawnDist", d.spawn().minSpawnDist()),
                TomlFile.integer(m, "spawn.spawnAttempts", d.spawn().spawnAttempts()),
                TomlFile.flt(m, "spawn.distanceWeight", d.spawn().distanceWeight()),
                TomlFile.flt(m, "spawn.darkWeight", d.spawn().darkWeight())
                ),
                new ZombietideConfig.WorldConfig(
                TomlFile.integer(m, "world.globalCap", d.world().globalCap()),
                TomlFile.bool(m, "world.daylightBurn", d.world().daylightBurn()),
                TomlFile.bool(m, "world.blockSleep", d.world().blockSleep()),
                TomlFile.str(m, "world.debtMode", d.world().debtMode()),
                TomlFile.integer(m, "world.debtCap", d.world().debtCap()),
                TomlFile.integer(m, "world.despawnSeconds", d.world().despawnSeconds()),
                TomlFile.integer(m, "world.villagerWarningRange", d.world().villagerWarningRange()),
                TomlFile.integer(m, "world.villagerSleepBlockRange", d.world().villagerSleepBlockRange()),
                TomlFile.bool(m, "world.villagerListEnabled", d.world().villagerListEnabled()),
                TomlFile.bool(m, "world.logInfo", d.world().logInfo()),
                TomlFile.bool(m, "world.logWarn", d.world().logWarn()),
                TomlFile.bool(m, "world.logDebug", d.world().logDebug()),
                TomlFile.bool(m, "world.logEnabled", d.world().logEnabled())
                ),
                new ZombietideConfig.WarningConfig(
                TomlFile.bool(m, "warning.warningEnabled", d.warning().warningEnabled()),
                TomlFile.bool(m, "warning.warningTitle", d.warning().warningTitle()),
                TomlFile.bool(m, "warning.warningSound", d.warning().warningSound()),
                TomlFile.bool(m, "warning.blockNaturalSpawn", d.warning().blockNaturalSpawn()),
                TomlFile.bool(m, "warning.morningWarningSound", d.warning().morningWarningSound()),
                TomlFile.bool(m, "warning.scatterSound", d.warning().scatterSound()),
                TomlFile.bool(m, "warning.hordeBgmSound", d.warning().hordeBgmSound()),
                TomlFile.bool(m, "warning.spawnCallSound", d.warning().spawnCallSound())
                ),
                new ZombietideConfig.HudConfig(
                TomlFile.bool(m, "hud.hudEnabled", d.hud().hudEnabled()),
                TomlFile.bool(m, "hud.showVillagerHorde", d.hud().showVillagerHorde()),
                TomlFile.str(m, "hud.hudPosition", d.hud().hudPosition()),
                TomlFile.integer(m, "hud.hudX", d.hud().hudX()),
                TomlFile.integer(m, "hud.hudY", d.hud().hudY()),
                TomlFile.integer(m, "hud.villagerHordeX", d.hud().villagerHordeX()),
                TomlFile.integer(m, "hud.villagerHordeY", d.hud().villagerHordeY()),
                TomlFile.flt(m, "hud.hudScale", d.hud().hudScale()),
                TomlFile.flt(m, "hud.villagerHordeScale", d.hud().villagerHordeScale()),
                TomlFile.bool(m, "hud.hudBold", d.hud().hudBold()),
                TomlFile.bool(m, "hud.villagerHordeBold", d.hud().villagerHordeBold()),
                TomlFile.integer(m, "hud.villagerHordeDisplayRange", d.hud().villagerHordeDisplayRange()),
                TomlFile.integer(m, "hud.villagerHordeMaxEntries", d.hud().villagerHordeMaxEntries()),
                TomlFile.integer(m, "hud.zombieFaceX", d.hud().zombieFaceX()),
                TomlFile.integer(m, "hud.zombieFaceY", d.hud().zombieFaceY()),
                TomlFile.integer(m, "hud.zombieFaceSize", d.hud().zombieFaceSize())
                )
        );
    }
}
