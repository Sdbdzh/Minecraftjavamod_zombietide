# -*- coding: utf-8 -*-
"""#322 索引生命周期验证 v2（含 waveSeq / last_only / 复查A 拦截清理）"""
import sys


class Entry:
    def __init__(self, target, wave):
        self.target = target
        self.wave = wave


class World:
    """复刻 v0.2.166 的索引与结算链路"""

    def __init__(self):
        self.index = {}            # zombie -> Entry(target, wave)
        self.uuids = set()         # hordeZombieUuids
        self.loaded = {}           # uuid -> True（不在表 = 区块未加载）
        self.scattering = {}
        self.pending_despawn = set()   # pendingDespawnZombies（23460 时才写入）
        self.scatter_target = {}
        self.pending_debt = set()      # markPending 的目标

    def spawn(self, z, target, wave):
        self.uuids.add(z)
        self.index[z] = Entry(target, wave)
        self.loaded[z] = True

    def kill(self, z):          # onHordeZombieDeath
        self.uuids.discard(z)
        self.scattering.pop(z, None)
        self.pending_despawn.discard(z)
        self.scatter_target.pop(z, None)
        self.index.pop(z, None)
        self.loaded.pop(z, None)

    def unload(self, z):
        self.loaded.pop(z, None)

    def scatter(self, day_phase=23260):
        to_process = list(self.uuids)
        for z in self.index:
            if z not in self.uuids:
                to_process.append(z)
        targets = set()
        for z in to_process:
            if z not in self.loaded:
                e = self.index.get(z)
                if e is None:
                    continue
                targets.add(e.target)
                self.scatter_target[z] = e.target
                # v0.2.166：不再加 pendingDespawn（应活到 23460 计入血债）
                self.scattering[z] = max(1, 23460 - day_phase)
                continue
            e = self.index.get(z)
            if e is None:
                continue
            targets.add(e.target)
            self.scatter_target[z] = e.target
            self.scattering[z] = max(1, 23460 - day_phase)
        for t in targets:
            self.pending_debt.add(t)

    def settle_23460(self, target, mode="cumulative", wave_seq=1, cap=64):
        # 严格对应 Java：
        #   cumulative: survivors = countHordeZombiesByTarget(已加载) + countUnloaded(不过滤波)
        #   last_only : fresh     = countHordeZombiesByTargetAndWave(已加载,按波) + countUnloaded(按波)
        def loaded_alive(wave=None):
            return sum(1 for z in self.index
                       if self.index[z].target == target and z in self.loaded
                       and (wave is None or self.index[z].wave == wave))
        unloaded = sum(1 for z in self.index
                       if self.index[z].target == target and z not in self.loaded
                       and (wave_seq == 0 or self.index[z].wave == wave_seq))
        if mode == "last_only":
            debt_base = loaded_alive(wave_seq) + unloaded
        else:
            debt_base = loaded_alive() + unloaded
        total_world = loaded_alive() + sum(1 for z in self.index
                                           if self.index[z].target == target
                                           and z not in self.loaded)
        for z in list(self.scattering):
            if z not in self.loaded:
                self.pending_despawn.add(z)   # 区块加载时清除
            self.uuids.discard(z)
            self.scatter_target.pop(z, None)
            self.index.pop(z, None)           # 索引同步清理
        self.scattering.clear()
        debt = min(cap, debt_base)
        if debt_base == 0:
            debt = 0
        return total_world, debt

    # ---- onEntityJoinLevel（区块加载）----
    def join_level(self, z):
        """返回 True = 实体被拦截清除"""
        if z in self.pending_despawn:
            self.pending_despawn.discard(z)
            self.index.pop(z, None)           # 复查A：清索引
            self.loaded.pop(z, None)
            return True
        return False


ok = True
def chk(label, cond, detail=""):
    global ok
    print(f"{'✓' if cond else '✗'} {label}" + (f"  {detail}" if detail else ""))
    if not cond:
        ok = False


print("=== 场景 1：cumulative 模式（核心场景）===")
w = World()
for i in range(20):
    w.spawn(f"z{i}", "P1", 1)
for i in range(8):
    w.kill(f"z{i}")
for i in range(8, 13):
    w.unload(f"z{i}")              # 5 只未加载
chk("索引 12 条", len(w.index) == 12)

w.scatter()
chk("未加载不进 pendingDespawn（应活到 23460）", len(w.pending_despawn) == 0,
    f"pending={len(w.pending_despawn)}")
chk("目标已 markPending", "P1" in w.pending_debt)

s, d = w.settle_23460("P1", "cumulative")
chk("cumulative 结算 = 12（7 已加载 + 5 未加载）", s == 12, f"survivors={s}")
chk("23460 清除后未加载进 pendingDespawn", len(w.pending_despawn) == 5)
chk("索引清空", len(w.index) == 0)

print("\n=== 场景 2：last_only 模式（#322 漏修验证）===")
w2 = World()
for i in range(20):
    w2.spawn(f"z{i}", "P1", 2)          # 本波 wave=2
for i in range(5):
    w2.spawn(f"o{i}", "P1", 1)          # 上波残留 wave=1
for i in range(5):
    w2.kill(f"z{i}")                     # 本波杀 5
for i in range(5, 15):
    w2.unload(f"z{i}")                   # 本波 10 只未加载
w2.scatter()
s2, d2 = w2.settle_23460("P1", "last_only", wave_seq=2)
# 本波 20：杀 5 + 已加载存活 5 + 未加载 10 → fresh = 5 + 10 = 15；上波 5 只（wave=1）不计入
chk("last_only 结算 = 15（本波已加载 5 + 本波未加载 10，不含上波）", d2 == 15, f"debt={d2}")

print("\n=== 场景 3：restart 后索引仍覆盖 ====")
w3 = World()
for i in range(10):
    w3.spawn(f"z{i}", "P1", 1)
w3.uuids.clear()                       # 模拟重启：内存集合清空
for i in range(4):
    w3.loaded.pop(f"z{i}", None)
w3.scatter()
s3, d3 = w3.settle_23460("P1")
chk("重启后 10 只全部处理并结算", s3 == 10, f"survivors={s3}")
chk("未加载 4 只进 pendingDespawn", len(w3.pending_despawn) == 4)

print("\n=== 场景 4：23460 后区块加载 → 拦截清除 + 索引清 ======")
w4 = World()
for i in range(6):
    w4.spawn(f"z{i}", "P1", 1)
for i in range(6):
    w4.unload(f"z{i}")
w4.scatter()
s4, _ = w4.settle_23460("P1")
chk("结算存活 = 6", s4 == 6)
chk("6 只全部进 pendingDespawn", len(w4.pending_despawn) == 6)
cleared = sum(1 for i in range(6) if w4.join_level(f"z{i}"))
chk("区块加载时 6 只全部被拦截清除", cleared == 6)
chk("清除后索引无残留", len(w4.index) == 0)
chk("清除后 pending 清空", len(w4.pending_despawn) == 0)

print("\n=== 场景 5：23460 前区块加载 → 不拦截、活到 23460 ======")
w5 = World()
for i in range(4):
    w5.spawn(f"z{i}", "P1", 1)
for i in range(4):
    w5.unload(f"z{i}")
w5.scatter()
blocked = sum(1 for i in range(4) if w5.join_level(f"z{i}"))
chk("scatter 后（未进 pending）加载不被拦截", blocked == 0)
for i in range(4):
    w5.loaded[f"z{i}"] = True
s5, _ = w5.settle_23460("P1")
chk("23460 结算 = 4（全部计入）", s5 == 4, f"survivors={s5}")

print("\n=== 场景 6：全灭清零 + cap ====")
w6 = World()
w6.spawn("a", "P1", 1)
w6.kill("a")
s6, d6 = w6.settle_23460("P1")
chk("全灭 → 血债 0", d6 == 0, f"debt={d6}")

w7 = World()
for i in range(80):
    w7.spawn(f"z{i}", "P1", 1)
for i in range(60):
    w7.kill(f"z{i}")
for i in range(60, 80):
    w7.unload(f"z{i}")
s7, d7 = w7.settle_23460("P1")
chk("cap：存活 20 → 血债 20", d7 == 20, f"debt={d7}")

print("\n" + ("PASS: #322 v0.2.166 全部场景通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
