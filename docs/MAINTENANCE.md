# 维护手册（MAINTENANCE）

> 本文件是**三版本维护的唯一权威流程**。`MEMORY.md` 只保留铁律与索引，细节都在这里。
> 与代码冲突时以代码为准；流程变更请直接改本文件并提交。

---

## 0. 三版本定位

| 分支 | MC / Loader / Java | 定位 | 更新节奏 |
|---|---|---|---|
| `1.21.1`（默认） | 1.21.1 / NeoForge 21.1.x / 21 | **唯一开发线**（主干） | 功能完成即发 |
| `1.20.1` | 1.20.1 / Forge 47.x / 17 | 跟随线（工具可自动同步） | 滞后几天 |
| `26.1.2` | 26.1.2 / NeoForge 26.1.x / 25 | 移植线（人工，差异大） | 批次移植，Pre-release |

**目标**：功能**最终一致**，发布**解耦**。不追求实时一致。

---

## 1. 日常开发：只在 1.21.1 写

```bash
git checkout 1.21.1
# 开发 / 修 bug → commit → build → 部署测试
```

**必须遵守**

- 🔴 **主线只有 `1.21.1`**：修 bug / 加功能**默认只在 1.21.1 上做**。
  `1.20.1` / `26.1.2` **只有用户明确说「同步」时才动**（含文档、版本号、部署、提交）——**不要自动同步**。
- **1.20.1 独有 bug**：等用户指示后在该分支修，版本号用 `jar_suffix=-f1/-f2`，并在版本历史注明。
- **26.1.2 移植 / 独有 bug**：等用户指示后处理（按批移植或单独修）。

---

## 2. 同步 1.20.1（工具辅助，约 15 分钟）

工具在 `tools/`，仅覆盖 `1.21.1 ↔ 1.20.1`。

```bash
git checkout 1.20.1
git status                                   # 必须干净，否则会被覆盖
python tools/check_sync.py                   # 看：领先多少提交、几个差异文件/多少行
python tools/sync_shared.py --dry-run        # 预演
python tools/sync_shared.py                  # 实际同步共享实现（自动写入 last_sync.txt 锚点）
./gradlew build --no-daemon -Dnet.minecraftforge.gradle.check.certs=false    # JDK 17
```

**编译报错时**：说明某「共享文件」里混入了平台 API 调用。

1. 手动改那几行（通常是 import / 包路径 / 方法名）
2. 把该文件加进 `tools/platform_diff.txt`（以后该文件不自动覆盖）
3. **加进清单的条目不要再跑 `gen_diff_list.py`**（它全量重扫会覆盖手工条目）

**判断要不要现在同步**：`check_sync.py` 报告「差异文件数 + 行数」。全文档提交≈0 成本；涉及网络/渲染层就要预留时间。

---

## 3. 移植 26.1.2（人工，攒批）

**节奏**：攒 5–10 个议题，或出现影响玩法的 bug，或按月一次。**不要每个提交都追**。

**方法**：按文件对照搬运（**不要 `git merge 1.21.1`**，差异会导致大面积冲突）。

```bash
git checkout 26.1.2
git diff 1.21.1..26.1.2 -- src/main/java/com/enik/zombietide/horde/    # 看目标文件当前差异
# 手工把 1.21.1 的新逻辑搬到 26.1.2，保留 26.x API
./gradlew build --no-daemon -Porg.gradle.java.installations.paths=<ja25>  # JDK 25 + -Xmaxerrs 500
```

### 3.1 移植必查清单（编译不报错但会错的地方）

| # | 检查项 | 为什么 |
|---|---|---|
| 1 | GUI 颜色必须是 **`0xAARRGGBB`** | 26.x 直接读 alpha 位；6 位 RGB 会静默不画（本次踩坑：36 处颜色、HUD 文字/背景全不显示） |
| 2 | `blit` 的 **u/v 是像素**、必须带 `RenderPipelines`、位置与尺寸分开 | 11 参版 `blit(pipeline, tex, x, y, u, v, w, h, texW, texH, color)`；本次踩坑：僵尸脸 u/v 写成 0,0 取到透明区 |
| 3 | `SavedData` 必须 `SavedDataType` + Codec，**新字段记得进 Codec** | 漏字段 = 存档静默丢数据；`Codec.unboundedMap` 拼装时注意 `Map.copyOf` 不接受 null |
| 4 | NBT 用 `getIntOr/getLongOr/getStringOr/getCompoundOrEmpty`，**默认值要与旧 `get*` 一致** | 旧 `getInt` 默认 0、`getString` 默认空串 |
| 5 | **Mixin 注入点用 `javap` 校验 descriptor** | 编译期完全不校验；本次踩坑：`@Local(index=2)` 失效导致崩溃、`@ModifyArg` 必须用实例方法 handler |
| 6 | 输入事件是 `MouseButtonEvent` / `KeyEvent` / `CharacterEvent` 对象 | 旧 `(double x, double y, int button)` 已移除 |

### 3.2 移植完必做

- 把「这个功能在 26.x 改了什么」写进 `版本历史.md`（格式参考 §3.2.1 的 API 对照表）
- 部署到 `26.1.2-尸潮test` 并校验 jar 的 sha256
- 该批功能在 Release 说明里注明差异与已知问题

---

## 4. 发布

| 版本 | 时机 | 标记 | tag 惯例 |
|---|---|---|---|
| 1.21.1 | 功能完成即发 | **Latest** | `v<ver>` |
| 1.20.1 | 同步完、编译过 | 正常 | `v<ver>-forge`（1.20.1 独有修复：`v<ver>-forge-fN`） |
| 26.1.2 | 每批移植后 | **Pre-release** | `v<ver>-<mcver>` |

### 版本号规则（硬性）

**只升最后一段（patch）**：`0.2.199 → 0.2.200`。

- 修 bug、加功能、重构，**全部只动 patch 段**
- **不要**自动升 minor / major（`0.3.0`、`1.0.0`），除非用户明确要求
- 三版同号：改 `gradle.properties` 的 `mod_version` 一处，jar 名 / `neoforge.mods.toml` / 设置页自动派生
- 1.20.1 独有补丁不升版本号，用 `jar_suffix=-f1/-f2` 区分；对应 tag 为 `v<ver>-forge-f1/-f2`（首次/同步版为 `v<ver>-forge`）

```bash
# 三版同号（gradle.properties 的 mod_version 是唯一源）
gh release create v0.2.xxx build/libs/<jar> --target 1.21.1 --title "..." --notes-file notes.md
# 发完记得把 Latest 指回 1.21.1（GitHub 默认会把最后发布的设为 Latest）
gh release edit v0.2.xxx --latest
```

**只要用户没说「发包」，就不建 Release、不打 tag。**

---

## 5. 什么情况下停止维护某版

给 26.1.2 设止损线，触发任一条就降级为「冻结」（只修崩溃、不加功能）或停在最后可用版本：

- 单批移植的编译错误 **> 50 个**
- 需要重写的 mixin **≥ 2 个**
- 原版本身的阻塞性 bug 长期不修

> 参考：JEI / Sodium / Create-Fly 都维护一份 `Unsupported Versions` 清单，**不维护的版本直接列出来是常态**。不要为了「三版一致」把自己拖死。

---

## 6. 排查方法论（先做对照，再读代码）

**报告「XX 不显示 / 不生效」时的第一步：禁用全部模组复现。**

| 对照结果 | 结论 |
|---|---|
| 原版也异常 | **不是本模组**，记录为环境事实，不要往代码里查 |
| 只有本模组异常 | 再做 A/B：禁用单个 mixin / 逐项开关配置 |

**血泪案例（2026-12-13，2026-12-18 更正）**：花约 1 小时查 `fog.glsl`、`sky.fsh`、`EnvironmentAttributes` 找「月亮不渲染」，禁用全部模组后**旧存档**仍无日月 → 当时写成「原版 26.1.2 不渲染日月」。**但 2026-12-18 用户新建存档后日月正常、血月月亮染色也正常** → 该结论作废：只是旧存档异常（原因未查明），不是原版缺陷。教训：禁模组对照之后，**还要用新存档复核**，别把旧存档状态当成原版事实。

---

## 7. 环境事实（非代码可改）

- **2026-12-18 更正**：此前记录的「原版 26.1.2 不渲染日月」不成立——那是**旧存档**的异常现象（原因未查明）；新建存档中太阳/月亮渲染正常，血月月亮染色也正常生效。
- **雾压缩（26.1.2）**：2026-12-13 移植时曾停用（当时旧存档天空全黑，压缩后画面发黑，误判为 26.x 不支持）；**2026-12-19 已恢复**。26.x 的 `ViewportEvent.RenderFog` 不可取消，`setNear/FarPlaneDistance` 只改环境雾（`environmentalStart/End`）；等价实现是直接写 `FogData.renderDistanceStart = 8`、`renderDistanceEnd = R + (farForDrive(drive, R) − R) × intensity`（R = 视距块数；`FogRenderer.setupFog` 在事件前已填好 `[R−clamp(R/10,4,64), R]`）。`fog.glsl` 取环境雾（球面）与视距雾（柱面）的 `max`，d>8 后柱面压过环境；天空/云走独立的 `skyEnd`/`cloudEnd`，不受影响。唯一残留差异：26.x 为线性衰减，1.21.1 为 smoothstep（原版着色器，改不了）。
