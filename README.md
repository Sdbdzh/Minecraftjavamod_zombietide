![Zombie Tide](https://github.com/Sdbdzh/Minecraftjavamod_zombietide/blob/1.21.1/%E8%B5%84%E6%BA%90/Zombie%20Tide%E6%A0%87%E9%A2%98%E6%96%87%E5%AD%97/new/Zombie-Tide.png?raw=true)

# Zombie Tide（尸潮）

[![Build](https://github.com/Sdbdzh/Minecraftjavamod_zombietide/actions/workflows/build.yml/badge.svg)](https://github.com/Sdbdzh/Minecraftjavamod_zombietide/actions/workflows/build.yml)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20%7C%201.20.1%20%7C%2026.1.2-62b47a)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.x%20%7C%2026.1.x-ea8b1a)
![Forge](https://img.shields.io/badge/Forge-47.x-f16436)
![License](https://img.shields.io/badge/license-Apache--2.0-blue)

> **三版本** ｜ `1.21.1`：Minecraft 1.21.1 · NeoForge 21.1.265 · Java 21 ｜ `1.20.1`：Minecraft 1.20.1 · Forge 47.3.0 · Java 17 ｜ `26.1.2`：Minecraft 26.1.2 · NeoForge 26.1.2.130 · Java 25

一个受《7 Days to Die》启发的周期性尸潮模组：每隔一段时间，成群的僵尸会在黄昏锁定你（或村民）穷追不舍；撑到日出它们会退散，没清掉的会变成下一波额外的压力。

## 特性

- **周期性尸潮**：玩家尸潮与村民尸潮；间隔、数量、半径、分批节奏均可配置
- **血债系统**：上一波幸存的僵尸会累积到下一波（累积制 / 只记上波 / 不结转三种模式）
- **按生物群系生成**：沙漠→尸壳、沼泽→溺尸/僵尸、其他→僵尸，另有 5% 概率僵尸村民
- **完整警告**：清晨提醒、黄昏触发标题与警报、日出四散音效、波次背景音乐（波次进行中即播放；未波次时附近 64 格内有活跃尸潮僵尸也会播放）、僵尸出生叫声（可独立关闭）
- **游戏内设置页**：9 个分类（预设 / 玩家 / 村民 / 生成性能 / 世界规则 / 警告提示 / HUD / 氛围 / 日志，左侧竖排），支持搜索与滑块，改完点「应用 / 完成」才生效，带整页壁纸；普通玩家只看到 HUD / 氛围两页（除 HUD / 氛围外，其余 7 页仅 OP 2+ / 房主可见）；左下角显示模组封面与当前运行版本号
- **HUD**：左上角 `DAY X`，可显示附近村民的尸潮信息
- **管理命令**：`/zombietide`（OP Level 2），详见《设计文档》

### 版本支持状态

| 状态 | 分支 / 版本 | 说明 |
|------|------------|------|
| **主力维护** | `1.21.1` · Minecraft 1.21.1 | 全部功能开发与 bug 修复在此进行，新功能先进这里 |
| **维护** | `1.20.1` · Minecraft 1.20.1 | 功能与 1.21.1 对齐，随 1.21.1 同步（Forge 工具链） |
| **移植维护** | `26.1.2` · Minecraft 26.1.2 | 已完整移植（NeoForge 26.1.x / Java 25）。血月与日月渲染已实测正常（2026-12-18 更正：此前「原版不渲染日月」为旧存档异常，新建存档日月/血月均正常） |

> 版本号三个分支统一（当前 `0.2.205`），产物名含 Minecraft 版本，互不混用。

## 环境要求

| 分支 | Minecraft | 加载器 | Java | 产物文件名 |
|------|-----------|--------|------|------------|
| `1.21.1` | 1.21.1 | NeoForge 21.1.265（21.1.x） | 21 | `enik_zombietide-neoforge-1.21.1-<版本号>.jar`¹ |
| `1.20.1` | 1.20.1 | Forge 47.3.0（47.x） | 17 | `enik_zombietide-forge-1.20.1-<版本号>.jar` |
| `26.1.2` | 26.1.2 | NeoForge 26.1.2.130（26.1.x） | 25 | `enik_zombietide-neoforge-26.1.2-<版本号>.jar` |

> ¹ 产物命名规范（`<modid>-<loader>-<mcver>-<ver>[-fN].jar`）自 v0.2.197 起生效。
> **在此之前发布的 Release 资产沿用旧名**（如 v0.2.197 的 `enik_zombietide-0.2.197.jar`），
> 下载旧版本时请以该 Release 页面的实际文件名为准。

## 维护

三版本的开发/同步/移植/发布流程见 **[docs/MAINTENANCE.md](docs/MAINTENANCE.md)**。

## 安装

从 [Releases](https://github.com/Sdbdzh/Minecraftjavamod_zombietide/releases) 下载最新 jar，或自行构建。

1. 按版本安装加载器：**1.21.1 + NeoForge 21.1.x**、**1.20.1 + Forge 47.x** 或 **26.1.2 + NeoForge 26.1.x**（各版功能一致，各自独立分支构建）；
2. 把对应 jar 放进 `.minecraft/mods/`（1.21.1 是 `enik_zombietide-neoforge-1.21.1-<版本号>.jar`，1.20.1 是 `enik_zombietide-forge-1.20.1-<版本号>.jar`，26.1.2 是 `enik_zombietide-neoforge-26.1.2-<版本号>.jar`，**别混用**）；
3. 启动游戏。先到 **选项 → 控制 → 按键绑定 → 「尸潮」分类**，给「打开尸潮设置」绑定一个按键（**默认未绑定**）；进入存档后按该键打开设置界面。

## 构建

`1.21.1` 分支需要 **JDK 21**，`26.1.2` 分支需要 **JDK 25**（`1.20.1` 为 JDK 17）。若系统默认 `java` 不匹配，任选一种方式指定：

- **环境变量**（推荐，CI 走这条）：`JAVA_HOME=/path/to/jdk-21`
- **用户级 Gradle 配置**（不改仓库文件）：在 `~/.gradle/gradle.properties` 中写 `org.gradle.java.home=/path/to/jdk-21`

```sh
# Windows
gradlew.bat build

# Linux / macOS
./gradlew build
```

产物名格式：`enik_zombietide-<loader>-<MC 版本>-<版本号>[-fN].jar`

| 分支 | 产物示例 |
|------|----------|
| `1.21.1` | `enik_zombietide-neoforge-1.21.1-0.2.197.jar` |
| `1.20.1` | `enik_zombietide-forge-1.20.1-0.2.197.jar` |
| 1.20.1 独有 bug 修复后 | `enik_zombietide-forge-1.20.1-0.2.197-f1.jar` |

- **`loader` + `mcver` 都写进文件名** —— 玩家下载时不会装错版本；
- **`-fN` 只在「1.20.1 独有 bug」修复时出现**（`gradle.properties` 的 `jar_suffix` 变量），
  **不影响 `mod_version`** —— 玩家看到的版本号始终是纯数字；
- 1.21.1 分支不出现 `-fN`（主版本修复直接升 `mod_version`）。

> 版本号只有一个来源：`gradle.properties` 的 `mod_version`。它同时决定 jar 文件名、`neoforge.mods.toml` 的 version 和设置页左下角显示的「版本号」，**不要在别处手写版本号**。

### 构建 1.20.1（Forge）版本

1.20.1 在独立分支，构建配置与 1.21.1 不同，**必须用 JDK 17 + Gradle 8.8**（ForgeGradle 6 不兼容 Gradle 9）：

```bash
git checkout 1.20.1
export JAVA_HOME=/path/to/jdk-17        # 1.20.1 的 Java 要求是 17
./gradlew build
```

如果 Gradle 自动探测不到 JDK 17，加参数显式指定：

```bash
./gradlew build -Porg.gradle.java.installations.paths=/path/to/jdk-17
```

产物：`build/libs/enik_zombietide-forge-1.20.1-<版本号>.jar`（MC 版本段来自 `build.gradle` 的 `archivesName = mod_id-forge-minecraft_version`，不是 reobfJar 自动加的）。

> 少数网络环境下 `maven.minecraftforge.net` 的证书校验会失败，此时加 `-Dnet.minecraftforge.gradle.check.certs=false`（仅本机临时，不要写进仓库）。

> ⚠️ **不要**把 `org.gradle.java.home` 写进仓库的 `gradle.properties` —— 那是本机绝对路径，会让别人 clone 后构建直接失败。

## 三版本维护

本仓库同时维护三个 Minecraft 版本，策略是**一条开发线 + 跟随/移植分支**：

| 分支 | 角色 | 更新方式 |
|------|------|----------|
| `1.21.1` | **唯一开发线**：新功能、重构、修复都在这里 | 高频小步提交 |
| `1.20.1` | **里程碑分支**：定期从 1.21.1 同步，不单独开发新功能 | 月度同步 + 紧急热修 |
| `26.1.2` | **移植分支**：完整移植（渲染/持久化/API 差异大），按批人工同步 | 批次移植 + 技术预览发布 |

1.20.1 的定位是「玩法稳定、与 1.21.1 对齐的长期支持版」，**不追 1.21.1 的每个小版本** —— 1.21.1 一天可能发 3~4 版，三版本逐个跟进不可持续。

### 同步节奏

| 触发条件 | 动作 | 预计耗时 |
|----------|------|----------|
| **常规**：每 3~4 周（约 100 个提交） | 全量同步 | 20 分钟 |
| **紧急**：崩溃 / 存档损坏 / 玩法硬伤 | 单个提交手动移植 | 10 分钟 |
| **新功能** | 不同步 | — |

### 什么时候同步

**不用记时间**，随时跑一条命令看状态：

```bash
python tools/check_sync.py
```

输出示例：

```
上次同步 : 2026-12-12T20:36:30  (1.21.1 @ 013227a)
1.21.1 领先: 12 个提交

【共享文件】0 个内容不同 → sync_shared.py 自动覆盖，零人工

【差异文件】5 个在 1.21.1 侧有改动 → 需要人工适配
    ! client/ZombietideAtmosphere.java     +2/-3
    ! network/ModMessages.java             +1/-1
    ...

结论：可以同步（5 个差异文件，约 15 分钟）。
```

判断依据是**差异文件的改动量**，不是时间 —— 因为 50 个提交可能全是文档（零成本），也可能全是网络层重构（很疼）。

### 同步流程

```bash
# 0. 前置：切分支 + 确认工作区干净（有未提交改动会被覆盖丢失）
git checkout 1.20.1
git status                    # 必须干净

# 1. 看状态：该不该同步、要动哪几个文件（约 5 秒）
python tools/check_sync.py

# 2. 共享实现从 1.21.1 自动取（清单外那 23 个文件）
python tools/sync_shared.py --dry-run   # 先看会改哪些
python tools/sync_shared.py             # 实际同步（Java + 资源），并写入 last_sync.txt 锚点

# 3. 编译验证
./gradlew build --no-daemon \
  -Dnet.minecraftforge.gradle.check.certs=false \
  -Porg.gradle.java.installations.paths=/path/to/jdk-17

# 4. 编译报错 = 某个共享文件里混入了平台 API 调用
#    → 手动改那几行
#    → 把该文件加入 tools/platform_diff.txt
#    ⚠️ 手工加进清单的条目，不要再跑 gen_diff_list.py（它全量重扫，会覆盖手工修改）

# 5. 提交并推送
git add -A && git status --porcelain   # 确认没有意外文件（如 run1201/）
git commit -m "sync(1.20.1): 同步 1.21.1 的功能与修复"
git push origin 1.20.1
```

### 发包（仅在明确需要发布时）

```bash
# jar_suffix 留空 = 常规同步版；-fN = 1.20.1 独有补丁版（见下方「版本号」）
./gradlew build --no-daemon -Dnet.minecraftforge.gradle.check.certs=false \
  -Porg.gradle.java.installations.paths=/path/to/jdk-17

# 示例：0.2.220 常规同步
git tag -a v0.2.220-forge -m "Minecraft 1.20.1 移植版"
GIT_SSL_NO_VERIFY=1 git push origin v0.2.220-forge

gh release create v0.2.220-forge build/libs/enik_zombietide-forge-1.20.1-0.2.220.jar \
  --title "v0.2.220-forge — Minecraft 1.20.1 移植（Forge 47.x）" \
  --notes-file <说明.md> \
  --latest=false        # Latest 只留给 1.21.1
```

> 说明里必须注明「**未做玩家实机测试**」（如果确实没测），以及「存档与 1.21.1 不通用」。

### 平台差异文件

`tools/platform_diff.txt` 列出**有 API 差异、需要独立维护的文件**（附件、网络、事件注册、渲染等）。

清单之外的文件是**共享实现**，同步时直接从 1.21.1 覆盖。改动平台差异文件时，**1.21.1 与 1.20.1 要同时改** —— 这是多版本维护的主要人工成本（26.1.2 差异更大，按批移植）。

### 版本号

1.20.1 的 `mod_version` **与 1.21.1 同号且纯数字**（如 `0.2.205`）。

- **1.20.1 独有 bug** 修复 → `gradle.properties` 设 `jar_suffix=-f1`（再补递增 `-f2`），
  **只改文件名，不改版本号**；
- 1.21.1 发新版后同步 → `jar_suffix` 归零。

产物区分靠文件名里的 `loader` 段与 `-fN`，玩家看到的版本号始终与 1.21.1 一致。

### 紧急修复的移植

```bash
git checkout 1.21.1          # 先在 1.21.1 修好、提交、推送
git checkout 1.20.1
git cherry-pick <hash>       # 纯逻辑改动通常零冲突
# 冲突 → 只改 API 适配那几行
```

### 部署

两个分支的 jar 名都带 MC 版本号（`enik_zombietide-neoforge-1.21.1-<版本号>.jar` / `enik_zombietide-forge-1.20.1-<版本号>.jar`）。

**换 jar 时必须先删 mods 目录里的旧 jar** —— mod id 相同，同时存在会 Duplicate mod 崩溃。

## 文档

- [玩法说明](玩法说明.md) —— 面向玩家：玩法、设置、常见问题
- [管理员手册](管理员手册.md) —— 面向服主 / OP：命令速查、推荐配置、故障排查
- [设计文档](设计文档.md) —— 面向开发者：代码结构、内部机制、命令与调参
- [版本历史](版本历史.md) —— 每个版本做了什么
- [尸潮生命周期全解析](尸潮生命周期全解析.md) —— 一次完整尸潮的时间线

## 项目结构

```
src/main/java/com/enik/zombietide/
├── EnikZombietide.java      # 主类 / 注册入口
├── attachments/             # 玩家 / 村民尸潮数据附件
├── client/                  # HUD、设置界面、客户端事件
├── config/                  # 配置 record、SavedData、客户端 HUD 配置
├── horde/                   # 计时、刷怪、警告、BGM 调度、僵尸 AI
├── mixin/                   # 白天燃烧开关 + 僵尸转化保留尸潮身份 + 血月月亮染色
├── network/                 # 配置 / 状态同步
├── server/                  # 命令、服务端事件
└── sound/                   # 自定义音效注册
```

## 作者

Sdbdzh（Enik）

## 许可

[Apache License 2.0](LICENSE) —— 代码、美术与音频素材均适用。

你可以自由使用、修改、分发本模组，包括收录进整合包与商业用途，只需满足：

- 保留版权声明与 `LICENSE` 文件
- 修改过的文件注明改动
- 若原作品含 `NOTICE` 文件，需一并保留

> 本模组按「现状」提供，不含任何担保。详见 [LICENSE](LICENSE) 第 7、8 节。
