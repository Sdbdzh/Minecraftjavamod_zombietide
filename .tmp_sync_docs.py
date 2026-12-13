# -*- coding: utf-8 -*-
"""在 1.20.1 / 26.1.2 上同步 #493-#501 修复 + 版本号 0.2.200（在对应分支上运行）"""
import io
import os

ROOT = 'H:/DSH_XiangMu/Minecraft_java_MOD/enik_zombietide/'


def patch(path, pairs, tag):
    p = ROOT + path
    if not os.path.isfile(p):
        print('  - 跳过（不存在）:', path)
        return
    raw = io.open(p, encoding='utf-8', newline='').read()
    crlf = '\r\n' in raw
    s = raw.replace('\r\n', '\n')
    hit = 0
    for old, new in pairs:
        if old in s:
            s = s.replace(old, new)
            hit += 1
    if hit:
        io.open(p, 'w', encoding='utf-8', newline='').write(s.replace('\n', '\r\n') if crlf else s)
    print('v %s（%d/%d）' % (tag, hit, len(pairs)))


# ── 代码注释 #498-#501 ──
patch('src/main/java/com/enik/zombietide/client/gui/settings/SettingsHost.java', [
    (' * <p>这样 {@link SettingsRegistry} 里的 67 条选项声明不需要依赖具体屏幕类，',
     ' * <p>这样 {@link SettingsRegistry} 里的全部选项声明（项数以 {@code SettingsRegistry#rowsFor} 为准，\n'
     ' * 不在此处写死数字——写死必然随功能增减而过时）不需要依赖具体屏幕类，'),
], '#498')

patch('src/main/java/com/enik/zombietide/server/ZombietideCommands.java', [
    (' * - /zombietide debug glow <targets>：给目标实体发光 15 秒（自动过滤非生物实体）',
     ' * - /zombietide debug glow [targets]：给目标实体发光 15 秒（自动过滤非生物实体）；\n'
     ' *   **可省略目标**：玩家执行=发光所有带尸潮标记的实体（Husk/Drowned/ZombieVillager/Stray 等，\n'
     ' *   覆盖原版 @e[type=zombie] 匹配不到的类型）；控制台无参抛 NEED_TARGET'),
], '#499')

patch('src/main/java/com/enik/zombietide/horde/HordeSpawner.java', [
    ('（四散完成）', '（波次结束·进入四散）'),
    ('（四散完成，僵尸全灭兜底）', '（波次结束·进入四散，僵尸全灭兜底）'),
], '#500')

patch('src/main/java/com/enik/zombietide/client/ZombietideHud.java', [
    ('     *  <p>HUD 的红色来自 {@code syncedHordeDayToday}，与 waveActive 无关；',
     '     *  <p>HUD 的红色有两个来源（与类注释一致）：{@code syncedWaveActive}（强制红）\n'
     '     *  或 {@code syncedHordeDayToday}（二态整天红）；本方法把前者置 false 只为关掉预览期的强制红，\n'
     '     *  后者仍置 true 以保持「尸潮日」观感；'),
], '#501')

# ── 文档 #493-#497 ──
patch('设计文档.md', [
    ('本机 `ClientHudConfig.hudEnabled()`（`config/enik_zombietide-hud.properties`，与设置界面 HUD 页同源，**不随存档**）',
     '本机 `ClientHudConfig.hudEnabled()`（`config/enik_zombietide-client.toml` 的 `[hud]` 段，与设置界面 HUD 页同源，**不随存档**）'),
    ('**配置**：`ClientAtmosphereConfig`（`config/enik_zombietide-atmosphere.properties`）',
     '**配置**：`ClientAtmosphereConfig`（`config/enik_zombietide-client.toml` 的 `[atmosphere]` 段）'),
    ('- **HUD 页写入本机全局文件**：`config/enik_zombietide-hud.properties`（所有存档/服务器通用）；其余页改动发服务端并写入 Level Data。',
     '- **HUD 页写入本机全局文件**：`config/enik_zombietide-client.toml` 的 `[hud]` 段（所有存档/服务器通用）；其余页改动发服务端并写入 Level Data。'),
    ('（当前 `0.2.198`）', '（当前 `0.2.200`）'),
    ('  - 条件：主世界、非和平、`hordeBgmSound` 开启，且 **`HordeThreatDetector.isThreatened(uuid)` 为真**',
     '  - 条件：主世界、非和平、`hordeBgmSound` 开启，且 **`isThreatened(uuid)` 或 `waveActive` 任一为真**\n'
     '    （代码 `active = threatened || waveActive`；v0.2.171 起事件层即起播，不再等僵尸进入 64 格）'),
], '#493/#494/#497')

patch('尸潮生命周期全解析.md', [
    ('对应模组版本 **0.2.198**', '对应模组版本 **0.2.200**'),
], '#494')

patch('README.md', [
    ('> **双版本** ｜ `1.21.1`：Minecraft 1.21.1 · NeoForge 21.1.265 · Java 21 ｜ `1.20.1`：Minecraft 1.20.1 · Forge 47.3.0 · Java 17',
     '> **三版本** ｜ `1.21.1`：Minecraft 1.21.1 · NeoForge 21.1.265 · Java 21 ｜ `1.20.1`：Minecraft 1.20.1 · Forge 47.3.0 · Java 17 ｜ `26.1.2`：Minecraft 26.1.2 · NeoForge 26.1.2.130 · Java 25'),
    ('## 双版本维护', '## 三版本维护'),
    ('**不追 main 的每个小版本** —— main 一天可能发 3~4 版，双版本逐个跟进不可持续。',
     '**不追 1.21.1 的每个小版本** —— 1.21.1 一天可能发 3~4 版，三版本逐个跟进不可持续。'),
    ('改动平台差异文件时，**两个分支要同时改** —— 这是双版本维护的主要人工成本。',
     '改动平台差异文件时，**1.21.1 与 1.20.1 要同时改** —— 这是多版本维护的主要人工成本（26.1.2 差异更大，按批移植）。'),
], '#495')

# ── 版本号 ──
p = ROOT + 'gradle.properties'
raw = io.open(p, encoding='utf-8', newline='').read()
crlf = '\r\n' in raw
s = raw.replace('\r\n', '\n')
if 'mod_version=0.2.199' in s:
    s = s.replace('mod_version=0.2.199', 'mod_version=0.2.200', 1)
    io.open(p, 'w', encoding='utf-8', newline='').write(s.replace('\n', '\r\n') if crlf else s)
    print('v 版本号 → 0.2.200')
else:
    print('- 版本号已是 0.2.200 或未匹配')
