# -*- coding: utf-8 -*-
"""升版 / hash 回填 的机械劳动一键化（1.21.1 主干用；其他分支的版本号由同步流程处理）。

用法（在仓库根目录）：
    python tools/bump_version.py bump <新版本> [--summary "一句话"] [--dry-run]
    python tools/bump_version.py backfill <commit短hash> [--dry-run]

bump 按固定清单改文件（每个锚点断言「恰好 1 处」，不符即报错退出、不写任何文件）：
  1. gradle.properties            mod_version = <new>
  2. 设计文档.md                  头部「（当前 `<old>`）」
  3. 尸潮生命周期全解析.md         开头「对应模组版本 **<old>**」
  4. README.md                   「（如 `<old>`）」或「（当前 `<old>`）」（分支版）
  5. 版本历史.md
       - 表头「模组版本 | `<old>`（… 与最新条目 `v<old>` 对齐）」
       - §2 速查表顶部插新行（Commit 先占「见 git log」）
       - §3 顶部插新条目骨架（标题 ### v<new> — 日期，不编号；Commit 见 git log）
       - §5 构建产物表：插新「（当前）」行；旧行若为「（当前）」降级为「同左（覆盖即部署）」，
         若为「（已发布）」（发布后升下一版）则原样保留

backfill 做的事：版本历史.md 最新版本 §2 行的「见 git log」与 §3 条目内
「| Commit | 见 git log |」→ `<hash>`。
流程：bump → 补条目正文 / 构建 / 部署 → commit → backfill <commit短hash> → commit & push。

约束：只升最后一段（patch +1）；纯文档/纯工具改动不升版本号，不要跑 bump。
规则依据：版本历史.md §1（维护约定 / 自引用限制 / 版本号与 mod_version 一一对应）。
"""
import datetime
import io
import re
import sys

GRADLE = 'gradle.properties'
DESIGN = '设计文档.md'
LIFE = '尸潮生命周期全解析.md'
README = 'README.md'
HIST = '版本历史.md'


def read(p):
    return io.open(p, encoding='utf-8', newline='').read()


def write(p, s):
    io.open(p, 'w', encoding='utf-8', newline='').write(s)


def sub_once(s, old, new, label):
    n = s.count(old)
    if n != 1:
        raise SystemExit('锚点失败 [%s]：期望 1 处，实际 %d 处：%r' % (label, n, old[:70]))
    return s.replace(old, new)


def cur_version():
    m = re.search(r'^mod_version=(\d+\.\d+\.\d+)[ \t]*$', read(GRADLE), flags=re.M)
    if not m:
        raise SystemExit('gradle.properties 未找到 mod_version=X.Y.Z')
    return m.group(1)


def parse(v):
    parts = v.split('.')
    if len(parts) != 3 or not all(x.isdigit() for x in parts):
        raise SystemExit('版本号格式应为 X.Y.Z：%r' % v)
    return tuple(int(x) for x in parts)


def cmd_bump(argv):
    dry, summary, pos = False, None, []
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == '--dry-run':
            dry = True
        elif a == '--summary':
            i += 1
            if i >= len(argv):
                raise SystemExit('--summary 缺少参数')
            summary = argv[i]
        elif a.startswith('--summary='):
            summary = a.split('=', 1)[1]
        elif a.startswith('--'):
            raise SystemExit('未知参数：%s' % a)
        else:
            pos.append(a)
        i += 1
    if len(pos) != 1:
        raise SystemExit('用法：python tools/bump_version.py bump <新版本> [--summary "一句话"] [--dry-run]')
    old, new = cur_version(), pos[0]
    o, n = parse(old), parse(new)
    if n[0] != o[0] or n[1] != o[1] or n[2] != o[2] + 1:
        raise SystemExit('只升最后一段（patch）：%s → %s 不允许' % (old, new))
    if summary is None:
        summary = '（一句话待补）'
    date = datetime.date.today().isoformat()
    changes = []

    # 1) gradle.properties
    s = read(GRADLE)
    s2 = re.sub(r'^mod_version=%s[ \t]*$' % re.escape(old), 'mod_version=%s' % new, s, flags=re.M)
    if s2 == s or s2.count('mod_version=%s' % new) != 1:
        raise SystemExit('gradle.properties 锚点失败')
    changes.append((GRADLE, s2))

    # 2) 设计文档 头部
    s = read(DESIGN)
    s = sub_once(s, '（当前 `%s`）' % old, '（当前 `%s`）' % new, '设计文档 头部版本')
    changes.append((DESIGN, s))

    # 3) 尸潮生命周期全解析 开头
    s = read(LIFE)
    s = sub_once(s, '对应模组版本 **%s**' % old, '对应模组版本 **%s**' % new, '尸潮生命周期 版本')
    changes.append((LIFE, s))

    # 4) README（主干版「如 `x`」，26.1.2 分支版「当前 `x`」）
    s = read(README)
    if '（如 `%s`）' % old in s:
        s = sub_once(s, '（如 `%s`）' % old, '（如 `%s`）' % new, 'README 版本例值')
    else:
        s = sub_once(s, '（当前 `%s`）' % old, '（当前 `%s`）' % new, 'README 分支版当前版本')
    changes.append((README, s))

    # 5) 版本历史
    s = read(HIST)
    # 5a 头部版本行
    old_hdr = '| 模组版本   | `%s`（`gradle.properties` → `mod_version`，与最新条目 `v%s` 对齐） |' % (old, old)
    new_hdr = '| 模组版本   | `%s`（`gradle.properties` → `mod_version`，与最新条目 `v%s` 对齐） |' % (new, new)
    s = sub_once(s, old_hdr, new_hdr, '版本历史 头部版本行')

    # 5b §2 速查表顶部新行
    m = re.search(r'^\| \*\*v%s\*\* \|.*\|[ \t]*$' % re.escape(old), s, flags=re.M)
    if not m:
        raise SystemExit('版本历史 §2 未找到 v%s 行' % old)
    row = '| **v%s** | %s | 见 git log | %s |' % (new, date, summary)
    s = s[:m.start()] + row + '\n' + s[m.start():]

    # 5c §3 顶部新条目骨架
    anchor = '### v%s — ' % old
    idx = s.find(anchor)
    if idx < 0:
        raise SystemExit('版本历史 §3 未找到 ### v%s 条目' % old)
    entry = (
        '### v%s — %s\n\n'
        '| 项目 | 值 |\n'
        '|------|-----|\n'
        '| Commit | 见 git log |\n'
        '| 类型 | 待补（fix / feat / refactor / docs） |\n'
        '| 变更规模 | 待补（git show --stat） |\n\n'
        '**这个版本做了什么**\n\n'
        '（待补）\n\n'
        '`mod_version` %s → **%s**（只升 patch）。\n\n'
        '**验证**：`./gradlew build` 通过；已部署 `1.21.1-尸潮test`；待用户实机确认。\n\n'
        '---\n\n'
    ) % (new, date, old, new)
    s = s[:idx] + entry + s[idx:]

    # 5d §5 构建产物表：插新「（当前）」行。
    # · 旧行是「（当前）」（开发中连续升版）→ 降级为普通行「同左（覆盖即部署）」
    # · 旧行是「（已发布）」（发布完成后再升下一版）→ 保留发布标记不动，只在它上面插新行
    mm = re.search(r'^\| `%s`（(当前|已发布)） \| `([^`]+)` \|.*$' % re.escape(old), s, flags=re.M)
    if not mm:
        raise SystemExit('版本历史 §5 未找到 `%s`（当前/已发布）行' % old)
    state, jar_old = mm.group(1), mm.group(2)
    jar_new = jar_old.replace(old, new)
    fname_new = jar_new.rsplit('/', 1)[-1]
    new_cur = '| `%s`（当前） | `%s` | `<测试实例>/mods/%s`（覆盖即部署） |' % (new, jar_new, fname_new)
    if state == '当前':
        old_plain = mm.group(0).replace('（当前）', '')
        old_plain2 = re.sub(r'\| `[^`]*`（覆盖即部署） \|[ \t]*$', '| 同左（覆盖即部署） |', old_plain)
        if old_plain2 == old_plain:
            raise SystemExit('版本历史 §5 旧当前行格式不符（未匹配「…（覆盖即部署）」列）')
        insert_text = new_cur + '\n' + old_plain2
    else:
        insert_text = new_cur + '\n' + mm.group(0)
    s = s[:mm.start()] + insert_text + s[mm.end():]
    changes.append((HIST, s))

    # 落盘（或 dry-run 只报告）
    print('升版 %s → %s（%s）%s' % (old, new, date, '  [dry-run]' if dry else ''))
    for path, _ in changes:
        print('  ✓ %s' % path)
    if dry:
        print('（dry-run：未写入任何文件）')
        return
    for path, content in changes:
        write(path, content)
    print('下一步：补 §3 新条目正文 / 构建 / 部署 → commit → python tools/bump_version.py backfill <commit短hash>')


def cmd_backfill(argv):
    dry = False
    pos = []
    for a in argv:
        if a == '--dry-run':
            dry = True
        elif a.startswith('--'):
            raise SystemExit('未知参数：%s' % a)
        else:
            pos.append(a)
    if len(pos) != 1 or not re.fullmatch(r'[0-9a-f]{7,40}', pos[0]):
        raise SystemExit('用法：python tools/bump_version.py backfill <commit短hash> [--dry-run]')
    h = pos[0]
    v = cur_version()
    s = read(HIST)

    # §2 最新版本行的「见 git log」（行尾还有「| 一句话 |」一格，故用 .* 吃掉）
    pat = re.compile(r'^(\| \*\*v%s\*\* \| [^|]+\| )见 git log( \| .*)$' % re.escape(v), flags=re.M)
    hits = pat.findall(s)
    if len(hits) != 1:
        raise SystemExit('版本历史 §2 的 v%s 行「见 git log」命中 %d 处（期望 1）' % (v, len(hits)))
    s = pat.sub(lambda m: m.group(1) + '`%s`' % h + m.group(2), s)

    # §3 最新版本条目里的 Commit 占位
    start = s.find('### v%s — ' % v)
    if start < 0:
        raise SystemExit('版本历史 §3 未找到 ### v%s 条目' % v)
    nxt = s.find('\n### v', start + 1)
    end = len(s) if nxt < 0 else nxt
    block = s[start:end]
    placeholder = '| Commit | 见 git log |'
    n_c = block.count(placeholder)
    if n_c != 1:
        raise SystemExit('v%s 条目里 Commit 占位命中 %d 处（期望 1；可能已回填）' % (v, n_c))
    s = s[:start] + block.replace(placeholder, '| Commit | `%s` |' % h) + s[end:]

    print('回填 %s → v%s%s' % (h, v, '  [dry-run]' if dry else ''))
    print('  ✓ 版本历史.md：§2 速查行 + §3 条目 Commit')
    if not dry:
        write(HIST, s)
    return


def main():
    if len(sys.argv) < 2:
        raise SystemExit('用法：python tools/bump_version.py bump <新版本> [...] | backfill <hash>')
    cmd = sys.argv[1]
    if cmd == 'bump':
        cmd_bump(sys.argv[2:])
    elif cmd == 'backfill':
        cmd_backfill(sys.argv[2:])
    else:
        raise SystemExit('未知子命令：%s（支持 bump / backfill）' % cmd)


if __name__ == '__main__':
    main()
