# -*- coding: utf-8 -*-
"""生成 1.20.1 分支相对 main 的平台差异文件清单"""
import io
import os
import subprocess

ROOT = 'src/main/java'
diff, same, missing = [], [], []

for root, _, files in os.walk(ROOT):
    for fn in sorted(files):
        if not fn.endswith('.java'):
            continue
        path = os.path.join(root, fn).replace('\\', '/')
        cur = io.open(path, encoding='utf-8', newline='').read()
        try:
            main_content = subprocess.check_output(
                ['git', 'show', 'main:' + path],
                text=True, stderr=subprocess.DEVNULL)
        except subprocess.CalledProcessError:
            missing.append(path)
            continue
        # 归一化行尾再比
        if main_content.replace('\r\n', '\n') == cur.replace('\r\n', '\n'):
            same.append(path)
        else:
            diff.append(path)

out = [
    '# 1.20.1 分支相对 main 的「平台差异文件」清单',
    '#',
    '# 这些文件在 1.20.1-forge 分支有独立的 API 适配版本，tools/sync_shared.py 不会覆盖它们；',
    '# 清单之外的文件视为「共享实现」，同步时直接从 main 取（git checkout main -- <path>）。',
    '#',
    '# 新增/删除平台差异文件时，请同步更新本清单。',
    '',
]
out += [p.replace('src/main/java/', '') for p in sorted(diff)]
io.open('tools/platform_diff.txt', 'w', encoding='utf-8', newline='').write('\n'.join(out) + '\n')

print('差异文件（需独立维护）:', len(diff))
print('共享文件（自动同步）:', len(same))
if missing:
    print('main 中不存在的文件:', len(missing), missing[:3])
