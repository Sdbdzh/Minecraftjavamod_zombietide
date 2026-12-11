# -*- coding: utf-8 -*-
"""v0.2.171 氛围三层驱动验证：预兆渐进 / 触发衔接 / 无跳变 / 红边不变"""
import sys

# ---- 常量（与 Java 一致）----
EVENT_BASE_START, EVENT_BASE_END = 0.35, 0.50
EVENT_PHASE_START, EVENT_PHASE_END = 13000, 23460
OMEN_RAW_START = 0.30
THREAT_BOOST = 1.3
DRIVE_RISE, DRIVE_FALL = 0.10, 0.025
KEY_EVENT, KEY_THREAT = 0.35, 0.50
FAR_EVENT, FAR_THREAT = 160.0, 96.0
COLOR_EVENT, COLOR_THREAT = 0.78, 0.62
THREAT_LERP = 0.05
NORMAL_FAR = 512.0

ok = True
def chk(label, cond, detail=""):
    global ok
    print(f"{'✓' if cond else '✗'} {label}" + (f"  {detail}" if detail else ""))
    if not cond:
        ok = False


def omen_raw(phase, wave_active, horde_day):
    """服务端预兆强度：12000~13000 线性 0.30→1.0；13000~14000 空窗保持 1.0；波次中归零"""
    if not horde_day or wave_active:
        return 0.0
    if 12000 <= phase < 13000:
        return 0.30 + 0.70 * (phase - 12000) / 1000.0
    if 13000 <= phase < 14000:
        return 1.0
    return 0.0


def far_for_drive(drive, normal=NORMAL_FAR):
    if drive <= 0: return normal
    fe, ft = min(FAR_EVENT, normal), min(FAR_THREAT, normal)
    if drive <= KEY_EVENT:
        return normal + (fe - normal) * (drive / KEY_EVENT)
    if drive <= KEY_THREAT:
        return fe + (ft - fe) * ((drive - KEY_EVENT) / (KEY_THREAT - KEY_EVENT))
    return ft


def color_for_drive(drive):
    if drive <= 0: return 1.0
    if drive <= KEY_EVENT:
        return 1.0 + (COLOR_EVENT - 1.0) * (drive / KEY_EVENT)
    if drive <= KEY_THREAT:
        return COLOR_EVENT + (COLOR_THREAT - COLOR_EVENT) * ((drive - KEY_EVENT) / (KEY_THREAT - KEY_EVENT))
    return COLOR_THREAT


def simulate(horde_day=True, trigger_at=13000, nearby_fn=None, phases=None):
    """逐 tick 推进，返回 (phase, fogDrive, far, color, threatStrength, borderAlpha) 采样"""
    fog, threat = 0.0, 0.0
    out = []
    STEP = 20   # 采样间隔（tick）；驱动步长是 per-tick，需推进 STEP 次
    for phase in (phases or range(0, 24000, STEP)):
        wave_active = horde_day and trigger_at <= phase < 23460
        nearby = nearby_fn(phase) if nearby_fn else 0
        target_threat = nearby / (nearby + 32.0) if nearby > 0 else 0.0

        omen = omen_raw(phase, wave_active, horde_day)
        omen_norm = max(0.0, min(1.0, (omen - OMEN_RAW_START) / (1.0 - OMEN_RAW_START)))
        target = max(omen_norm * EVENT_BASE_START, 0.0)
        if wave_active:
            t = max(0.0, min(1.0, (phase - EVENT_PHASE_START) / float(EVENT_PHASE_END - EVENT_PHASE_START)))
            target = max(target, EVENT_BASE_START + (EVENT_BASE_END - EVENT_BASE_START) * t)
        target = max(target, min(1.0, threat * THREAT_BOOST))

        # 推进 STEP 个 tick（per-tick 步长）
        for _ in range(STEP):
            if threat < target_threat: threat = min(target_threat, threat + THREAT_LERP)
            elif threat > target_threat: threat = max(target_threat, threat - THREAT_LERP)
            if fog < target: fog = min(target, fog + DRIVE_RISE)
            elif fog > target: fog = max(target, fog - DRIVE_FALL)

        out.append((phase, fog, far_for_drive(fog), color_for_drive(fog), threat, int(threat * 130)))
    return out


print("=== 场景 1：尸潮日预兆期 → 触发（僵尸还没来）===")
r = simulate(horde_day=True, trigger_at=13000)
d = {p: (f, far, c) for p, f, far, c, _, _ in r}
chk("12000 前无氛围", d[11980][0] == 0.0, f"drive={d[11980][0]:.3f}")
chk("12000+10s 开始可感知", d[12200][1] < 512, f"far={d[12200][1]:.0f}")
chk("预兆中段明显收窄", 250 < d[12500][1] < 400, f"far={d[12500][1]:.0f}")
chk("13000 触发瞬间视距≈160", abs(d[13000][1] - 160) < 8, f"far={d[13000][1]:.1f}")
chk("13000 雾色≈0.78", abs(d[13000][2] - 0.78) < 0.03, f"color={d[13000][2]:.3f}")

print("\n=== 场景 2：触发前后无跳变（关键）===")
jumps = []
prev_far = None
for p, f, far, c, _, _ in r:
    if prev_far is not None and 12900 <= p <= 13200:
        jumps.append(abs(far - prev_far))
    prev_far = far
chk("12900~13200 每 20 tick 视距变化 < 30 格", max(jumps) < 30, f"最大变化={max(jumps):.1f} 格")

print("\n=== 场景 3：僵尸靠近叠加 ====")
def nearby(phase):
    if phase < 13000: return 0
    if phase < 15000: return 0          # 触发初期僵尸还在远处
    if phase < 17000: return 20         # 靠近
    return 20
r3 = simulate(horde_day=True, trigger_at=13000, nearby_fn=nearby)
d3 = {p: (f, far, c, th, bd) for p, f, far, c, th, bd in r3}
chk("15000 事件层基线 far 在 140~160（随夜深加重）", 140 < d3[15000][1] <= 160.5, f"far={d3[15000][1]:.1f}")
chk("17000 僵尸贴近后 far≈96", abs(d3[17000][1] - 96) < 10, f"far={d3[17000][1]:.1f}")
chk("17000 雾色≈0.62", abs(d3[17000][2] - 0.62) < 0.03, f"color={d3[17000][2]:.3f}")

print("\n=== 场景 4：红边完全不变（只跟原始 threatStrength）===")
# 红边 alpha = threatStrength * 130，threatStrength 来自服务端 count/(count+32)，未改
chk("20 只时 threat=0.385（原始曲线未改）", abs(d3[17000][3] - 20/52.0) < 0.01, f"threat={d3[17000][3]:.3f}")
chk("红边 alpha=50（与 v0.2.170 一致）", d3[17000][4] == 50, f"alpha={d3[17000][4]}")
chk("触发初期无红边", d3[14000][4] == 0, f"alpha={d3[14000][4]}")

print("\n=== 场景 5：日出渐出（2 秒，不硬切）===")
r5 = simulate(horde_day=True, trigger_at=13000, nearby_fn=lambda p: 20 if 13000 <= p < 23000 else 0)
d5 = {p: (f, far) for p, f, far, _, _, _ in r5}
chk("23000 仍浓", d5[23000][1] < 110, f"far={d5[23000][1]:.0f}")
chk("23460 后 1 秒半衰", d5[23520][1] > 96, f"far={d5[23520][1]:.0f}")
chk("日出后约 2 秒恢复", d5[23640][1] > 400, f"far={d5[23640][1]:.0f}")

print("\n=== 场景 6：非尸潮日完全无氛围 ===")
r6 = simulate(horde_day=False)
chk("全程 drive=0", all(f == 0.0 for _, f, _, _, _, _ in r6), "非尸潮日")
chk("全程视距正常", all(far == NORMAL_FAR for _, _, far, _, _, _ in r6))

print("\n=== 场景 7：13000 空窗未触发（预兆保持 1.0）===")
r7 = simulate(horde_day=True, trigger_at=99999)   # 永不触发
d7 = {p: (f, far) for p, f, far, _, _, _ in r7}
chk("13500 仍保持浓雾", abs(d7[13500][1] - 160) < 10, f"far={d7[13500][1]:.1f}")
chk("14000 后 2 秒渐散", d7[14140][1] > 400, f"far={d7[14140][1]:.0f}")

print("\n" + ("PASS: 氛围三层驱动验证通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
