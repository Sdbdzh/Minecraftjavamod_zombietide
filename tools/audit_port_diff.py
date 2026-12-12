#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""逐行分类 1.20.1 移植分支（src1201）相对主线（src/main）的差异。

目的：把「纯 API 平移」和「可能改变行为的改动」分开，避免靠猜。
输出里 `未归类` 计数 > 0 的行就是需要人工确认的可疑改动。

用法：
    python tools/audit_port_diff.py
"""
import difflib
import glob
import io
import os
import re

# 已确认的「纯 API 平移」模式（命中即视为等价改写，来源见 tools/ 说明与提交记录）
API = [
    r'^import net\.neoforged', r'^import net\.minecraftforge', r'^package ',
    r'EventBusSubscriber', r'SubscribeEvent',
    r'setData\(', r'set(Player|Villager)HordeData\(',
    r'PLAYER_HORDE', r'VILLAGER_HORDE', r'FACTORY', r'::load', r'::new',
    r'fromNamespaceAndPath', r'new ResourceLocation',
    r'DeferredHolder', r'RegistryObject', r'DeferredRegister', r'Registries\.',
    r'ForgeRegistries', r'IEventBus', r'ModContainer', r'FMLJavaModLoadingContext',
    r'Holder\.direct', r'Holder<SoundEvent>', r'get\(\)',
    r'TickEvent', r'Phase\.', r'ClientTickEvent', r'ServerTickEvent',
    r'PlayerSleepInBedEvent', r'CanPlayerSleepEvent', r'setProblem', r'setResult',
    r'SpawnPlacementCheck', r'Result\.', r'MobSpawnType', r'finalizeSpawn',
    r'mouseScrolled', r'scrollX', r'scrollY', r'delta', r'renderDebug', r'DebugOverlay',
    r'addVertex', r'setColor', r'\.vertex\(', r'\.color\(',
    r'ResourceLocation', r'CustomPacketPayload', r'StreamCodec',
    r'RegisterPayloadHandlersEvent', r'SimpleChannel', r'NetworkRegistry',
    r'consumerMainThread', r'enqueueWork', r'context\.player\(\)', r'ctx\.getSender\(\)',
    r'ClientboundSoundPacket', r'playToPlayer', r'playOnEntity', r'playAtPosition',
    r'toTag', r'fromTag', r'CompoundTag', r'FriendlyByteBuf',
    r'^\s*//', r'^\s*\*', r'^\s*/\*', r'^\s*$',
]
api_re = re.compile('|'.join('(?:%s)' % p for p in API))


def main():
    rows = []
    for f in sorted(glob.glob('src1201/java/**/*.java', recursive=True)):
        rel = os.path.relpath(f, 'src1201/java')
        m = os.path.join('src/main/java', rel)
        if not os.path.exists(m):
            rows.append((rel, 'main 里没有', 0, []))
            continue
        a = io.open(m, encoding='utf-8').read().split('\n')
        b = io.open(f, encoding='utf-8').read().split('\n')
        py = list(difflib.unified_diff(a, b, lineterm='', n=0))
        changed = [l for l in py
                   if l[:1] in '+-' and not l.startswith(('+++', '---'))]
        unclassified = [l for l in changed if not api_re.search(l[1:])]
        rows.append((rel, 'diff' if changed else 'same', len(changed), unclassified))

    print('%-52s %-6s %6s %8s' % ('file', 'state', 'chg', 'unclassified'))
    for rel, st, n, un in rows:
        if st == 'same':
            continue
        print('%-52s %-6s %6d %8d' % (rel, st, n, len(un)))
        for l in un[:40]:
            print('        ', l[:160])
    print()
    print('完全一致的文件数: %d / %d' % (sum(1 for r in rows if r[1] == 'same'), len(rows)))
    print('存在未归类改动的文件数: %d' % sum(1 for r in rows if r[3]))


if __name__ == '__main__':
    main()
