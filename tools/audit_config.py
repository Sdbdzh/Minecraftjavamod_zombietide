# -*- coding: utf-8 -*-
"""配置「五联体」一致性审计（1.21.1 主干；提交 / 发布前自检）。

防「加字段漏一处」回归：世界配置分散在多处，历史上出现过 logEnabled 漏网络载荷、
TOML 字段数漂移、Codec 缺省值与 defaults() 不一致等。本脚本静态解析源码交叉比对：

  A 语言文件：zh_cn / en_us 键集合完全一致；Java 字面量引用的 zombietide.* 键两边都存在
  B record ↔ Codec：6 个子 record + 顶层 ZombietideConfig 的字段名与顺序 == 各自 CODEC
  C TOML：write() 各 [section] 字段 == read() 的 section.field == 对应 record 分量（名与顺序）
  D 网络载荷 ConfigCodec：encode / decode 字段数、顺序、读写类型逐项一致；
    encode 覆盖全部「展平访问器」对应的 record 分量（只允许白名单里的纯本机字段不同步：
    HudConfig.zombieFaceX / zombieFaceY / zombieFaceSize —— decode 侧填默认值）

用法（仓库根目录，1.21.1 分支）：python tools/audit_config.py
返回码 0 = 全部通过；1 = 有失败（打印差异）。
"""
import glob
import io
import json
import re
import sys

CFG = 'src/main/java/com/enik/zombietide/config/ZombietideConfig.java'
TOML = 'src/main/java/com/enik/zombietide/config/ZombietideConfigToml.java'
MSG = 'src/main/java/com/enik/zombietide/network/ModMessages.java'
ZH = 'src/main/resources/assets/enik_zombietide/lang/zh_cn.json'
EN = 'src/main/resources/assets/enik_zombietide/lang/en_us.json'

SEC2REC = {
    'player': 'PlayerHordeConfig',
    'villager': 'VillagerHordeConfig',
    'spawn': 'SpawnConfig',
    'world': 'WorldConfig',
    'warning': 'WarningConfig',
    'hud': 'HudConfig',
}
# 纯本机字段：不进网络载荷（decode 侧由 ModMessages 填默认值 -1 / 4 / 40）
NETWORK_LOCAL_ONLY = {('hud', 'zombieFaceX'), ('hud', 'zombieFaceY'), ('hud', 'zombieFaceSize')}


def read(p):
    return io.open(p, encoding='utf-8').read()


def strip_comments(s):
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = re.sub(r'//[^\n]*', '', s)
    return s


def parse_records(cfg):
    recs = {}
    for m in re.finditer(r'public record (\w+)\((.*?)\)\s*\{', cfg, flags=re.S):
        name = strip_comments(m.group(2))
        hdr = m.group(2).split(')')[0]
        hdr = re.sub(r'//[^\n]*', '', re.sub(r'/\*.*?\*/', '', hdr, flags=re.S))
        if m.group(1) == 'ZombietideConfig':
            comps = re.findall(r'\b(?:PlayerHordeConfig|VillagerHordeConfig|SpawnConfig|WorldConfig'
                               r'|WarningConfig|HudConfig)\s+(\w+)', hdr)
        else:
            comps = re.findall(r'\b(?:int|boolean|float|String|long)\s+(\w+)', hdr)
        recs[m.group(1)] = comps
    return recs


def parse_codec_names(src, rec):
    m = re.search(r'public static final Codec<%s> CODEC = RecordCodecBuilder\.create\('
                  r'instance -> instance\.group\((.*?)\)\.apply' % re.escape(rec), src, flags=re.S)
    if not m:
        return None
    return re.findall(r'(?:fieldOf|optionalFieldOf)\("(\w+)"', m.group(1))


def parse_toml_write(src):
    body = src[src.index('static void write('):src.index('static ZombietideConfig read(')]
    secs, cur = {}, None
    for ln in body.splitlines():
        m = re.search(r'sb\.append\("\[(\w+)\]', ln)
        if m:
            cur = m.group(1)
            secs[cur] = []
            continue
        m = re.search(r'sb\.append\("(\w+) = "\)', ln)
        if m and cur is not None:
            secs[cur].append(m.group(1))
    return secs


def parse_toml_read(src):
    body = src[src.index('static ZombietideConfig read('):]
    out = {}
    for sec, fld in re.findall(r'TomlFile\.\w+\(m,\s*"(\w+)\.(\w+)"', body):
        out.setdefault(sec, []).append(fld)
    return out


def slice_config_codec(mm):
    start = mm.index('class ConfigCodec')
    end = mm.index('@SubscribeEvent', start)
    return mm[start:end]


def main():
    cfg, toml, mm = read(CFG), read(TOML), read(MSG)
    failures = []
    notes = []

    def check(ok, ok_msg, fail_msg=''):
        if ok:
            print('[PASS] ' + ok_msg)
        else:
            print('[FAIL] ' + (fail_msg or ok_msg))
            failures.append(fail_msg or ok_msg)

    # ---------- A. 语言文件 ----------
    zh, en = json.load(io.open(ZH, encoding='utf-8')), json.load(io.open(EN, encoding='utf-8'))
    only_zh, only_en = sorted(set(zh) - set(en)), sorted(set(en) - set(zh))
    check(not only_zh and not only_en,
          '语言文件 zh/en 键集合一致（各 %d 键）' % len(zh),
          '语言文件 zh/en 键集合不一致：仅 zh=%s 仅 en=%s' % (only_zh[:8], only_en[:8]))
    lits = set()
    for p in glob.glob('src/main/java/**/*.java', recursive=True):
        for k in re.findall(r'"(zombietide\.[a-z0-9_.]+)"', read(p)):
            if not k.endswith('.'):
                lits.add(k)
    miss = sorted(k for k in lits if k not in zh or k not in en)
    check(not miss, 'Java 引用的 zombietide.* 字面量键 zh/en 均存在（%d 个）' % len(lits),
          'Java 引用了语言文件缺的键：%s' % miss[:10])

    # ---------- B. record ↔ Codec ----------
    recs = parse_records(cfg)
    sub = [r for r in SEC2REC.values()]
    missing_rec = [r for r in sub if r not in recs]
    check(not missing_rec and 'ZombietideConfig' in recs,
          '解析到 6 个子 record + 顶层 ZombietideConfig（分量 %d 个）'
          % sum(len(recs.get(r, [])) for r in sub),
          '缺少 record 定义：%s' % missing_rec)
    for r in ['ZombietideConfig'] + sub:
        if r not in recs:
            continue
        names = parse_codec_names(cfg, r)
        comps = recs[r]
        ok = names == comps
        check(ok, '%s：record 分量 == CODEC 字段（顺序一致，%d 个）' % (r, len(comps)),
              '%s record/CODEC 不一致：record=%s codec=%s' % (r, comps, names))

    # ---------- C. TOML ----------
    tw, tr = parse_toml_write(toml), parse_toml_read(toml)
    for sec, rec in SEC2REC.items():
        w, rd, rc = tw.get(sec, []), tr.get(sec, []), recs.get(rec, [])
        same = (w == rd == rc) and bool(w)
        check(same, 'TOML [%s] write == read == %s 分量（%d 个）' % (sec, rec, len(w)),
              'TOML [%s] 不一致：write=%s read=%s record=%s' % (sec, w, rd, rc))
    extra_secs = (set(tw) | set(tr)) - set(SEC2REC)
    check(not extra_secs, 'TOML 无未登记的 section（%s）' % '/'.join(SEC2REC),
          'TOML 出现未登记 section：%s' % sorted(extra_secs))

    # ---------- D. 网络载荷 ConfigCodec ----------
    block = slice_config_codec(mm)
    enc = block[block.index('public void encode('):block.index('public ZombietideConfig decode(')]
    dec = block[block.index('public ZombietideConfig decode('):]
    writes = re.findall(r'buf\.write(Boolean|Int|Float|Utf)\(c\.(\w+)\(\)', enc)
    reads = re.findall(r'\b(?:boolean|int|float|String)\s+(\w+)\s*=\s*buf\.read(Boolean|Int|Float|Utf)\(', dec)
    kind = {'Boolean': 'boolean', 'Int': 'int', 'Float': 'float', 'Utf': 'String'}
    check(len(writes) == len(reads) and all(kind[w[0]] == kind[r[1]] for w, r in zip(writes, reads)),
          'ConfigCodec encode/decode 字段数=%d 且逐项类型一致' % len(writes),
          'ConfigCodec 读写不一致：encode=%d decode=%d；第 1 处类型错=%s'
          % (len(writes), len(reads),
             next((('%s/%s' % (w, r)) for w, r in zip(writes, reads) if kind[w[0]] != kind[r[1]]), '无')))

    # 展平访问器：单行 delegate；其它（如带钳制的 despawnSeconds()）要求同名 public 方法
    deleg = re.findall(r'public\s+(?:boolean|int|float|String)\s+(\w+)\(\)\s*\{\s*return\s+'
                       r'(player|villager|spawn|world|warning|hud)\.(\w+)\(\);\s*\}', cfg)
    acc_by_comp = {(sec, comp): name for name, sec, comp in deleg}
    expected, unexposed = [], []
    for sec, rec in SEC2REC.items():
        for comp in recs[rec]:
            if (sec, comp) in acc_by_comp:
                expected.append(acc_by_comp[(sec, comp)])
            elif re.search(r'public\s+[\w<>]+\s+%s\s*\(' % re.escape(comp), cfg):
                expected.append(comp)
            else:
                unexposed.append((sec, comp))
    check(set(unexposed) == NETWORK_LOCAL_ONLY,
          '未进网络载荷的字段 == 本机白名单（%s）' % ', '.join(sorted(c for _, c in NETWORK_LOCAL_ONLY)),
          '本机字段白名单不符：实际未暴露=%s（期望 %s）' % (sorted(unexposed), sorted(NETWORK_LOCAL_ONLY)))
    wn = [n for _, n in writes]
    miss_w, extra_w, dup_w = sorted(set(expected) - set(wn)), sorted(set(wn) - set(expected)), \
        sorted({n for n in wn if wn.count(n) > 1})
    check(not miss_w and not extra_w and not dup_w and len(writes) == len(expected),
          'ConfigCodec encode 覆盖全部 %d 个字段（无漏无多无重复）' % len(expected),
          'ConfigCodec 字段覆盖不符：漏=%s 多=%s 重复=%s' % (miss_w, extra_w, dup_w))

    for n in notes:
        print('[INFO] ' + n)
    print('=' * 52)
    if failures:
        print('FAIL：%d 项未通过' % len(failures))
        return 1
    print('ALL PASS（0 项失败）')
    return 0


if __name__ == '__main__':
    sys.exit(main())
