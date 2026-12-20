import collections
import sys

def load(path):
    out = {}
    with open(path, encoding='utf-8') as f:
        for line in f:
            parts = line.split()
            if not parts:
                continue
            out[parts[0]] = dict(p.split('=', 1) for p in parts[1:])
    return out

a, b = load(sys.argv[1]), load(sys.argv[2])
show = int(sys.argv[sys.argv.index('--show') + 1]) if '--show' in sys.argv else 20
groups = collections.Counter()
flips = []
examples = []
for k in a:
    if k not in b or a[k] == b[k]:
        continue
    fields = sorted(f for f in a[k] if a[k].get(f) != b[k].get(f))
    groups['+'.join(fields)] += 1
    if 'City' in fields:
        flips.append('%s %s->%s' % (k, a[k]['City'], b[k]['City']))
    if len(examples) < show:
        examples.append('%s: ' % k + ', '.join('%s %s->%s' % (f, a[k].get(f), b[k].get(f)) for f in fields))
print('plans differing: %d / %d' % (sum(groups.values()), len(a)))
for g, n in groups.most_common():
    print('%5d  %s' % (n, g))
print('city flips (%d): %s' % (len(flips), '; '.join(flips)))
for e in examples:
    print('  ' + e)
