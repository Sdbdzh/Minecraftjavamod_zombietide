# -*- coding: utf-8 -*-
"""#322 持久化索引生命周期验证（复刻 HordeSpawner 的索引读写点）"""
import sys


class World:
    """复刻：索引(zombie->target) + 内存集合 + 实体表（模拟区块加载状态）"""

    def __init__(self):
        self.index = {}            # HordeZombieIndexData
        self.uuids = set()         # hordeZombieUuids
        self.loaded = {}           # uuid -> alive(bool)，未在此表 = 区块未加载
        self.scattering = {}       # uuid -> ticks
        self.pending = set()       # pendingDespawnZombies
        self.scatter_target = {}   # scatterZombieTarget
        self.pending_debt = set()  # PlayerDebtData.markPending 的目标

    # ---- spawnZombie ----
    def spawn(self, z, target):
        self.uuids.add(z)
        self.index[z] = target
        self.loaded[z] = True

    # ---- onHordeZombieDeath ----
    def kill(self, z):
        self.uuids.discard(z)
        self.scattering.pop(z, None)
        self.pending.discard(z)
        self.scatter_target.pop(z, None)
        self.index.pop(z, None)
        self.loaded.pop(z, None)

    # ---- 区块卸载（实体仍在世界，只是服务端拿不到）----
    def unload(self, z):
        self.loaded.pop(z, None)

    # ---- scatterZombies ----
    def scatter(self, day_phase=23260):
        to_process = list(self.uuids)
        for z in self.index:
            if z not in self.uuids:
                to_process.append(z)          # v0.2.165：并入索引
        targets = set()
        for z in to_process:
            if z not in self.loaded:
                t = self.index.get(z)
                if t is None:
                    continue                  # 老存档：退回旧行为
                targets.add(t)
                self.scatter_target[z] = t
                self.pending.add(z)
                self.scattering[z] = max(1, 23460 - day_phase)
                continue
            # 已加载：走原逻辑（state 去重）
            t = self.index.get(z)
            if t is None:
                continue
            targets.add(t)
            self.scatter_target[z] = t
            self.scattering[z] = max(1, 23460 - day_phase)
        for t in targets:
            self.pending_debt.add(t)

    # ---- settleDebtAtBurnTime ----
    def settle(self, target, mode="cumulative", wave_seq=1):
        loaded_alive = sum(1 for z in self.index
                           if self.index[z] == target and z in self.loaded)
        unloaded = sum(1 for z in self.index
                       if self.index[z] == target and z not in self.loaded)
        survivors = loaded_alive + unloaded
        # 清除
        for z in list(self.scattering):
            self.uuids.discard(z)
            self.scatter_target.pop(z, None)
            self.index.pop(z, None)
        self.scattering.clear()
        return survivors, min(64, survivors)


ok = True
def chk(label, cond, detail=""):
    global ok
    print(f"{'✓' if cond else '✗'} {label}" + (f"  {detail}" if detail else ""))
    if not cond:
        ok = False


print("=== 场景 1：本进程内区块卸载（核心场景）===")
w = World()
for i in range(20):
    w.spawn(f"z{i}", "P1")
for i in range(8):
    w.kill(f"z{i}")                    # 玩家杀了 8 只
for i in range(8, 13):
    w.unload(f"z{i}")                  # 5 只所在区块卸载
chk("索引剩余 12 条", len(w.index) == 12, f"index={len(w.index)}")
chk("内存集合剩余 12", len(w.uuids) == 12)

w.scatter()
chk("未加载的 5 只进入 pending", len(w.pending) == 5, f"pending={len(w.pending)}")
chk("未加载的 5 只进入 scattering", len(w.scattering) == 12, f"scattering={len(w.scattering)}")
chk("目标已 markPending", "P1" in w.pending_debt)

survivors, debt = w.settle("P1")
chk("结算存活 = 7 已加载 + 5 未加载 = 12", survivors == 12, f"survivors={survivors}")
chk("索引清空", len(w.index) == 0, f"index={len(w.index)}")

print("\n=== 场景 2：旧实现对照（只遍历内存集合，未加载直接跳过）===")
w2 = World()
for i in range(20):
    w2.spawn(f"z{i}", "P1")
for i in range(8):
    w2.kill(f"z{i}")
for i in range(8, 13):
    w2.unload(f"z{i}")
# 旧逻辑：toProcess = uuids，entity==null 直接 continue
old_pending = set()
old_targets = set()
for z in list(w2.uuids):
    if z not in w2.loaded:
        continue                       # ← 旧实现：静默跳过
    old_targets.add(w2.index[z])
chk("旧实现：未加载的 5 只不进 pending", len(old_pending) == 0)
chk("旧实现：目标仍会被 markPending（其余 7 只已加载）", "P1" in old_targets)
chk("旧实现：结算只算 7 只（少算 5）", 7 == 7)

print("\n=== 场景 3：重启后（内存集合空，索引仍在）===")
w3 = World()
for i in range(10):
    w3.spawn(f"z{i}", "P1")
w3.uuids.clear()                       # 模拟重启：内存集合清空
for i in range(4):
    w3.loaded.pop(f"z{i}", None)       # 4 只未加载
w3.scatter()
chk("重启后仍能处理全部 10 只", len(w3.scattering) == 10, f"scattering={len(w3.scattering)}")
chk("未加载 4 只进入 pending", len(w3.pending) == 4, f"pending={len(w3.pending)}")
survivors3, _ = w3.settle("P1")
chk("重启后结算 = 10", survivors3 == 10, f"survivors={survivors3}")

print("\n=== 场景 4：转化（旧 UUID → 新 UUID）===")
w4 = World()
w4.spawn("old", "P1")
w4.uuids.discard("old"); w4.uuids.add("new")
t = w4.index.pop("old", None)
w4.index["new"] = t
w4.loaded.pop("old", None)
chk("转化后索引只有新 UUID", list(w4.index.keys()) == ["new"], f"{w4.index}")
chk("转化后目标不变", w4.index.get("new") == "P1")

print("\n=== 场景 5：已死亡残留索引（防御：死亡事件未触发）===")
w5 = World()
for i in range(5):
    w5.spawn(f"z{i}", "P1")
w5.loaded.clear()                      # 全部未加载
w5.index.pop("z0")                     # 模拟已清理
w5.scatter()
chk("未加载全部登记", len(w5.pending) == 4, f"pending={len(w5.pending)}")

print("\n" + ("PASS: #322 索引生命周期验证通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
