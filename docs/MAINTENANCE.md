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
# 开发 / 修 bug →（若动了配置字段）python tools/audit_config.py → commit → build → 部署测试
```

**必须遵守**

- 🔴 **主线只有 `1.21.1`**：修 bug / 加功能**默认只在 1.21.1 上做**。
  `1.20.1` / `26.1.2` **只有用户明确说「同步」时才动**（含文档、版本号、部署、提交）——**不要自动同步**。
- **1.20.1 独有 bug**：等用户指示后在该分支修，版本号用 `jar_suffix=-f1/-f2`，并在版本历史注明。
- **26.1.2 移植 / 独有 bug**：等用户指示后处理（按批移植或单独修）。
- 🔴 **版本号只升最后一段（patch），且只随代码改动升**：修 bug / 加功能 / 重构才 `mod_version +0.0.1`；
  **纯文档 / 工具 / 脚本改动不升版本号**（不加版本条目、不改 `mod_version`；需要记录时并入相邻条目补记）。
- **升版机械步骤一键化**：`python tools/bump_version.py bump <新版本> --summary "一句话"`
  （改 `mod_version` + 三份文档版本串 + 版本历史头部 / §2 速查行 / §3 条目骨架 / §5 产物行；只允许 patch+1，
  锚点不符不写文件）；补完条目 / 构建 / 提交后 `python tools/bump_version.py backfill <短hash>` 回填两处「见 git log」。
  `bump` 同时支持「上一版已发布」（§5 是「（已发布）」行）的再升版：保留发布行、在其上插新「（当前）」行。
- **配置字段改动自检**：新增 / 改动 `ZombietideConfig` 字段后跑 `python tools/audit_config.py`
  （五联体：record ↔ Codec ↔ TOML write/read ↔ 网络 ConfigCodec ↔ 语言键；漏一处直接 FAIL）。
- **提交前自检**：`python tools/audit_config.py`（配置 / 语言）+ `./gradlew build`（若动代码）→ 部署 `1.21.1-尸潮test` → commit & push。

---

## 2. 同步 1.20.1（工具辅助，约 15 分钟）

工具在 `tools/`，同步工具仅覆盖 `1.21.1 ↔ 1.20.1`。

```bash
git checkout 1.20.1
git status                                   # 必须干净，否则会被覆盖
python tools/check_sync.py                   # 看：领先多少提交、几个差异文件/多少行
python tools/sync_shared.py --dry-run        # 预演
python tools/sync_shared.py                  # 实际同步共享实现（自动写入 last_sync.txt 锚点）
./gradlew build -x test -Porg.gradle.java.installations.paths=<JDK17路径>    # JDK 17 toolchain（-D 传无效）
```

**编译报错时**：说明某「共享文件」里混入了平台 API 调用。

1. 手动改那几行（通常是 import / 包路径 / 方法名）
2. 把该文件加进 `tools/platform_diff.txt`（以后该文件不自动覆盖）
3. **加进清单的条目不要再跑 `gen_diff_list.py`**（它全量重扫会覆盖手工条目）

**判断要不要现在同步**：`check_sync.py` 报告「差异文件数 + 行数」。全文档提交≈0 成本；涉及网络/渲染层就要预留时间。

### 2.1 文档同步口径（`版本历史.md` 必须合并）

- **可直接 checkout**（`git checkout 1.21.1 -- <file>`）：`设计文档.md` `玩法说明.md` `管理员手册.md` `尸潮生命周期全解析.md`
  `docs/MAINTENANCE.md` 语言文件，与新增工具（`tools/bump_version.py` `tools/audit_config.py`）。
  1.20.1 的 `README.md` 与 1.21.1 同版，可一起 checkout。
- **`版本历史.md` 禁止 `git checkout 1.21.1 -- 版本历史.md` 整文件覆盖**——会冲掉分支专属内容：
  - 1.20.1：`| Commit |` 行里的 `（1.21.1）/ 1.20.1 同步 hash` 与 `移植` 标注
  - 26.1.2：上述同步标注 + `（1.21.1）/ 26.1.2 同步 hash`、7 条「26.1.2 移植」要点、`vX.Y.Z-26.1.2` 子条目、表头分支行
  - 做法：**以 1.21.1 最新版为底，逐条重贴本分支标注**（按 pair 替换并断言新旧各命中 1 处）
- 条目标题**不编号**（`### vX.Y.Z — 日期`）；正文引用条目写版本号（如「v0.2.169 条目」）。
- **同步后在最新版本条目回填本分支同步 hash**：加一条 docs 提交，把该条目 `| Commit |` 行写成
  `| Commit | 886a130（1.21.1）/ 1.20.1 同步 <sync-hash> |` 这种形式（26.1.2 同理写 `/ 26.1.2 同步 <sync-hash>`），
  提交信息 `docs(1.20.1): 版本历史 vX.Y.Z 条目回填 1.20.1 同步 hash <hash>`。
- 纯文档 / 工具同步：`mod_version` 不变、**不升版本号**、不加版本条目、**无需重构建 / 重部署**。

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
| 7 | **先确认 API 还在不在**（26.x 是重设计，不是改名） | 例：`BlockStateBase` 无 `is(Block)` → 用 `getBlock() == Blocks.WATER`；`MobSpawnType`→`EntitySpawnReason`；`moveTo`→`snapTo`；`putUUID`→`putString`/`contains`；`dimension().location()`→`identifier()`。用 javap / 反编译实证，别凭类名猜 |

### 3.2 移植完必做

- 把「这个功能在 26.x 改了什么」写进 `版本历史.md`（格式参考 `26.1.2` 分支 `v0.2.199-26.1.2` 条目的 API 对照表）
- **版本历史按 §2.1 合并**：26.1.2 专属标注 /「26.1.2 移植」要点 / `vX.Y.Z-26.1.2` 子条目全部保留；同步后在最新条目回填 `/ 26.1.2 同步 <sync-hash>`
- 26.1.2 的 `README.md` 是分支版（带「版本支持状态」表）：**只更新其中的版本号**，不要整文件 checkout 1.21.1 的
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
- **纯文档 / 工具 / 脚本改动不升版本号**（不加版本条目，可并入相邻条目补记）
- **不要**自动升 minor / major（`0.3.0`、`1.0.0`），除非用户明确要求
- 三版同号：改 `gradle.properties` 的 `mod_version` 一处，jar 名 / `neoforge.mods.toml` / 设置页自动派生
- 1.20.1 独有补丁不升版本号，用 `jar_suffix=-f1/-f2` 区分；对应 tag 为 `v<ver>-forge-f1/-f2`（首次/同步版为 `v<ver>-forge`）

**只要用户没说「发包」，就不建 Release、不打 tag。**

### 发布步骤

1. **校验三只 jar**：`sha256sum build/libs/*<ver>*.jar` 与三个测试实例里的文件逐一一致；
   jar 内 toml `version=0.2.xxx`；关键 marker 抽查（当批改动的类/语言键）
2. **建三个 Release**（`--target` 指向各自分支；26.1.2 加 `--prerelease`）
   - `v<ver>`（`--target 1.21.1`）→ `enik_zombietide-neoforge-1.21.1-<ver>.jar`
   - `v<ver>-forge`（`--target 1.20.1`）→ `enik_zombietide-forge-1.20.1-<ver>.jar`
   - `v<ver>-<mcver>`（`--target 26.1.2`）→ `enik_zombietide-neoforge-<mcver>-<ver>.jar`
   - 说明沿用前次口径：Forge 版带「⚠️ 未做 1.20.1 实机冒烟测试」；26.1.2 带「⚠️ 技术预览版」与平台适配说明；写清本版相对上次发布覆盖的版本段
3. **Latest 指回 1.21.1**（GitHub 会把最后发布的非预发布 Release 设为 Latest）并 API 复核：
   ```bash
   gh release edit v0.2.xxx --latest
   gh api repos/Sdbdzh/Minecraftjavamod_zombietide/releases/latest --jq .tag_name   # 应为 v0.2.xxx
   ```
   同时复核三个 Release 的 `isPrerelease` / `assets`。
4. **三线标记已发布**：各分支 `版本历史.md` §5 把 `0.2.xxx（当前）` 改为 `0.2.xxx（已发布）`，
   第三列改为「三版均已发布：`v<ver>` / `v<ver>-forge` / `v<ver>-<mcver>`（以 Release 为准）」，
   每个分支提交 `docs: 版本历史 §5 标记 v<ver> 三版已发布` 并推送
5. 再往后的 `tools/bump_version.py bump` 会自动识别 §5 的「（已发布）」行：保留它，并在其上插入新「（当前）」行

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
- **26.1.2 雾压缩已恢复（v0.2.205-26.1.2，`874e623`）**：26.x 的 `RenderFog` 不可取消，
  `setNearPlaneDistance/FarPlaneDistance` 只写**环境雾**（`environmentalStart/End`）——照搬 1.21.1 会让 8 格外全起雾（画面发黑），
  移植初期因此曾「临时停用」。正确做法是写**地形视距雾** `FogData.renderDistanceStart/End`：
  `renderDistanceStart = 8.0F`，`renderDistanceEnd = R + (targetFar − R) × k`（R = 原 `renderDistanceEnd` = 视距块数×16；
  `targetFar = farForDrive(fogDrive, R)`）——`ZombietideAtmosphere.onRenderFog` 已按此恢复。
  残留差异（原版着色器，改不了）：26.x `fog.glsl` 线性衰减 vs 1.21.1 smoothstep（同区间中点一致，近段略浓、远段略淡）。
