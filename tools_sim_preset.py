# -*- coding: utf-8 -*-
"""v0.2.174 预设验证：难度 5 档 / 性能 3 档 / 默认匹配 / 自定义判定 / 互不干扰"""
import sys

ok = True
def chk(label, cond, detail=""):
    global ok
    print(f"{'✓' if cond else '✗'} {label}" + (f"  {detail}" if detail else ""))
    if not cond: ok = False

# 与 Java 一致的档位表
DIFF = {
    "EASY":     (8, 16, 4, 8, 10, 32, 192),
    "NORMAL":   (16, 32, 8, 16, 8, 48, 320),
    "ORDINARY": (32, 64, 16, 32, 7, 64, 512),
    "HARD":     (48, 96, 24, 48, 5, 96, 768),
    "EXTREME":  (64, 128, 32, 64, 3, 128, 1024),
}
PERF = {
    "LOW":  (300, 2, 1, 60),
    "MID":  (200, 4, 2, 120),
    "HIGH": (150, 6, 3, 160),
}

# 默认配置（ZombietideConfig.defaults()）
DEFAULT = {
    "playerMin": 32, "playerMax": 64, "villagerMin": 16, "villagerMax": 32,
    "interval": 7, "debtCap": 64, "globalCap": 512,
    "batchTick": 200, "batchSize": 4, "villagerBatchSize": 2, "spawnAttempts": 120,
}

def apply_difficulty(c, tier):
    pMin, pMax, vMin, vMax, interval, debtCap, globalCap = DIFF[tier]
    d = dict(c)
    d.update(playerMin=pMin, playerMax=pMax, villagerMin=vMin, villagerMax=vMax,
             interval=interval, debtCap=debtCap, globalCap=globalCap)
    return d

def apply_perf(c, tier):
    bt, bs, vbs, sa = PERF[tier]
    d = dict(c)
    d.update(batchTick=bt, batchSize=bs, villagerBatchSize=vbs, spawnAttempts=sa)
    return d

def current_difficulty(c):
    for t, v in DIFF.items():
        if (c["playerMin"], c["playerMax"], c["villagerMin"], c["villagerMax"],
            c["interval"], c["debtCap"], c["globalCap"]) == v:
            return t
    return None

def current_perf(c):
    for t, v in PERF.items():
        if (c["batchTick"], c["batchSize"], c["villagerBatchSize"], c["spawnAttempts"]) == v:
            return t
    return None

print("=== 场景 1：默认值落在「普通」+「中性能」===")
chk("默认难度 = ORDINARY（普通）", current_difficulty(DEFAULT) == "ORDINARY",
    f"实际 {current_difficulty(DEFAULT)}")
chk("默认性能 = MID（中性能）", current_perf(DEFAULT) == "MID", f"实际 {current_perf(DEFAULT)}")

print("\n=== 场景 2：五档难度递增 ===")
prev = None
for t in ["EASY", "NORMAL", "ORDINARY", "HARD", "EXTREME"]:
    c = apply_difficulty(DEFAULT, t)
    total = c["playerMax"] + c["villagerMax"]
    if prev is not None:
        chk(f"{t} 数量 ≥ 上一档", total >= prev, f"playerMax+villagerMax={total}")
    prev = total
chk("极限档最多在场 ≤ 256（含血债 128）", DIFF["EXTREME"][1] + DIFF["EXTREME"][5] <= 256,
    f"{DIFF['EXTREME'][1]}+{DIFF['EXTREME'][5]}")
chk("轻松档间隔最长", DIFF["EASY"][4] == 10 and DIFF["EXTREME"][4] == 3)

print("\n=== 场景 3：手动改参数 → 自定义 ===")
c = apply_difficulty(DEFAULT, "HARD")
c["playerMax"] = 77
chk("改了 playerMax → 难度变自定义", current_difficulty(c) is None, f"{current_difficulty(c)}")
chk("性能档不受影响", current_perf(c) == "MID", f"{current_perf(c)}")

print("\n=== 场景 4：两套预设互不干扰 ===")
c2 = apply_difficulty(DEFAULT, "EXTREME")
chk("切难度后性能参数不变", current_perf(c2) == "MID")
c3 = apply_perf(c2, "LOW")
chk("切性能后难度参数不变", current_difficulty(c3) == "EXTREME")
chk("切性能后数量不变", c3["playerMax"] == 128 and c3["villagerMax"] == 64)

print("\n=== 场景 5：切回「普通」恢复默认 ===")
c4 = apply_difficulty(c3, "ORDINARY")
c4 = apply_perf(c4, "MID")
chk("恢复难度 = ORDINARY", current_difficulty(c4) == "ORDINARY")
chk("恢复性能 = MID", current_perf(c4) == "MID")
chk("与默认完全一致", c4 == DEFAULT, "逐字段相等")

print("\n=== 场景 6：性能档不改变总数量 ===")
for t in PERF:
    c = apply_perf(DEFAULT, t)
    chk(f"{t} 不动数量", (c["playerMin"], c["playerMax"], c["villagerMin"], c["villagerMax"]) ==
        (32, 64, 16, 32))

print("\n" + ("PASS: 预设验证通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
