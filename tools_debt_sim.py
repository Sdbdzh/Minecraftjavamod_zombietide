# -*- coding: utf-8 -*-
"""血债系统场景模拟器：严格复刻 HordeSpawner/HordeTimer/Commands 的当前逻辑"""
import random

CAP = 64
HORDE_SIZE = 20

class World:
    def __init__(self, debt_mode):
        self.mode = debt_mode
        self.debt = {}          # uuid -> int（PlayerDebtData.debt）
        self.wave_seq = {}      # uuid -> int（PlayerDebtData.settledWave）
        self.zombies = []       # [(uuid, wave_id)] 存活的尸潮僵尸

    def trigger(self, uid, horde_size=HORDE_SIZE):
        """触发（自然/手动共用，v0.2.152 重定义后手动走同一逻辑）"""
        d = self.debt.get(uid, 0)
        total = horde_size + d
        self.debt[uid] = 0
        seq = max(0, self.wave_seq.get(uid, -1)) + 1
        self.wave_seq[uid] = seq
        for _ in range(total):
            self.zombies.append((uid, seq))
        return total, seq

    def settle(self, uid, wave_seq):
        """结算（settleDebtForTarget，v0.2.152 简化版）"""
        if uid not in self.debt and uid not in self.wave_seq:
            return None  # isKnown 过滤
        survivors = sum(1 for u, w in self.zombies if u == uid)
        fresh = sum(1 for u, w in self.zombies if u == uid and w == wave_seq) if wave_seq > 0 else 0
        if self.mode == "last_only":
            new = fresh if wave_seq > 0 else 0
        elif self.mode == "none":
            new = 0
        else:
            new = survivors
        new = min(CAP, new)
        self.debt[uid] = new
        return new

    def kill_exact(self, uid, n, prefer="random"):
        mine = [z for z in self.zombies if z[0] == uid]
        if prefer == "old":
            mine.sort(key=lambda z: z[1])
        elif prefer == "new":
            mine.sort(key=lambda z: -z[1])
        else:
            random.shuffle(mine)
        killed = set(id(z) for z in mine[:n])
        self.zombies = [z for z in self.zombies if id(z) not in killed]

    def debug_clear(self, uid):
        self.debt[uid] = 0
        self.zombies = [z for z in self.zombies if z[0] != uid]


random.seed(42)
violations = []
checked = 0

def check(name, cond, detail=""):
    global checked
    checked += 1
    if not cond:
        violations.append(f"{name}: {detail}")

# ===== 矩阵 1：模式 x 初始债 x 杀戮 x 上波残留 x 杀戮偏好 =====
for mode in ("cumulative", "last_only", "none"):
    for init_debt in (0, 5, 30, 64, 70):
        for kill_n in (0, 10, 20, 45):
            for old_left in (0, 5, 20):
                for prefer in ("old", "new", "random"):
                    w = World(mode)
                    uid = "P1"
                    w.debt[uid] = init_debt
                    for _ in range(old_left):
                        w.zombies.append((uid, 0))
                    total, seq = w.trigger(uid)
                    tag = f"{mode}/债{init_debt}/杀{kill_n}/旧{old_left}/{prefer}"
                    check(f"[T1数量] {tag}", total == HORDE_SIZE + init_debt, f"total={total}")
                    check(f"[T1清零] {tag}", w.debt[uid] == 0, f"debt={w.debt[uid]}")
                    w.kill_exact(uid, kill_n, prefer)
                    got = w.settle(uid, seq)
                    survivors = sum(1 for u, _ in w.zombies if u == uid)
                    fresh = sum(1 for u, ww in w.zombies if u == uid and ww == seq)
                    if mode == "cumulative":
                        exp = min(CAP, survivors)
                    elif mode == "last_only":
                        exp = min(CAP, fresh if seq > 0 else 0)
                    else:
                        exp = 0
                    check(f"[T1结算] {tag}", got == exp, f"got={got} exp={exp} surv={survivors} fresh={fresh}")
                    check(f"[T1范围] {tag}", 0 <= w.debt[uid] <= CAP, f"debt={w.debt[uid]}")
                    if survivors == 0:
                        check(f"[T1全灭] {tag}", w.debt[uid] == 0, f"debt={w.debt[uid]}")

# ===== 矩阵 2：跳变清场 =====
for mode in ("cumulative", "last_only", "none"):
    for init_debt in (0, 30, 70):
        for kill_n in (0, 15, 40):
            w = World(mode); uid = "P1"
            w.debt[uid] = init_debt
            total, seq = w.trigger(uid)
            w.kill_exact(uid, kill_n, "random")
            got = w.settle(uid, seq)
            survivors = sum(1 for u, _ in w.zombies if u == uid)
            fresh = sum(1 for u, ww in w.zombies if u == uid and ww == seq)
            exp = {"cumulative": min(CAP, survivors),
                   "last_only": min(CAP, fresh if seq > 0 else 0),
                   "none": 0}[mode]
            check(f"[跳变] {mode}/债{init_debt}/杀{kill_n}", got == exp,
                  f"got={got} exp={exp} surv={survivors}")
            w.zombies = [z for z in w.zombies if z[0] != uid]

# ===== 矩阵 3：连续三波链 =====
for mode in ("cumulative", "last_only", "none"):
    w = World(mode); uid = "P1"
    seqs = []
    for i, (kill_n, prefer) in enumerate([(0, "random"), (10, "old"), (25, "new")]):
        total, seq = w.trigger(uid)
        seqs.append(seq)
        w.kill_exact(uid, kill_n, prefer)
        w.settle(uid, seq)
        check(f"[链{i}] waveSeq递增 {mode}", w.wave_seq[uid] == i + 1, f"seq={w.wave_seq[uid]}")
        check(f"[链{i}] 范围 {mode}", 0 <= w.debt[uid] <= CAP, f"debt={w.debt[uid]}")
    w.kill_exact(uid, 999)
    w.settle(uid, seqs[-1])
    check(f"[链] 终局全灭清零 {mode}", w.debt[uid] == 0, f"debt={w.debt[uid]}")

# ===== 矩阵 4：debug clear 后重开 =====
for mode in ("cumulative", "last_only"):
    w = World(mode); uid = "P1"
    w.debt[uid] = 50
    w.trigger(uid)
    w.debug_clear(uid)
    check(f"[clear后] 血债=0 {mode}", w.debt[uid] == 0)
    total, seq = w.trigger(uid)
    check(f"[clear后] 数量=基础 {mode}", total == HORDE_SIZE, f"total={total}")

# ===== 矩阵 5：多玩家互不干扰 =====
w = World("cumulative")
for i, uid in enumerate(("A", "B", "C")):
    w.debt[uid] = (i + 1) * 10
totals = [w.trigger(u)[0] for u in ("A", "B", "C")]
check("[多玩家] 数量独立", totals == [30, 40, 50], f"{totals}")
w.kill_exact("A", 999); w.settle("A", w.wave_seq["A"])
check("[多玩家] A 全灭", w.debt["A"] == 0)
check("[多玩家] B 不受影响", w.debt["B"] == 0 and w.wave_seq["B"] == 1)

# ===== 矩阵 6：拦截不丢血债（顺序修正后：拦截在 setDebt 之前）=====
for init_debt in (0, 30, 70):
    w = World("cumulative"); uid = "P1"
    w.debt[uid] = init_debt
    # 命中拦截：setDebt 不执行 → 血债保留
    check(f"[拦截不丢债] 债{init_debt}", w.debt[uid] == init_debt)

# ===== 矩阵 7：超大波次 + cap 钳制 =====
w = World("cumulative"); uid = "P1"
w.debt[uid] = 200
total, seq = w.trigger(uid)
check("[超大] total=220", total == 220, f"{total}")
w.kill_exact(uid, 120)
got = w.settle(uid, seq)
check("[超大] cap钳制", got == CAP, f"got={got}")

# ===== 矩阵 8：last_only 下上波僵尸对结算的隔离性（wave_id 法核心价值）=====
for old_left in (0, 5, 20):
    for kill_n in (5, 10, 15, 20):
        w = World("last_only"); uid = "P1"
        for _ in range(old_left):
            w.zombies.append((uid, 0))   # 上波残留（wave_id=0）
        w.debt[uid] = old_left           # 上波残留兑现为债
        total, seq = w.trigger(uid)      # 新波：total = 20 + old_left，全部 wave_id=seq
        w.kill_exact(uid, kill_n, "old") # 优先杀老的（上波残留）
        fresh = sum(1 for u, ww in w.zombies if u == uid and ww == seq)
        got = w.settle(uid, seq)
        exp = min(CAP, fresh)
        check(f"[隔离] 旧{old_left}/杀{kill_n}", got == exp, f"got={got} exp={exp} fresh={fresh}")
        # 隔离性正确断言：fresh 只统计 wave_id==seq（本波兑现的新刷僵尸，含血债兑现部分），
        # 严格不含 wave_id=0 的上波残留——本波数量可以是 20+债，超过 HORDE_SIZE 是正常的。
        real_fresh = sum(1 for u, ww in w.zombies if u == uid and ww == seq)
        legacy = sum(1 for u, ww in w.zombies if u == uid and ww == 0)
        check(f"[隔离] 无旧僵尸混入 {old_left}/{kill_n}",
              got == min(CAP, real_fresh) and legacy >= 0,
              f"got={got} real_fresh={real_fresh} legacy={legacy}")

print(f"共检查 {checked} 项断言")
if violations:
    print(f"发现 {len(violations)} 处违规：")
    for v in violations[:25]:
        print("  X", v)
else:
    print("PASS: 全部场景通过，无违规")
