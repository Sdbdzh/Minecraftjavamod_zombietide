#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""对比 ModMessages 里每个 payload record 的 toTag 写入键与 fromTag 读取键是否一一对应。

用法: python tools/check_payload_tags.py src/main/java/com/enik/zombietide/network/ModMessages.java
"""
import io
import re
import sys

WRITE = re.compile(r"put(?:String|Int|Boolean|UUID|Double|Float|Long|ByteArray|Compound)\(")
READ = re.compile(r"get(?:String|Int|Boolean|UUID|Double|Float|Long|ByteArray|Compound)\(")


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else 'src/main/java/com/enik/zombietide/network/ModMessages.java'
    src = io.open(path, encoding='utf-8').read()

    # 按 record 切块
    blocks = []
    for m in re.finditer(r"public record (\w+)(?:\(|\s*\()", src):
        start = m.start()
        # 找到该 record 的结尾（下一个 record 或 class 结尾）
        nxt = src.find("public record ", m.end())
        end = nxt if nxt != -1 else len(src)
        blocks.append((m.group(1), src[start:end]))

    problems = 0
    for name, body in blocks:
        w = WRITE.findall(body)
        r = READ.findall(body)
        # 只关心同一个 record 内同时有 toTag 和 fromTag 的
        if not w or not r:
            continue
        wc, rc = {}, {}
        for kind in w:
            key = kind[3:]          # 去掉 put 前缀，和 get 对齐
            wc[key] = wc.get(key, 0) + 1
        for kind in r:
            key = kind[3:]
            rc[key] = rc.get(key, 0) + 1
        if wc != rc:
            print("[!] %s 写入/读取不匹配" % name)
            print("    put :", wc)
            print("    get :", rc)
            problems += 1
        else:
            print("[ok] %s  %s" % (name, wc))
    print("\n不匹配数量:", problems)
    return 0


if __name__ == '__main__':
    sys.exit(main())
