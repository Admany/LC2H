import gzip, zlib, struct, os, glob

def _read(buf, pos, tag):
    if tag == 1: return struct.unpack_from('>b', buf, pos)[0], pos + 1
    if tag == 2: return struct.unpack_from('>h', buf, pos)[0], pos + 2
    if tag == 3: return struct.unpack_from('>i', buf, pos)[0], pos + 4
    if tag == 4: return struct.unpack_from('>q', buf, pos)[0], pos + 8
    if tag == 5: return struct.unpack_from('>f', buf, pos)[0], pos + 4
    if tag == 6: return struct.unpack_from('>d', buf, pos)[0], pos + 8
    if tag == 7:
        n = struct.unpack_from('>i', buf, pos)[0]; return buf[pos + 4:pos + 4 + n], pos + 4 + n
    if tag == 8:
        n = struct.unpack_from('>H', buf, pos)[0]; return buf[pos + 2:pos + 2 + n].decode('utf-8', 'replace'), pos + 2 + n
    if tag == 9:
        t = buf[pos]; n = struct.unpack_from('>i', buf, pos + 1)[0]; pos += 5; out = []
        for _ in range(n):
            v, pos = _read(buf, pos, t); out.append(v)
        return out, pos
    if tag == 10:
        out = {}
        while True:
            t = buf[pos]; pos += 1
            if t == 0: return out, pos
            n = struct.unpack_from('>H', buf, pos)[0]; name = buf[pos + 2:pos + 2 + n].decode('utf-8', 'replace'); pos += 2 + n
            out[name], pos = _read(buf, pos, t)
    if tag == 11:
        n = struct.unpack_from('>i', buf, pos)[0]; return list(struct.unpack_from('>%di' % n, buf, pos + 4)), pos + 4 + 4 * n
    if tag == 12:
        n = struct.unpack_from('>i', buf, pos)[0]; return list(struct.unpack_from('>%dq' % n, buf, pos + 4)), pos + 4 + 8 * n
    raise ValueError(tag)

def nbt(buf):
    t = buf[0]; n = struct.unpack_from('>H', buf, 1)[0]
    return _read(buf, 3 + n, t)[0]

def level_dat(world):
    return nbt(gzip.open(os.path.join(world, 'level.dat')).read())['Data']

def region_folder(world, dim='minecraft:overworld'):
    modern = os.path.join(world, 'dimensions', *(dim or 'minecraft:overworld').replace('overworld', 'overworld').split(':'), 'region') if dim else None
    if modern and os.path.isdir(modern):
        return modern
    if dim in ('', 'overworld'):
        alt = os.path.join(world, 'dimensions', 'minecraft', 'overworld', 'region')
        if os.path.isdir(alt):
            return alt
    if dim in ('', 'minecraft:overworld', 'overworld'):
        return os.path.join(world, 'region')
    if dim == 'minecraft:the_nether':
        return os.path.join(world, 'DIM-1', 'region')
    if dim == 'minecraft:the_end':
        return os.path.join(world, 'DIM1', 'region')
    ns, name = dim.split(':', 1)
    return os.path.join(world, 'dimensions', ns, name, 'region')

def chunks(world, dim='minecraft:overworld'):
    folder = region_folder(world, dim)
    for path in glob.glob(os.path.join(glob.escape(folder), 'r.*.mca')):
        data = open(path, 'rb').read()
        if len(data) < 8192: continue
        for i in range(1024):
            loc = struct.unpack_from('>I', data, 4 * i)[0]
            off = (loc >> 8) * 4096
            if off == 0: continue
            length, comp = struct.unpack_from('>IB', data, off)
            raw = data[off + 5:off + 4 + length]
            try:
                if comp & 128:
                    cx = (int(os.path.basename(path).split('.')[1]) << 5) + (i & 31)
                    cz = (int(os.path.basename(path).split('.')[2]) << 5) + (i >> 5)
                    raw = open(os.path.join(folder, 'c.%d.%d.mcc' % (cx, cz)), 'rb').read()
                    comp &= 127
                c = nbt(zlib.decompress(raw) if comp == 2 else gzip.decompress(raw) if comp == 1 else raw)
            except Exception as e:
                yield None, None, {'error': str(e), 'file': path, 'index': i}; continue
            yield c.get('xPos'), c.get('zPos'), c

def unpack(longs, bits, count):
    per = 64 // bits; mask = (1 << bits) - 1; out = []
    for l in longs:
        l &= 0xFFFFFFFFFFFFFFFF
        for _ in range(per):
            out.append(l & mask); l >>= bits
            if len(out) == count: return out
    return out

def block_name(p):
    if not isinstance(p, dict):
        return p
    name = p.get('Name') or p.get('name') or p.get('id') or p.get('') or repr(sorted(p.items()))
    props = p.get('Properties') or p.get('properties')
    if props:
        name += '[' + ','.join('%s=%s' % kv for kv in sorted(props.items())) + ']'
    return name

def section_blocks(section):
    bs = section.get('block_states')
    if not bs: return ['minecraft:air'], None
    names = [block_name(p) for p in bs['palette']]
    data = bs.get('data')
    if not data: return names, None
    bits = max(4, (len(names) - 1).bit_length())
    return names, unpack(data, bits, 4096)

def block_entities(chunk):
    out = []
    for be in chunk.get('block_entities', []) or []:
        out.append((be.get('x'), be.get('y'), be.get('z'), be.get('id')))
    return sorted(out, key=lambda t: (t[0] or 0, t[1] or 0, t[2] or 0, t[3] or ''))
