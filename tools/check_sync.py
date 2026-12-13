# -*- coding: utf-8 -*-
"""检查 1.20.1 分支相对 main 的同步状态：
   - 1.21.1 领先多少提交
   - 共享文件里有多少变了（sync_shared.py 会自动覆盖，零人工）
   - 差异文件里有多少在 1.21.1 侧改过（需要人工适配）
并在末尾给出「该不该现在同步」的建议。

用法（在 1.20.1 分支上）：
    python tools/check_sync.py
"""
import io
import os
import subprocess
import sys

DIFF_LIST = 'tools/platform_diff.txt'
ANCHOR = 'tools/last_sync.txt'
ROOT = 'src/main/java'
BASE_BRANCH = '1.21.1'   # 基线分支（原 main）
BRANCH = '1.20.1'


def sh(*args):
    """执行 git 并返回**原样**输出（不 strip —— 文件内容比对需要保留末尾换行）。"""
    return subprocess.check_output(list(args), text=True,
                                   stderr=subprocess.DEVNULL)


def sh1(*args):
    """执行 git 并返回去空白的单行结果（用于 rev-parse 等）。"""
    return sh(*args).strip()


def load_anchor():
    """返回 (main_commit, synced_at, source)；无记录时用分叉点。"""
    if os.path.exists(ANCHOR):
        kv = {}
        for line in io.open(ANCHOR, encoding='utf-8'):
            if '=' in line:
                k, v = line.strip().split('=', 1)
                kv[k] = v
        if kv.get('main_commit'):
            return kv['main_commit'], kv.get('synced_at', '?'), 'last_sync.txt'
    base = sh1('git', 'merge-base', '1.21.1', 'HEAD')
    return base, '（无记录）', 'merge-base'


def load_diff_set():
    items = set()
    for line in io.open(DIFF_LIST, encoding='utf-8'):
        s = line.strip()
        if s and not s.startswith('#'):
            items.add(s.replace('\\', '/'))
    return items


def main():
    branch = sh1('git', 'rev-parse', '--abbrev-ref', 'HEAD')
    if branch != BRANCH:
        print('当前在 %s 分支，请先执行：git checkout %s' % (branch, BRANCH))
        return 1

    anchor, synced_at, src = load_anchor()
    ahead = sh1('git', 'rev-list', '--count', anchor + '..' + BASE_BRANCH)
    diff_set = load_diff_set()

    # 共享文件：当前工作区内容与 main 不同 → sync_shared.py 会覆盖
    shared_changed = []
    for root, _, files in os.walk(ROOT):
        for fn in files:
            if not fn.endswith('.java'):
                continue
            path = os.path.join(root, fn).replace('\\', '/')
            rel = path[len(ROOT) + 1:]
            if rel in diff_set:
                continue
            cur = io.open(path, encoding='utf-8', newline='').read()
            try:
                mc = sh('git', 'show', BASE_BRANCH + ':' + path)
            except subprocess.CalledProcessError:
                continue
            if cur.replace('\r\n', '\n') != mc.replace('\r\n', '\n'):
                shared_changed.append(rel)

    # 差异文件：锚点以来 main 侧的改动行数
    diff_changed = []
    for rel in sorted(diff_set):
        path = ROOT + '/' + rel
        out = subprocess.run(['git', 'diff', '--numstat', anchor + '..' + BASE_BRANCH, '--', path],
                             capture_output=True, text=True).stdout.strip()
        if out:
            parts = out.split('\t')
            if len(parts) >= 3:
                diff_changed.append((rel, parts[0], parts[1]))

    # ── 报告 ──
    print()
    print('上次同步 : %s  (main @ %s, 依据 %s)' % (synced_at, anchor[:7], src))
    print('main 领先: %s 个提交' % ahead)
    print()
    print('【共享文件】%d 个内容不同 → sync_shared.py 自动覆盖，零人工' % len(shared_changed))
    for r in shared_changed[:8]:
        print('    ~', r)
    if len(shared_changed) > 8:
        print('    ... 共 %d 个' % len(shared_changed))
    print()
    print('【差异文件】%d 个在 1.21.1 侧有改动 → 需要人工适配' % len(diff_changed))
    for rel, add, rem in diff_changed:
        print('    ! %-46s +%s/-%s' % (rel, add, rem))
    print()

    n = len(diff_changed)
    if n == 0 and not shared_changed:
        print('结论：已与 main 同步，无需操作。')
    elif n == 0:
        print('结论：只有共享文件变了，跑 python tools/sync_shared.py 即可（约 2 分钟）。')
    elif n <= 5:
        print('结论：可以同步（%d 个差异文件，约 %d 分钟）。' % (n, n * 3))
    else:
        print('结论：建议尽快同步（%d 个差异文件，再攒会更疼）。' % n)
    return 0


if __name__ == '__main__':
    sys.exit(main())
