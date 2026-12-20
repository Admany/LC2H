import collections
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from mcworld import chunks, section_blocks

def arg(name, default=None):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default

A, B = sys.argv[1], sys.argv[2]
cx0, cz0 = map(int, arg('--center', '0,0').split(','))
R = int(arg('--radius', '8'))
DIM = arg('--dim', 'minecraft:overworld')

FLUIDAIR = {'minecraft:air', 'minecraft:cave_air', 'minecraft:water', 'minecraft:lava', 'minecraft:void_air'}
GROUND = {'minecraft:stone', 'minecraft:deepslate', 'minecraft:dirt', 'minecraft:gravel', 'minecraft:granite',
          'minecraft:diorite', 'minecraft:andesite', 'minecraft:tuff', 'minecraft:sand', 'minecraft:sandstone',
          'minecraft:clay', 'minecraft:grass_block', 'minecraft:calcite', 'minecraft:smooth_basalt',
          'minecraft:dripstone_block', 'minecraft:coarse_dirt', 'minecraft:podzol', 'minecraft:mud'}

def base(n):
    return n.split('[', 1)[0]

def is_ground(n):
    b = base(n)
    return b in GROUND or b.endswith('_ore') or b.startswith('minecraft:raw_')

def kind(a, b):
    ba, bb = base(a), base(b)
    if (ba in FLUIDAIR) != (bb in FLUIDAIR) and (is_ground(a) or is_ground(b)):
        return 'terrain'
    if is_ground(a) and is_ground(b):
        return 'blob'
    if any(t in ba + bb for t in ('leaves', '_log', 'flower', 'grass', 'fern', 'vine', 'bush', 'sapling', 'kelp', 'seagrass', 'mushroom', 'lily', 'tulip', 'poppy', 'dandelion', 'cane', 'bamboo')):
        return 'plant'
    if any(t in ba + bb for t in ('snow', 'ice', 'podzol', 'mycelium')):
        return 'surface'
    if any(t in ba + bb for t in ('brick', 'terracotta', 'glass', 'concrete', 'planks', 'slab', 'stairs', 'iron_bars', 'quartz', 'polished', 'cobble', 'wall', 'torch', 'lantern', 'rail', 'ladder', 'door', 'chest', 'spawner')):
        return 'lc'
    return 'other'

def load(world):
    out = {}
    for x, z, c in chunks(world, DIM):
        if x is None or abs(x - cx0) > R or abs(z - cz0) > R:
            continue
        if c.get('Status') not in ('minecraft:full', 'full'):
            continue
        secs = {}
        for s in c.get('sections', []):
            names, idx = section_blocks(s)
            secs[s['Y']] = [names[i] for i in idx] if idx is not None else [names[0]] * 4096
        out[(x, z)] = secs
    return out

wa, wb = load(A), load(B)
kinds = collections.Counter()
band = collections.defaultdict(collections.Counter)
terrain_chunks = collections.Counter()
terrain_dir = collections.Counter()
for k in sorted(set(wa) & set(wb)):
    sa, sb = wa[k], wb[k]
    for y in set(sa) | set(sb):
        ba, bb = sa.get(y), sb.get(y)
        if ba is None or bb is None or ba == bb:
            continue
        for i in range(4096):
            if ba[i] != bb[i]:
                kd = kind(ba[i], bb[i])
                kinds[kd] += 1
                by = (y * 16 + (i >> 8)) // 16 * 16
                band[kd][by] += 1
                if kd == 'terrain':
                    terrain_chunks[k] += 1
                    terrain_dir['B filled (A open -> B solid)' if base(ba[i]) in FLUIDAIR else 'B opened (A solid -> B open)'] += 1
print('kinds:', dict(kinds.most_common()))
print('terrain direction:', dict(terrain_dir))
for kd in ('terrain', 'blob', 'plant', 'lc'):
    if band[kd]:
        print('\n%s by y band:' % kd, ' '.join('%d:%d' % (y, n) for y, n in sorted(band[kd].items())))
print('\nchunks with terrain diffs: %d / %d' % (len(terrain_chunks), len(set(wa) & set(wb))))
print('top terrain chunks:', ', '.join('%s:%d' % (k, n) for k, n in terrain_chunks.most_common(15)))
print('\nterrain diff map (x ->, z down), centre marked @:')
for z in range(cz0 - R, cz0 + R + 1):
    row = ''
    for x in range(cx0 - R, cx0 + R + 1):
        n = terrain_chunks.get((x, z), 0)
        row += '@' if (x, z) == (cx0, cz0) and n == 0 else ('#' if n > 1000 else '+' if n > 100 else '.' if n > 0 else ' ')
    print('|' + row + '|')
