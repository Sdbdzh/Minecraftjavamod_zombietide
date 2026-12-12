#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""列出 src1201 与 src/main 逐行完全一致的文件（= 玩法层面必然一致）。"""
import glob
import io
import os


def main():
    same = []
    for f in sorted(glob.glob('src1201/java/**/*.java', recursive=True)):
        rel = os.path.relpath(f, 'src1201/java')
        m = os.path.join('src/main/java', rel)
        if not os.path.exists(m):
            continue
        a = io.open(m, encoding='utf-8').read().split('\n')
        b = io.open(f, encoding='utf-8').read().split('\n')
        if a == b:
            same.append(rel.replace('\\', '/'))
    print('逐行完全一致（%d 个）:' % len(same))
    for s in same:
        print('  ', s)


if __name__ == '__main__':
    main()
