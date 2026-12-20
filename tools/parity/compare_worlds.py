import sys, os, hashlib, collections, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from mcworld import chunks, section_blocks, block_entities

def opt(name, default=None, conv=str):
    if name in sys.argv:
        return conv(sys.argv[sys.argv.index(name) + 1])
    return default

VALUE_OPTS = ('--center', '--radius', '--ignore', '--dim', '--json')
args = []
skip = False
for i, a in enumerate(sys.argv[1:], 1):
    if skip:
        skip = False; continue
    if a in VALUE_OPTS:
        skip = True; continue
    if a.startswith('--'):
        continue
    args.append(a)

center = tuple(int(v) for v in opt('--center', '0,0').split(','))
radius = opt('--radius', None, int)
ignore = set(opt('--ignore', '').split(',')) - {''}
dim = opt('--dim', 'minecraft:overworld')
with_be = '--block-entities' in sys.argv
with_biomes = '--biomes' in sys.argv
json_out = opt('--json')

def strip_props(n):
    return n.split('[')[0]

def load(world):
    out = {}
    for cx, cz, c in chunks(world, dim):
        if cx is None or (c.get('Status') or c.get('status')) not in ('minecraft:full', 'full'):
            continue
        if radius is not None and max(abs(cx - center[0]), abs(cz - center[1])) > radius:
            continue
        h = hashlib.sha1()
        secs = {}
        for s in sorted(c.get('sections', []), key=lambda s: s['Y']):
            names, idx = section_blocks(s)
            if ignore:
                names = ['minecraft:air' if strip_props(n) in ignore else n for n in names]
            blocks = [names[i] for i in idx] if idx else [names[0]] * 4096
            secs[s['Y']] = blocks
            h.update(repr((s['Y'], blocks)).encode())
            if with_biomes:
                h.update(repr(s.get('biomes')).encode())
        bes = block_entities(c) if with_be else []
        if with_be:
            h.update(repr(bes).encode())
        out[(cx, cz)] = (h.hexdigest(), secs, bes)
    return out

a, b = load(args[0]), load(args[1])
if not a or not b:
    print('ERROR: no FULL chunks in %s' % (args[0] if not a else args[1]))
    sys.exit(2)
both = sorted(set(a) & set(b))
diff = [k for k in both if a[k][0] != b[k][0]]
print('chunks: A=%d B=%d both=%d identical=%d different=%d' % (len(a), len(b), len(both), len(both) - len(diff), len(diff)))
rings = collections.Counter(max(abs(x - center[0]), abs(z - center[1])) for x, z in diff)
total = collections.Counter(max(abs(x - center[0]), abs(z - center[1])) for x, z in both)
print('different per ring:', ' '.join('%d:%d/%d' % (r, rings[r], total[r]) for r in sorted(total) if rings[r]) or '-')

BLOB = {'stone', 'deepslate', 'tuff', 'granite', 'diorite', 'andesite', 'dirt', 'gravel', 'clay', 'sand',
        'coal_ore', 'iron_ore', 'copper_ore', 'gold_ore', 'redstone_ore', 'lapis_ore', 'diamond_ore', 'emerald_ore',
        'deepslate_coal_ore', 'deepslate_iron_ore', 'deepslate_copper_ore', 'deepslate_gold_ore',
        'deepslate_redstone_ore', 'deepslate_lapis_ore', 'deepslate_diamond_ore', 'deepslate_emerald_ore',
        'raw_iron_block', 'raw_copper_block'}
kinds_all = collections.Counter()
non_blob_chunks = set()
per_chunk = {}
examples = []
be_diffs = 0
for k in diff:
    sa, sb = a[k][1], b[k][1]
    kinds = collections.Counter()
    for y in sorted(set(sa) | set(sb)):
        ba, bb = sa.get(y), sb.get(y)
        if ba is None: ba = ['minecraft:air'] * 4096
        if bb is None: bb = ['minecraft:air'] * 4096
        if ba == bb:
            continue
        for i in range(4096):
            if ba[i] != bb[i]:
                kind = (strip_props(ba[i]).replace('minecraft:', ''), strip_props(bb[i]).replace('minecraft:', ''))
                kinds[kind] += 1
                if not (kind[0] in BLOB and kind[1] in BLOB):
                    non_blob_chunks.add(k)
                if len(examples) < 12 and not (kind[0] in BLOB and kind[1] in BLOB):
                    examples.append('chunk %s block (%d,%d,%d): %s | %s' % (
                        k, k[0] * 16 + (i & 15), y * 16 + (i >> 8), k[1] * 16 + ((i >> 4) & 15), ba[i], bb[i]))
    if with_be and a[k][2] != b[k][2]:
        be_diffs += 1
    kinds_all.update(kinds)
    per_chunk[k] = sum(kinds.values())

blob_blocks = sum(n for (ka, kb), n in kinds_all.items() if ka in BLOB and kb in BLOB)
print('differing blocks total: %d (ore/blob swaps: %d, other: %d)' % (
    sum(kinds_all.values()), blob_blocks, sum(kinds_all.values()) - blob_blocks))
print('chunks with non-blob differences: %d' % len(non_blob_chunks))
print('non-blob chunks per ring:', ' '.join('%d:%d' % (r, n) for r, n in sorted(collections.Counter(
    max(abs(x - center[0]), abs(z - center[1])) for x, z in non_blob_chunks).items())) or '-')
print('most common changes (A -> B):')
for (ka, kb), n in kinds_all.most_common(25):
    print('  %8d  %s -> %s' % (n, ka, kb))
if with_be:
    print('chunks with different block entities: %d' % be_diffs)
print('worst chunks:', ', '.join('%s:%d' % (k, n) for k, n in sorted(per_chunk.items(), key=lambda kv: -kv[1])[:10]) or '-')
for e in examples:
    print('  ' + e)

if json_out:
    with open(json_out, 'w') as f:
        json.dump({
            'a': args[0], 'b': args[1], 'center': center, 'radius': radius, 'dim': dim,
            'chunksA': len(a), 'chunksB': len(b), 'both': len(both), 'different': len(diff),
            'perRing': {str(r): [rings[r], total[r]] for r in sorted(total)},
            'changes': [[ka, kb, n] for (ka, kb), n in kinds_all.most_common(200)],
            'perChunk': {'%d,%d' % k: n for k, n in per_chunk.items()},
            'blockEntityChunks': be_diffs,
            'blobBlocks': blob_blocks,
            'nonBlobChunks': ['%d,%d' % k for k in sorted(non_blob_chunks)],
        }, f, indent=1)
