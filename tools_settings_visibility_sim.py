# -*- coding: utf-8 -*-
"""设置页条件可见性验证：复刻 visibleRowsFor 的三段逻辑"""


def visible(rows, can_world, cfg):
    out, skip = [], False
    for row in rows:
        kind, key, req_op, pred = row[0], row[1], row[2], row[3]
        row_op = row[4] if len(row) > 4 else False
        if kind == "section":
            skip = req_op and not can_world
            if skip:
                continue
            out.append((kind, key))
            continue
        if skip:
            continue
        if row_op and not can_world:      # 【v0.2.157】行级 OP 专属
            continue
        if kind == "opt" and pred and not pred(cfg):
            continue
        out.append((kind, key))
    # 空分区剪枝
    res = []
    for i, r in enumerate(out):
        if r[0] == "section":
            alive = False
            for j in range(i + 1, len(out)):
                if out[j][0] == "section":
                    break
                if out[j][0] == "opt":
                    alive = True
                    break
            if not alive:
                continue
        res.append(r)
    return res


def n_opt(rows):
    return sum(1 for k, _ in rows if k == "opt")


def secs(rows):
    return [k for t, k in rows if t == "section"]


def C(**kw):
    d = dict(playerHordeEnabled=True, playerIntervalRandom=False, playerCountRandom=False,
             villagerHordeEnabled=True, villagerIntervalRandom=False, villagerCountRandom=False,
             screamerEnabled=True, blockSleep=True, debtMode="cumulative",
             warningEnabled=True, villagerListEnabled=False, hudEnabled=True, atmo=True)
    d.update(kw)
    return d


# ---------- PLAYER ----------
P_ON = lambda c: c["playerHordeEnabled"]
P_FIX_I = lambda c: c["playerHordeEnabled"] and not c["playerIntervalRandom"]
P_RND_I = lambda c: c["playerHordeEnabled"] and c["playerIntervalRandom"]
P_FIX_C = lambda c: c["playerHordeEnabled"] and not c["playerCountRandom"]
P_RND_C = lambda c: c["playerHordeEnabled"] and c["playerCountRandom"]
PLAYER = [("section", "基础", False, None), ("opt", "启用", False, None),
          ("section", "节奏", False, None), ("opt", "间隔天数", False, P_FIX_I),
          ("opt", "随机间隔", False, P_ON), ("opt", "间隔min", False, P_RND_I),
          ("opt", "间隔max", False, P_RND_I),
          ("section", "规模", False, None), ("opt", "每次数量", False, P_FIX_C),
          ("opt", "随机数量", False, P_ON), ("opt", "数量min", False, P_RND_C),
          ("opt", "数量max", False, P_RND_C)]

print("=== PLAYER（全量 9 项）===")
for name, cfg in [("总开关关", C(playerHordeEnabled=False)),
                  ("开+固定+固定", C()),
                  ("开+随机间隔", C(playerIntervalRandom=True)),
                  ("开+随机间隔+随机数量", C(playerIntervalRandom=True, playerCountRandom=True))]:
    v = visible(PLAYER, True, cfg)
    print(f"  {name:22s} -> {n_opt(v):2d} 项  分区={secs(v)}")

# ---------- SPAWN ----------
S_ON = lambda c: c["screamerEnabled"]
SPAWN = [("section", "批次", False, None), ("opt", "tick", False, None),
         ("opt", "批量", False, None), ("opt", "村民批量", False, None),
         ("section", "范围", False, None), ("opt", "玩家半径", False, None),
         ("opt", "村民半径", False, None), ("opt", "最小距离", False, None),
         ("opt", "采样", False, None),
         ("section", "变种", False, None), ("opt", "尖啸者", False, None),
         ("opt", "冷却min", False, S_ON), ("opt", "冷却max", False, S_ON),
         ("opt", "距离权重", False, None), ("opt", "暗度权重", False, None),
         ("opt", "群系", False, None),
         ("section", "上限", False, None), ("opt", "全局上限", False, None)]
print("=== SPAWN（全量 14 项）===")
for name, cfg in [("尖啸开", C()), ("尖啸关", C(screamerEnabled=False))]:
    print(f"  {name:22s} -> {n_opt(visible(SPAWN, True, cfg)):2d} 项")

# ---------- WORLD ----------
W_SLEEP = lambda c: c["blockSleep"] and c["villagerHordeEnabled"]
W_CAP = lambda c: c["debtMode"] != "none"
WORLD = [("section", "生存", False, None), ("opt", "燃烧", False, None),
         ("opt", "禁睡", False, None), ("opt", "村民禁睡范围", False, W_SLEEP),
         ("section", "血债", False, None), ("opt", "模式", False, None),
         ("opt", "上限", False, W_CAP),
         ("section", "清理", False, None), ("opt", "消失秒数", False, None),
         ("section", "自然", False, None), ("opt", "屏蔽", False, None)]
print("=== WORLD（全量 7 项）===")
for name, cfg in [("全开", C()), ("禁睡关", C(blockSleep=False)),
                  ("血债none", C(debtMode="none")),
                  ("禁睡关+血债none", C(blockSleep=False, debtMode="none"))]:
    print(f"  {name:22s} -> {n_opt(visible(WORLD, True, cfg)):2d} 项")

# ---------- WARNING ----------
WARN_ON = lambda c: c["warningEnabled"]
WARNING = [("section", "开关", False, None), ("opt", "启用警告", False, None),
           ("opt", "标题", False, WARN_ON),
           ("section", "音频", False, None), ("opt", "触发音", False, WARN_ON),
           ("opt", "清晨", False, WARN_ON), ("opt", "四散", False, WARN_ON),
           ("opt", "BGM", False, WARN_ON), ("opt", "叫声", False, WARN_ON),
           ("section", "范围", False, None), ("opt", "村民范围", False, WARN_ON)]
print("=== WARNING（全量 8 项）===")
for name, cfg in [("开", C()), ("关", C(warningEnabled=False))]:
    v = visible(WARNING, True, cfg)
    print(f"  {name:22s} -> {n_opt(v):2d} 项  分区={secs(v)}")

# ---------- HUD ----------
HUD_ON = lambda c: c["hudEnabled"]
HUD_LIST = lambda c: c["hudEnabled"] and c["villagerListEnabled"]
HUD = [("note", "说明", False, None),
       ("section", "显示", False, None), ("opt", "启用HUD", False, None),
       ("opt", "粗体", False, HUD_ON), ("opt", "渐进红", False, HUD_ON),
       ("opt", "血债", False, HUD_ON), ("opt", "僵尸数", False, HUD_ON),
       ("opt", "村民粗体", False, HUD_LIST),
       ("section", "位置", False, None), ("opt", "X", False, HUD_ON),
       ("opt", "Y", False, HUD_ON), ("opt", "缩放", False, HUD_ON),
       ("opt", "村民X", False, HUD_LIST), ("opt", "村民Y", False, HUD_LIST),
       ("opt", "村民缩放", False, HUD_LIST),
       ("section", "村民列表", False, None), ("opt", "村民列表开关", False, HUD_ON, True),
       ("opt", "显示距离", False, HUD_LIST, True), ("opt", "最大数量", False, HUD_LIST)]
print("=== HUD（全量 15 项）===")
for name, cw, cfg in [("OP+列表开", True, C(villagerListEnabled=True)),
                      ("OP+列表关", True, C(villagerListEnabled=False)),
                      ("普通+列表关(默认)", False, C(villagerListEnabled=False)),
                      ("普通+列表开", False, C(villagerListEnabled=True)),
                      ("OP+HUD关", True, C(hudEnabled=False))]:
    v = visible(HUD, cw, cfg)
    print(f"  {name:22s} -> {n_opt(v):2d} 项  分区={secs(v)}")

# ---------- ATMO ----------
A_ON = lambda c: c["atmo"]
ATMO = [("section", "氛围", False, None), ("opt", "总开关", False, None),
        ("opt", "雾", False, A_ON), ("opt", "镜头", False, A_ON),
        ("opt", "闪烁", False, A_ON), ("opt", "红边", False, A_ON)]
print("=== ATMO（全量 5 项）===")
for name, cfg in [("开", C()), ("关", C(atmo=False))]:
    v = visible(ATMO, True, cfg)
    print(f"  {name:22s} -> {n_opt(v):2d} 项  分区={secs(v)}")

# ---------- 不变量断言 ----------
checks = []
def chk(name, cond):
    checks.append((name, cond))

chk("PLAYER 总开关关只剩1项", n_opt(visible(PLAYER, True, C(playerHordeEnabled=False))) == 1)
chk("PLAYER 全开固定模式5项", n_opt(visible(PLAYER, True, C())) == 5)
chk("PLAYER 随机间隔6项", n_opt(visible(PLAYER, True, C(playerIntervalRandom=True))) == 6)
chk("PLAYER 随机双开7项", n_opt(visible(PLAYER, True, C(playerIntervalRandom=True, playerCountRandom=True))) == 7)
chk("SPAWN 尖啸关12项", n_opt(visible(SPAWN, True, C(screamerEnabled=False))) == 12)
chk("WORLD 禁睡关6项", n_opt(visible(WORLD, True, C(blockSleep=False))) == 6)
chk("WORLD 血债none6项", n_opt(visible(WORLD, True, C(debtMode="none"))) == 6)
chk("WARNING 关只剩1项", n_opt(visible(WARNING, True, C(warningEnabled=False))) == 1)
chk("HUD 普通玩家列表关8项", n_opt(visible(HUD, False, C(villagerListEnabled=False))) == 8)
chk("HUD 普通玩家列表开13项(仅开关/距离OP专属)", n_opt(visible(HUD, False, C(villagerListEnabled=True))) == 13)
chk("HUD OP列表关9项", n_opt(visible(HUD, True, C(villagerListEnabled=False))) == 9)
chk("HUD OP列表开15项", n_opt(visible(HUD, True, C(villagerListEnabled=True))) == 15)
chk("HUD 总开关关只剩1项", n_opt(visible(HUD, True, C(hudEnabled=False))) == 1)
chk("ATMO 关只剩1项", n_opt(visible(ATMO, True, C(atmo=False))) == 1)
chk("PLAYER 总开关关无空分区残留", len(secs(visible(PLAYER, True, C(playerHordeEnabled=False)))) == 1)

bad = [n for n, ok in checks if not ok]
print()
if bad:
    print(f"FAIL: {len(bad)} 项不符 -> {bad}")
else:
    print(f"PASS: {len(checks)} 项不变量全部通过")
