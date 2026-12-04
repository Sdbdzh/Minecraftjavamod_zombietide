# -*- coding: utf-8 -*-
"""设置页实时刷新状态机验证：复刻 render() 的判定逻辑"""

CATS = ["PLAYER", "VILLAGER", "SPAWN", "WORLD", "WARNING", "HUD", "ATMO", "LOG"]
OP_ONLY = {"PLAYER", "VILLAGER", "SPAWN", "WORLD", "WARNING", "LOG"}


def cat_visible(cat, can_world):
    return can_world or cat in ("HUD", "ATMO")


def visible_cats(can_world):
    return [c for c in CATS if cat_visible(c, can_world)]


def rows_of(cat, can_world, cfg):
    """返回该分类当前应有的「行签名」列表（用字符串近似 record 值比较）"""
    if cat in OP_ONLY:
        return [] if not can_world else [f"{cat}-{i}" for i in range(9)]
    if cat == "LOG":
        return [] if not can_world else [f"LOG-{i}" for i in range(3)]
    if cat == "ATMO":
        n = 5 if cfg["atmo"] else 1
        return [f"ATMO-{i}" for i in range(n)]
    # HUD：按权限/列表开关变化
    if not cfg["hudEnabled"]:
        return ["HUD-1"]
    base = ["HUD-1", "HUD-3", "HUD-14", "HUD-15", "HUD-16", "HUD-5", "HUD-6", "HUD-7"]  # 8 项本机
    if can_world:
        base = base + ["HUD-13"]                       # 村民列表开关（OP）
        if cfg["villagerListEnabled"]:
            base = base + ["HUD-4", "HUD-8", "HUD-9", "HUD-10", "HUD-11", "HUD-12"]
    elif cfg["villagerListEnabled"]:
        base = base + ["HUD-4", "HUD-8", "HUD-9", "HUD-10", "HUD-12"]  # 普通玩家：无开关/无距离
    return base


class Screen:
    def __init__(self, can_world, tab, cfg):
        self.can_world = can_world
        self.tab = tab
        self.cfg = dict(cfg)
        self.built_rows = rows_of(tab, can_world, self.cfg)
        self.built_can = can_world
        self.rebuilds = 0

    def rebuild(self):
        self.built_rows = rows_of(self.tab, self.can_world, self.cfg)
        self.built_can = self.can_world
        self.rebuilds += 1

    def resolve_initial(self):
        if cat_visible(self.tab, self.can_world):
            return self.tab
        v = visible_cats(self.can_world)
        return v[0] if v else "HUD"

    def render(self):
        """返回 (是否重建, 是否回退)"""
        permission_changed = self.can_world != self.built_can
        rows_changed = rows_of(self.tab, self.can_world, self.cfg) != self.built_rows
        if not (permission_changed or rows_changed):
            return False, False
        rolled = False
        if not cat_visible(self.tab, self.can_world):
            self.tab = self.resolve_initial()
            rolled = True
        self.rebuild()
        return True, rolled


CFG = dict(hudEnabled=True, atmo=True, villagerListEnabled=False)
checks = []


def chk(name, cond, detail=""):
    checks.append((name, cond, detail))


# 场景 1：OP 在 HUD 页被 deop（列表关）→ 重建，不回退
s = Screen(True, "HUD", CFG)
s.can_world = False
r, roll = s.render()
chk("S1 OP→普通 HUD页：重建", r is True)
chk("S1 不回退", roll is False)
chk("S1 项数 15→8", len(s.built_rows) == 8, f"{len(s.built_rows)}")

# 场景 2：OP 在 HUD 页被 deop（列表开）→ 重建，普通玩家 13 项
s = Screen(True, "HUD", dict(CFG, villagerListEnabled=True))
s.can_world = False
r, roll = s.render()
chk("S2 列表开被deop：重建", r is True)
chk("S2 项数 15→13", len(s.built_rows) == 13, f"{len(s.built_rows)}")
chk("S2 不含开关/距离", "HUD-13" not in s.built_rows and "HUD-11" not in s.built_rows)

# 场景 3：OP 在 PLAYER 页被 deop → 回退到 HUD
s = Screen(True, "PLAYER", CFG)
s.can_world = False
r, roll = s.render()
chk("S3 PLAYER页被deop：重建", r is True)
chk("S3 回退到 HUD", s.tab == "HUD", s.tab)
chk("S3 回退后行正确", s.built_rows == rows_of("HUD", False, CFG))

# 场景 4：普通玩家在 HUD 页被 op → 重建，项数增加
s = Screen(False, "HUD", CFG)
s.can_world = True
r, roll = s.render()
chk("S4 普通→OP：重建", r is True)
chk("S4 项数 8→9", len(s.built_rows) == 9, f"{len(s.built_rows)}")

# 场景 5：OP 在别处改村民列表开关 → 广播同步 → 重建
s = Screen(True, "HUD", CFG)
s.cfg["villagerListEnabled"] = True       # 服务端广播后的新配置
r, roll = s.render()
chk("S5 外部改列表开：重建", r is True)
chk("S5 项数 9→15", len(s.built_rows) == 15, f"{len(s.built_rows)}")

# 场景 6：无变化 → 不重建
s = Screen(True, "HUD", CFG)
r, roll = s.render()
chk("S6 无变化不重建", r is False)

# 场景 7：普通玩家在 HUD 页，OP 关列表 → 行集合变化 → 重建
s = Screen(False, "HUD", dict(CFG, villagerListEnabled=True))
s.cfg["villagerListEnabled"] = False
r, roll = s.render()
chk("S7 普通玩家列表被关：重建", r is True)
chk("S7 项数 13→8", len(s.built_rows) == 8, f"{len(s.built_rows)}")

# 场景 8：OP 在 PLAYER 页被 op 到更高等级（canWorld 不变）→ 不重建
s = Screen(True, "PLAYER", CFG)
r, roll = s.render()
chk("S8 权限等级内部变化(仍OP)：不重建", r is False)

# 场景 9：被 deop 后又被 op（PLAYER 页已回退到 HUD）→ 重建但停在 HUD
s = Screen(True, "PLAYER", CFG)
s.can_world = False
s.render()                                # 回退到 HUD
s.can_world = True
r, roll = s.render()
chk("S9 重新op：重建", r is True)
chk("S9 停留在 HUD（不自动跳回 PLAYER）", s.tab == "HUD", s.tab)

# 场景 10：ATMO 页关闭氛围总开关 → 行集合变化 → 重建
s = Screen(True, "ATMO", CFG)
s.cfg["atmo"] = False
r, roll = s.render()
chk("S10 ATMO关总开关：重建", r is True)
chk("S10 项数 5→1", len(s.built_rows) == 1, f"{len(s.built_rows)}")

bad = [c for c in checks if not c[1]]
print(f"共 {len(checks)} 项断言")
for name, ok, detail in checks:
    print(f"  {'PASS' if ok else 'FAIL'}  {name}" + (f"  [{detail}]" if detail and not ok else ""))
print()
print("PASS: 全部通过" if not bad else f"FAIL: {len(bad)} 项失败")
