# -*- coding: utf-8 -*-
"""v0.2.183 动画曲线验证"""
import math, sys

FACE_MS = 350
SIGN_MS = 1000
ok = True
def chk(label, cond, detail=""):
    global ok
    print(f"{'✓' if cond else '✗'} {label}" + (f"  {detail}" if detail else ""))
    if not cond: ok = False

def face(direction, elapsed):
    t = elapsed / FACE_MS
    s = math.sin(t * math.pi)
    pulse = 1.0 + (0.30 if direction > 0 else -0.20) * s
    return pulse, s

def sign(elapsed):
    t = elapsed / SIGN_MS
    ease = 1 - (1 - t) ** 2
    return (1.8 - 1.2 * ease), (22.0 * ease), (1.0 - 0.8 * ease)

print("=== 脸脉冲（增加）===")
for ms in (0, 175, 350, 400):
    p, r = face(+1, ms)
    tag = "起点" if ms == 0 else ("峰值" if ms == 175 else ("结束" if ms == 350 else "超时"))
    print(f"  {ms}ms {tag}: scale={p:.2f} red={r:.2f}")
chk("增加：起点不变", abs(face(+1, 0)[0] - 1.0) < 0.01)
chk("增加：峰值放大到 1.3", abs(face(+1, 175)[0] - 1.30) < 0.01)
chk("增加：峰值最红 red=1", abs(face(+1, 175)[1] - 1.0) < 0.01)
chk("增加：结束回到 1.0", abs(face(+1, 350)[0] - 1.0) < 0.01)

print("\n=== 脸脉冲（减少）===")
chk("减少：峰值缩小到 0.8", abs(face(-1, 175)[0] - 0.80) < 0.01)
chk("减少：同样变红", abs(face(-1, 175)[1] - 1.0) < 0.01)
chk("减少：结束回到 1.0", abs(face(-1, 350)[0] - 1.0) < 0.01)

print("\n=== +/- 符号下坠 ===")
for ms in (0, 250, 500, 1000):
    sc, dy, a = sign(ms)
    print(f"  {ms}ms: scale={sc:.2f} fall={dy:.1f}px alpha={a:.2f}")
chk("符号：起点最大 1.8", abs(sign(0)[0] - 1.8) < 0.01)
chk("符号：起点最亮 alpha=1", abs(sign(0)[2] - 1.0) < 0.01)
chk("符号：起点不下坠", abs(sign(0)[1]) < 0.01)
chk("符号：结束缩小到 0.6", abs(sign(1000)[0] - 0.6) < 0.01)
chk("符号：结束下坠 22px", abs(sign(1000)[1] - 22.0) < 0.01)
chk("符号：结束变淡 0.2", abs(sign(1000)[2] - 0.2) < 0.01)

print("\n=== 先快后慢验证（ease-out：前半段位移应大于后半段）===")
first_half = sign(500)[1]      # 0→500ms 的下坠
second_half = sign(1000)[1] - first_half
print(f"  前 500ms 下坠 {first_half:.1f}px，后 500ms 下坠 {second_half:.1f}px")
chk("前段位移 > 后段（先快后慢）", first_half > second_half)

print("\n" + ("PASS: 动画曲线验证通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
