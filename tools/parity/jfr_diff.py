import collections
import re
import subprocess
import sys

def arg(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default

JFR = arg('--jfr', r'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\jfr.exe')
TOP = int(arg('--top', '25'))
PREFIXES = tuple(arg('--prefix', 'mcjty.,org.admany.').split(','))

def load(path):
    out = subprocess.run([JFR, 'print', '--events', 'jdk.ExecutionSample,jdk.ObjectAllocationSample',
                          '--stack-depth', '64', path], capture_output=True, text=True, errors='replace').stdout
    exe_self, exe_incl, alloc_site = collections.Counter(), collections.Counter(), collections.Counter()
    n_exe, alloc_total = 0, 0.0
    cur, in_stack = None, False
    for line in out.splitlines():
        s = line.strip()
        if s.startswith('jdk.') and s.endswith('{'):
            cur = {'t': s[:-1].strip(), 'f': [], 'w': 0.0}
            in_stack = False
            continue
        if cur is None:
            continue
        if s.startswith('weight'):
            m = re.search(r'=\s*([\d.,]+)\s*(bytes|kB|MB|GB)?', s)
            if m:
                cur['w'] = float(m.group(1).replace(',', '')) * {'kB': 1024, 'MB': 1024 ** 2, 'GB': 1024 ** 3}.get(m.group(2), 1)
        elif s.startswith('stackTrace = ['):
            in_stack = True
        elif in_stack and s.startswith(']'):
            in_stack = False
        elif in_stack and s and s != '...':
            cur['f'].append(re.sub(r'\s+line:.*$', '', s))
        elif s == '}':
            f = cur['f']
            if cur['t'] == 'jdk.ExecutionSample' and f:
                n_exe += 1
                exe_self[f[0]] += 1
                for fr in dict.fromkeys(f):
                    if fr.startswith(PREFIXES):
                        exe_incl[fr] += 1
            elif cur['t'] == 'jdk.ObjectAllocationSample':
                alloc_total += cur['w']
                site = next((fr for fr in f if fr.startswith(PREFIXES)), '(vanilla/JDK only)')
                alloc_site[site] += cur['w']
            cur = None
    return n_exe, exe_self, exe_incl, alloc_total, alloc_site

def table(title, a, at, b, bt):
    print('\n-- ' + title + '  (A%  B%  B-A)')
    keys = set(a) | set(b)
    rows = sorted(keys, key=lambda k: -abs(100.0 * b[k] / max(bt, 1) - 100.0 * a[k] / max(at, 1)))
    for k in rows[:TOP]:
        pa, pb = 100.0 * a[k] / max(at, 1), 100.0 * b[k] / max(bt, 1)
        print('%6.2f %6.2f %+7.2f  %s' % (pa, pb, pb - pa, k))

A = load(sys.argv[1])
B = load(sys.argv[2])
print('A=%s exe=%d alloc=%.1f GB' % (sys.argv[1], A[0], A[3] / 1024 ** 3))
print('B=%s exe=%d alloc=%.1f GB' % (sys.argv[2], B[0], B[3] / 1024 ** 3))
table('self time', A[1], A[0], B[1], B[0])
table('inclusive time, %s frames' % ','.join(PREFIXES), A[2], A[0], B[2], B[0])
table('allocation by first %s frame' % ','.join(PREFIXES), A[4], A[3], B[4], B[3])
