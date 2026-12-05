# -*- coding: utf-8 -*-
"""#315 设置页编辑副本同步状态机验证（复刻 render 的同步判定）"""
import sys


class Cfg:
    """模拟 record：每次 with* 生成新实例"""
    _id = 0

    def __init__(self, value=0):
        Cfg._id += 1
        self.uid = Cfg._id
        self.value = value

    def with_value(self, v):
        return Cfg(v)

    def __repr__(self):
        return f"C{self.uid}(v={self.value})"


class Screen:
    def __init__(self, server_instance):
        self.config = server_instance        # 编辑副本（构造时取服务端实例）
        self.last_synced = None              # v0.2.163 修复前不存在该字段

    # 修复前（v0.2.158 ~ v0.2.162）
    def render_old(self, latest):
        if latest is not self.config:
            self.config = latest

    # 修复后（v0.2.163）
    def render_new(self, latest):
        if latest is not self.last_synced:
            self.last_synced = latest
            self.config = latest

    def drag(self, v):
        """滑块拖动：writer 生成新 record 实例（只改内存）"""
        self.config = self.config.with_value(v)

    def release_push(self):
        """松手提交：把当前编辑副本发给服务端，返回实际发出的实例"""
        return self.config


def scenario(label, use_new, expect_value):
    Cfg._id = 0
    S0 = Cfg(10)
    sc = Screen(S0)
    render = sc.render_new if use_new else sc.render_old

    ok = True
    # 1) 首帧
    render(S0)
    step = [("首帧", sc.config.value)]
    # 2) 拖动到 30（内存），期间无广播
    sc.drag(30)
    step.append(("拖动", sc.config.value))
    # 3) 拖动中连续两帧 render（服务端实例仍是 S0）
    render(S0)
    step.append(("拖动中render1", sc.config.value))
    render(S0)
    step.append(("拖动中render2", sc.config.value))
    # 4) 松手提交
    sent = sc.release_push()
    step.append(("松手提交值", sent.value))
    # 5) 服务端回显新实例 S2（值 = 提交值）
    S2 = Cfg(sent.value)
    render(S2)
    step.append(("回显后", sc.config.value))

    actual = sent.value
    ok = actual == expect_value
    print(f"{'✓' if ok else '✗'} {label}")
    print("   " + " → ".join(f"{k}={v}" for k, v in step))
    return ok


print("=== 场景 A：拖动世界级数字滑块（服务端实例不变）===")
a1 = scenario("修复前 v0.2.158-162", use_new=False, expect_value=10)   # 旧逻辑：提交的是被覆盖回旧值
a2 = scenario("修复后 v0.2.163", use_new=True, expect_value=30)

print("\n=== 场景 B：外部广播（OP 在别处改配置）===")
Cfg._id = 0
S0 = Cfg(10)
sc = Screen(S0)
sc.render_new(S0)
before = sc.config
S_ext = Cfg(99)          # 服务端推新配置
sc.render_new(S_ext)
ok_b = sc.config is S_ext and sc.config.value == 99
print(f"{'✓' if ok_b else '✗'} 外部广播后同步为新实例（值 99）：{sc.config}")

print("\n=== 场景 C：本地改动后外部广播到达 ===")
Cfg._id = 0
S0 = Cfg(10)
sc = Screen(S0)
sc.render_new(S0)
sc.drag(50)              # 本地未提交的改动
sc.render_new(S0)        # 无广播 → 保留 50
kept = sc.config.value == 50
S_ext = Cfg(77)
sc.render_new(S_ext)     # 有广播 → 以服务端为准
adopted = sc.config.value == 77
print(f"{'✓' if kept else '✗'} 无广播时保留本地改动（50）")
print(f"{'✓' if adopted else '✗'} 有广播时采用服务端值（77）")

print("\n=== 场景 D：重复 render 不产生无谓重建 ===")
Cfg._id = 0
S0 = Cfg(10)
sc = Screen(S0)
sc.render_new(S0)
ref = sc.config
for _ in range(5):
    sc.render_new(S0)
no_churn = sc.config is ref
print(f"{'✓' if no_churn else '✗'} 10 帧后编辑副本未被替换（同一实例）")

ok = a2 and ok_b and kept and adopted and no_churn
print("\n" + ("PASS: #315 同步状态机验证通过" if ok else "FAIL"))
sys.exit(0 if ok else 1)
