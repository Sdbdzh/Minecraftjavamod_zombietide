# -*- coding: utf-8 -*-
"""从 1.21.1 同步「共享实现」文件到 1.20.1 分支。

规则：
  - tools/platform_diff.txt 里列出的文件 = 平台差异文件，**不覆盖**（分支独立维护）
  - 其余 .java 文件 = 共享实现，**直接取 main 的版本**

用法（必须在 1.20.1 分支上运行）：
  python tools/sync_shared.py            # 同步
  python tools/sync_shared.py --dry-run  # 只看会改哪些，不动文件
"""
import datetime
import io
import os
import subprocess
import sys

DIFF_LIST = 'tools/platform_diff.txt'
ROOT = 'src/main/java'
BASE_BRANCH = '1.21.1'   # 基线分支（原 main）
BRANCH = '1.20.1'


def current_branch():
    return subprocess.check_output(['git', 'rev-parse', '--abbrev-ref', 'HEAD'],
                                   text=True).strip()


def load_diff_set():
    items = set()
    for line in io.open(DIFF_LIST, encoding='utf-8'):
        s = line.strip()
        if not s or s.startswith('#'):
            continue
        items.add(s.replace('\\', '/'))
    return items


def main():
    dry = '--dry-run' in sys.argv
    br = current_branch()
    if br != BRANCH:
        print('!! 当前分支是 %s，请在 %s 上运行' % (br, BRANCH))
        return 1

    diff_set = load_diff_set()
    if not diff_set:
        print('!! 差异清单为空，先运行 tools/gen_diff_list.py')
        return 1

    synced, skipped = [], 0
    for root, _, files in os.walk(ROOT):
        for fn in sorted(files):
            if not fn.endswith('.java'):
                continue
            path = os.path.join(root, fn).replace('\\', '/')
            rel = path[len(ROOT) + 1:]
            if rel in diff_set:
                skipped += 1
                continue
            cur = io.open(path, encoding='utf-8', newline='').read()
            try:
                main_content = subprocess.check_output(
                    ['git', 'show', BASE_BRANCH + ':' + path], text=True, stderr=subprocess.DEVNULL)
            except subprocess.CalledProcessError:
                print('  ? main 中不存在，跳过:', rel)
                continue
            if cur.replace('\r\n', '\n') == main_content.replace('\r\n', '\n'):
                continue
            if not dry:
                subprocess.check_call(['git', 'checkout', '1.21.1', '--', path])
            synced.append(rel)

    # ── 资源文件同步（语言键 / 音效 / 贴图 / 模型）──
    # 平台特有文件必须排除，否则会破坏 1.20.1 的加载
    RES_ROOT = 'src/main/resources'
    RES_EXCLUDE_PREFIX = ('META-INF/',)
    RES_EXCLUDE_FILE = {
        'enik_zombietide.mixins.json',   # 两版 Mixin 配置不同
        'enik_zombietide.refmap.json',   # 1.20.1 专有
        'pack.mcmeta',                   # pack_format 不同
    }
    res_synced = []
    if os.path.isdir(RES_ROOT):
        for root, _, files in os.walk(RES_ROOT):
            for fn in sorted(files):
                path = os.path.join(root, fn).replace('\\', '/')
                rel = path[len(RES_ROOT) + 1:]
                if rel.startswith(RES_EXCLUDE_PREFIX) or rel in RES_EXCLUDE_FILE:
                    continue
                try:
                    main_bytes = subprocess.check_output(
                        ['git', 'show', BASE_BRANCH + ':' + path], stderr=subprocess.DEVNULL)
                except subprocess.CalledProcessError:
                    continue   # main 没有 = 1.20.1 独有，保留
                cur_bytes = io.open(path, 'rb').read()
                if cur_bytes == main_bytes:
                    continue
                if not dry:
                    subprocess.check_call(['git', 'checkout', '1.21.1', '--', path])
                res_synced.append(rel)

    print('共享文件同步: %d 个%s' % (len(synced), '（dry-run，未写入）' if dry else ''))
    for r in synced[:20]:
        print('  ~', r)
    if len(synced) > 20:
        print('  ... 共 %d 个' % len(synced))
    print('平台差异文件跳过: %d 个' % skipped)
    print('资源文件同步: %d 个%s' % (len(res_synced), '（dry-run）' if dry else ''))
    for r in res_synced[:12]:
        print('  ~', r)
    if len(res_synced) > 12:
        print('  ... 共 %d 个' % len(res_synced))

    # 写同步锚点（供 check_sync.py 下次比对）
    # 【v0.2.200 修 #490】只有**确实同步了文件**才推进锚点。
    # 原来即使 0 个文件被同步（如清单为空、文件已一致）也会把锚点推到最新，
    # 下次 check_sync 会误判「已同步」，掩盖未完成的同步。
    # 键名沿用 main_commit（check_sync.py 读的就是它），语义为「基线分支（现 1.21.1）的提交」。
    total_changed = len(synced) + len(res_synced)
    if not dry:
        if total_changed == 0:
            print('未同步任何文件（已是最新或清单为空），不更新锚点。')
        else:
            head = subprocess.check_output(['git', 'rev-parse', '1.21.1'],
                                           text=True).strip()
            ver = ''
            try:
                for line in io.open('gradle.properties', encoding='utf-8'):
                    if line.startswith('mod_version='):
                        ver = line.strip().split('=', 1)[1]
                        break
            except OSError:
                pass
            ts = datetime.datetime.now().strftime('%Y-%m-%dT%H:%M:%S%z')
            io.open('tools/last_sync.txt', 'w', encoding='utf-8', newline='').write(
                'main_commit=%s\nsynced_at=%s\nmod_version=%s\n' % (head, ts, ver))
            print('已记录同步锚点: %s（共同步 %d 个文件）' % (head[:7], total_changed))

    print()
    print('下一步：跑编译验证')
    print('  ./gradlew compileJava --no-daemon -Dnet.minecraftforge.gradle.check.certs=false '
          '-Porg.gradle.java.installations.paths=<jdk17路径>')
    return 0


if __name__ == '__main__':
    sys.exit(main())
