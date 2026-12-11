package com.enik.zombietide.config;

import java.util.HashMap;
import java.util.Map;

/**
 * 【v0.2.187】**极简 TOML 读写**，只为模组自己的配置服务。
 * <p>支持的语法子集（够用即可，<b>不追求完整 TOML 规范</b>）：
 * <ul>
 *   <li>{@code [section]} 分段</li>
 *   <li>{@code key = value}（boolean / 整数 / 浮点 / 双引号字符串）</li>
 *   <li>{@code #} 行注释与值末尾注释</li>
 * </ul>
 * <p>读取结果拍平成 {@code "section.key" -> 原始值字符串}，缺键时由调用方回退默认值。
 * <p>写端由调用方拼字符串（这样能自由加中文注释，而不依赖第三方库）。
 */
public final class TomlFile {

    private TomlFile() {
    }

    /** 解析文本为扁平键值表；解析失败的行会被忽略（配置容错优先） */
    public static Map<String, String> parse(String text) {
        Map<String, String> out = new HashMap<>();
        if (text == null) return out;
        String section = "";
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length() - 1).trim();
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            String key = line.substring(0, eq).trim();
            String val = stripComment(line.substring(eq + 1).trim());
            if (key.isEmpty()) continue;
            out.put(section.isEmpty() ? key : section + "." + key, unquote(val));
        }
        return out;
    }

    /** 去掉值末尾的注释：引号内的 # 不算 */
    private static String stripComment(String val) {
        boolean inQuote = false;
        for (int i = 0; i < val.length(); i++) {
            char ch = val.charAt(i);
            if (ch == '"') inQuote = !inQuote;
            else if (ch == '#' && !inQuote) return val.substring(0, i).trim();
        }
        return val.trim();
    }

    private static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            return val.substring(1, val.length() - 1).replace("\\\"", "\"");
        }
        return val;
    }

    // ---------- 取值：缺失或非法时回退默认 ----------

    public static boolean bool(Map<String, String> m, String key, boolean def) {
        String v = m.get(key);
        if (v == null) return def;
        if (v.equalsIgnoreCase("true")) return true;
        if (v.equalsIgnoreCase("false")) return false;
        return def;
    }

    public static int integer(Map<String, String> m, String key, int def) {
        try {
            String v = m.get(key);
            return v == null ? def : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static float flt(Map<String, String> m, String key, float def) {
        try {
            String v = m.get(key);
            return v == null ? def : Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static String str(Map<String, String> m, String key, String def) {
        String v = m.get(key);
        return v == null ? def : v;
    }

    /** 转义字符串值（加双引号） */
    public static String quote(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
