package com.enik.zombietide;

import com.enik.zombietide.config.ZombietideConfig;

/**
 * 【v0.2.144】带开关的日志包装。
 * <p>设置页「日志」分类可分别关闭 INFO / WARN / DEBUG（世界级配置，随存档，需 OP）。
 * <p><b>默认值</b>：INFO/WARN 开、DEBUG 关——DEBUG 多为批次级细节，默认静音避免刷屏；
 * 排查问题时在设置页打开即可。
 * <p>开关状态由 {@link com.enik.zombietide.config.ConfigManager} 在读取/应用配置时
 * 通过 {@link #refresh(ZombietideConfig)} 同步到静态字段，日志调用处无需持有 config。
 * <p>ERROR 不门控：真正的异常必须留下记录。
 */
public final class ModLog {

    private static volatile boolean masterEnabled = true;
    private static volatile boolean infoEnabled = true;
    private static volatile boolean warnEnabled = true;
    private static volatile boolean debugEnabled = false;

    private ModLog() {
    }

    /** 配置变化时同步开关（由 ConfigManager 调用） */
    public static void refresh(ZombietideConfig config) {
        if (config == null) return;
        // 【v0.2.212】日志总开关：关闭后三类日志都不输出（ERROR 不受影响）
        masterEnabled = config.logEnabled();
        infoEnabled = config.logInfo();
        warnEnabled = config.logWarn();
        debugEnabled = config.logDebug();
    }

    public static void info(String format, Object... args) {
        if (masterEnabled && infoEnabled) EnikZombietide.LOGGER.info(format, args);
    }

    public static void warn(String format, Object... args) {
        if (masterEnabled && warnEnabled) EnikZombietide.LOGGER.warn(format, args);
    }

    /** 【v0.2.218】DEBUG 是否输出（日志总开关 && DEBUG 开关）——供调用方跳过昂贵的明细拼装 */
    public static boolean isDebugEnabled() {
        return masterEnabled && debugEnabled;
    }

    public static void debug(String format, Object... args) {
        if (isDebugEnabled()) EnikZombietide.LOGGER.debug(format, args);
    }

    /** 错误不门控 */
    public static void error(String format, Object... args) {
        EnikZombietide.LOGGER.error(format, args);
    }
}
