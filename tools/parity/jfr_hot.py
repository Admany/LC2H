import sys, re, collections

top = int(sys.argv[sys.argv.index('--top') + 1]) if '--top' in sys.argv else 30
prefixes = tuple((sys.argv[sys.argv.index('--prefix') + 1] if '--prefix' in sys.argv else 'org.admany.,mcjty.').split(','))

events = []
cur = None
in_stack = False
for line in sys.stdin:
    s = line.strip()
    if s.endswith('{') and s.startswith('jdk.'):
        cur = {'type': s[:-1].strip(), 'frames': [], 'thread': '', 'weight': 0}
        in_stack = False
        continue
    if cur is None:
        continue
    if s.startswith('sampledThread') or s.startswith('eventThread'):
        m = re.search(r'"([^"]*)"', s)
        if m: cur['thread'] = m.group(1)
    elif s.startswith('weight'):
        m = re.search(r'=\s*([\d.,]+)\s*(bytes|kB|MB|GB)?', s)
        if m:
            v = float(m.group(1).replace(',', ''))
            mult = {'kB': 1024, 'MB': 1024 ** 2, 'GB': 1024 ** 3}.get(m.group(2), 1)
            cur['weight'] = v * mult
    elif s.startswith('stackTrace = ['):
        in_stack = True
    elif in_stack and s.startswith(']'):
        in_stack = False
    elif in_stack and s and s != '...':
        cur['frames'].append(re.sub(r'\s+line:.*$', '', s))
    elif s == '}':
        events.append(cur)
        cur = None

def group(t):
    t = re.sub(r'[-#]?\d+$', '', t)
    return re.sub(r'\d+', 'N', t)

exe = [e for e in events if e['type'] == 'jdk.ExecutionSample']
alloc = [e for e in events if e['type'] == 'jdk.ObjectAllocationSample']
print('execution samples: %d, allocation samples: %d' % (len(exe), len(alloc)))
if exe:
    print('\n-- samples per thread group')
    for g, n in collections.Counter(group(e['thread']) for e in exe).most_common(12):
        print('%7d %5.1f%%  %s' % (n, 100.0 * n / len(exe), g))
    print('\n-- hottest self frames')
    for f, n in collections.Counter(e['frames'][0] for e in exe if e['frames']).most_common(top):
        print('%7d %5.1f%%  %s' % (n, 100.0 * n / len(exe), f))
    print('\n-- first %s frame (inclusive responsibility)' % ','.join(prefixes))
    resp = collections.Counter()
    for e in exe:
        for f in e['frames']:
            if f.startswith(prefixes):
                resp[f] += 1
                break
        else:
            resp['(none: vanilla/JDK only)'] += 1
    for f, n in resp.most_common(top):
        print('%7d %5.1f%%  %s' % (n, 100.0 * n / len(exe), f))
if alloc:
    total = sum(e['weight'] for e in alloc) or 1
    print('\n-- allocation weight by first %s frame (total %.1f GB sampled weight)' % (','.join(prefixes), total / 1024 ** 3))
    resp = collections.Counter()
    for e in alloc:
        for f in e['frames']:
            if f.startswith(prefixes):
                resp[f] += e['weight']
                break
        else:
            resp['(none: vanilla/JDK only)'] += e['weight']
    for f, w in resp.most_common(top):
        print('%8.1f MB %5.1f%%  %s' % (w / 1024 ** 2, 100.0 * w / total, f))
