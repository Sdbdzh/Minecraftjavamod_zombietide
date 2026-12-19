# -*- coding: utf-8 -*-
"""检查跟随分支相对 1.21.1 的同步状态（只读报告，不改任何文件）：
   - 1.21.1 领先多少提交（并列出最近的提交）
   - 共享文件（不在平台差异清单里的 .java）有多少与 1.21.1 内容不同
   - 平台差异文件里有多少在 1.21.1 侧改过（需要人工适配 / 移植）
   - 末尾给出「该不该现在同步」的结论

用法（先 checkout 到目标分支）：
    python tools/check_sync.py                    # 1.20.1（默认；共享文件可由 sync_shared.py 自动覆盖）
    python tools/check_sync.py --branch 26.1.2    # 26.1.2 只读报告（无自动覆盖；差异文件人工搬运，见 MAINTENANCE §3）

分支配置：
    1.20.1 : 差异清单 tools/platform_diff.txt       同步锚点 tools/last_sync.txt
    26.1.2 : 差异清单 tools/platform_diff_2612.txt  同步锚点 tools/last_sync_2612.txt
（只比对 src/main/java 的 .java；文档是否同步另看 版本历史.md。）
"""
import io
import os
import subprocess
import sys

ROOT = 'src/main/java'
BASE_BRANCH = '1.21.1'   # 基线分支（原 main）

BRANCHES = {
    '1.20.1': {
        'diff_list': 'tools/platform_diff.txt',
        'anchor': 'tools/last_sync.txt',
        'auto_sync': True,     # 共享文件由 sync_shared.py 自动覆盖
    },
    '26.1.2': {
        'diff_list': 'tools/platform_diff_2612.txt',
        'anchor': 'tools/last_sync_2612.txt',
        'auto_sync': False,    # 人工移植，工具只报告
    },
}


def sh(*args):
    """执行 git 并返回**原样**输出（不 strip —— 文件内容比对需要保留末尾换行）。"""
    return subprocess.check_output(list(args), text=True,
                                   stderr=subprocess.DEVNULL)


def sh1(*args):
    """执行 git 并返回去空白的单行结果（用于 rev-parse 等）。"""
    return sh(*args).strip()


def load_anchor(anchor_file):
    """返回 (main_commit, synced_at, source)；无记录时用分叉点。"""
    if os.path.exists(anchor_file):
        kv = {}
        for line in io.open(anchor_file, encoding='utf-8'):
            if '=' in line:
                k, v = line.strip().split('=', 1)
                kv[k] = v
        if kv.get('main_commit'):
            return kv['main_commit'], kv.get('synced_at', '?'), os.path.basename(anchor_file)
    base = sh1('git', 'merge-base', BASE_BRANCH, 'HEAD')
    return base, '（无记录）', 'merge-base'


def load_diff_set(diff_list):
    items = set()
    for line in io.open(diff_list, encoding='utf-8'):
        s = line.strip()
        if s and not s.startswith('#'):
            items.add(s.replace('\\', '/'))
    return items


def recent_commits(anchor, limit=12):
    out = subprocess.run(
        ['git', 'log', '--format=%h %s', anchor + '..' + BASE_BRANCH],
        capture_output=True).stdout.decode('utf-8', errors='replace')
    return [ln for ln in out.splitlines() if ln.strip()][:limit]


def parse_args(argv):
    branch = '1.20.1'
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == '--branch':
            i += 1
            if i >= len(argv):
                raise SystemExit('--branch 缺少参数（支持：%s）' % ' / '.join(BRANCHES))
            branch = argv[i]
        elif a.startswith('--branch='):
            branch = a.split('=', 1)[1]
        else:
            raise SystemExit('未知参数：%s（用法：python tools/check_sync.py [--branch 1.20.1|26.1.2]）' % a)
        i += 1
    if branch not in BRANCHES:
        raise SystemExit('未知分支 %s（支持：%s）' % (branch, ' / '.join(BRANCHES)))
    return branch


def main():
    target = parse_args(sys.argv[1:])
    cfg = BRANCHES[target]
    branch = sh1('git', 'rev-parse', '--abbrev-ref', 'HEAD')
    if branch != target:
        print('当前在 %s 分支，请先执行：git checkout %s' % (branch, target))
        return 1

    anchor, synced_at, src = load_anchor(cfg['anchor'])
    ahead = int(sh1('git', 'rev-list', '--count', anchor + '..' + BASE_BRANCH))
    diff_set = load_diff_set(cfg['diff_list'])
    auto = cfg['auto_sync']

    # 共享文件：当前工作区内容与 1.21.1 不同
    #   1.20.1 → sync_shared.py 会自动覆盖
    #   26.1.2 → 只报告（可按需 checkout，需自行确认 26.x 兼容）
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

    # 差异文件：锚点以来 1.21.1 侧的改动行数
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
    print('分支      : %s%s' % (target, '' if auto else '（只读报告；无自动覆盖）'))
    print('上次同步  : %s  (main @ %s, 依据 %s)' % (synced_at, anchor[:7], src))
    print('main 领先: %s 个提交' % ahead)
    if ahead > 0:
        for ln in recent_commits(anchor):
            print('    ' + ln)
        if ahead > 12:
            print('    ... 其余 %d 条见 git log %s..%s' % (ahead - 12, anchor[:7], BASE_BRANCH))
    print()
    if auto:
        print('【共享文件】%d 个内容不同 → sync_shared.py 自动覆盖，零人工' % len(shared_changed))
    else:
        print('【共享文件】%d 个内容与 1.21.1 不同（不在平台差异清单；可按需 checkout，先确认 26.x 兼容）'
              % len(shared_changed))
    for r in shared_changed[:8]:
        print('    ~', r)
    if len(shared_changed) > 8:
        print('    ... 共 %d 个' % len(shared_changed))
    print()
    print('【差异文件】%d 个在 1.21.1 侧有改动 → 需要人工%s' % (len(diff_changed), '适配' if auto else '移植'))
    for rel, add, rem in diff_changed:
        print('    ! %-46s +%s/-%s' % (rel, add, rem))
    print()

    n = len(diff_changed)
    if n == 0 and not shared_changed:
        print('结论：src/main/java 已与 1.21.1 同步（文档是否同步另看 版本历史.md）。')
    elif auto:
        if n == 0:
            print('结论：只有共享文件变了，跑 python tools/sync_shared.py 即可（约 2 分钟）。')
        elif n <= 5:
            print('结论：可以同步（%d 个差异文件，约 %d 分钟）。' % (n, n * 3))
        else:
            print('结论：建议尽快同步（%d 个差异文件，再攒会更疼）。' % n)
    else:
        if n == 0:
            print('结论：只有共享文件变了（%d 个）→ 可按需 git checkout 1.21.1 -- <file>（无自动覆盖）。' % len(shared_changed))
        else:
            print('结论：攒批移植（%d 个差异文件需人工搬运，按 MAINTENANCE §3.1 必查清单；共享文件 %d 个可先直接搬）。'
                  % (n, len(shared_changed)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
