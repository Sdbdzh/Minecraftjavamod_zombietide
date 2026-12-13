# -*- coding: utf-8 -*-
"""生成 1.20.1 分支相对 1.21.1（原 main）的平台差异文件清单

【v0.2.200 修 #490】
- 基线分支名不再硬编码 main（已改名为 1.21.1）
- 改为**合并模式**：保留 platform_diff.txt 里已有的人工条目，只把自动扫描结果并入，
  避免「跑一次脚本把手工加的条目冲掉」
"""
import io
import os
import subprocess

ROOT = 'src/main/java'
BASE_BRANCH = '1.21.1'          # 原 main
LIST_PATH = 'tools/platform_diff.txt'

diff, same, missing = [], [], []

for root, _, files in os.walk(ROOT):
    for fn in sorted(files):
        if not fn.endswith('.java'):
            continue
        path = os.path.join(root, fn).replace('\\', '/')
        cur = io.open(path, encoding='utf-8', newline='').read()
        try:
            base_content = subprocess.check_output(
                ['git', 'show', BASE_BRANCH + ':' + path],
                text=True, stderr=subprocess.DEVNULL)
        except subprocess.CalledProcessError:
            missing.append(path)
            continue
        # 归一化行尾再比
        if base_content.replace('\r\n', '\n') == cur.replace('\r\n', '\n'):
            same.append(path)
        else:
            diff.append(path)

# 读取现有清单里的人工条目（跳过注释与空行）
existing = set()
if os.path.isfile(LIST_PATH):
    for line in io.open(LIST_PATH, encoding='utf-8'):
        line = line.strip()
        if line and not line.startswith('#'):
            existing.add(line)

auto = set(p.replace('src/main/java/', '') for p in diff)
merged = sorted(auto | existing)
manual_only = sorted(existing - auto)

out = [
    '# 1.20.1 分支相对 %s 的「平台差异文件」清单' % BASE_BRANCH,
    '#',
    '# 这些文件在 1.20.1 分支有独立的 API 适配版本，tools/sync_shared.py 不会覆盖它们；',
    '# 清单之外的文件视为「共享实现」，同步时直接从 %s 取（git checkout %s -- <path>）。'
    % (BASE_BRANCH, BASE_BRANCH),
    '#',
    '# 新增/删除平台差异文件时，请同步更新本清单。',
    '# 本脚本为「合并模式」：手工加进来的条目不会被清掉（只会提示已不再差异）。',
    '',
]
out += merged
io.open(LIST_PATH, 'w', encoding='utf-8', newline='').write('\n'.join(out) + '\n')

print('差异文件（自动判定，需独立维护）:', len(diff))
print('共享文件（自动同步）:', len(same))
print('清单总条目:', len(merged), '（其中手工保留:', len(manual_only), '）')
if manual_only:
    print('  以下条目已不再有差异，但按「保留人工」策略未被删除：', manual_only[:5])
if missing:
    print('基线分支中不存在的文件:', len(missing), missing[:3])
