"""List references to clock settings and time updates in GT6 firmware APKs."""
import argparse
import re
from struct import unpack_from
from zipfile import ZipFile


def inspect(data, pattern, context, dump=None):
    def u32(p): return unpack_from('<I', data, p)[0]
    def u16(p): return unpack_from('<H', data, p)[0]

    def leb(p):
        value = 0
        for n in range(5):
            byte = data[p+n]
            value |= (byte & 127) << (7*n)
            if byte < 128:
                return value, p+n+1
        raise ValueError('bad DEX integer')

    ns, strings, _, types, _, _, nf, fields, nm, methods, nc, classes = unpack_from('<12I', data, 56)

    def string(i):
        _, begin = leb(u32(strings + 4*i))
        return data[begin:data.index(0, begin)].decode(errors='replace')

    def name(table, i): return string(u32(table + 8*i + 4))

    for k in range(nc):
        base = classes + 32*k
        owner = string(u32(types + 4*u32(base)))
        pos = u32(base + 24)
        if not pos or not owner.startswith('Lcom/szchoiceway/'):
            continue
        counts = []
        for _ in range(4):
            count, pos = leb(pos)
            counts.append(count)
        for _ in range(2*sum(counts[:2])):
            _, pos = leb(pos)
        for count in counts[2:]:
            m = 0
            for _ in range(count):
                dm, pos = leb(pos)
                _, pos = leb(pos)
                code, pos = leb(pos)
                m += dm
                if not code:
                    continue
                method = name(methods, m)
                if dump and not dump.search(owner + method):
                    continue
                if dump:
                    print(owner, method, 'registers, inputs:', u16(code), u16(code+2))
                tokens = []
                hits = []
                n = u32(code+12)
                j = 0
                while j < n:
                    ix = code+16+2*j
                    op, arg = data[ix:ix+2]
                    operand = u16(ix+2) if j+1 < n else 0
                    ref = ''
                    if op in (0x1a, 0x1b):
                        idx = operand if op == 0x1a else u32(ix+2)
                        if idx < ns:
                            ref = repr(string(idx))
                    elif 0x52 <= op <= 0x6d and operand < nf:
                        ref = name(fields, operand)
                    elif (0x6e <= op <= 0x72 or 0x74 <= op <= 0x78) and operand < nm:
                        ref = name(methods, operand)+'()'
                    elif op == 0x12:
                        ref = 'v%d=%d' % (arg & 15, (arg >> 4) - (16 if arg >= 128 else 0))
                    elif op == 0x14:
                        ref = hex(u32(ix+2))
                    elif 0x32 <= op <= 0x3d:
                        ref = 'if%02x -> %d' % (op, j + unpack_from('<h',data,ix+2)[0])
                    if ref:
                        if pattern.search(ref):
                            hits.append(len(tokens))
                        tokens.append(f'{j}:{arg:02x} {ref}')
                    start = j
                    if op == 0 and arg:
                        break
                    if op == 0x18:
                        j += 5
                    elif op in (3,6,9,0x14,0x17,0x1b,0x24,0x25,0x26,0x2a,0x2b,0x2c) or 0x6e <= op <= 0x78:
                        j += 3
                    elif op in (2,5,8,0x13,0x15,0x16,0x19,0x1a,0x1c,0x1f,0x20,0x22,0x23,0x29) or 0x2d <= op <= 0x3d or 0x44 <= op <= 0x6d or 0x90 <= op <= 0xaf or 0xd0 <= op <= 0xe2:
                        j += 2
                    else:
                        j += 1
                    if dump:
                        if op == 0x26:
                            array = ix + 2 * unpack_from('<i', data, ix + 2)[0]
                            size = u16(array + 2) * u32(array + 4)
                            ref = 'array: ' + data[array + 8:array + 8 + size].hex(' ')
                        print(f'{start:4} {data[ix:ix+2*(j-start)].hex():16} {ref}')
                if hits and not dump:
                    print(owner, method)
                    print(' | '.join(t for i, t in enumerate(tokens) if any(abs(h-i) <= context for h in hits)))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', nargs='+')
    parser.add_argument('--match', default='KESAIWEI_SYS_USER_TIME_TYPE|m_iTimeType_KSW|set original time|updateGPS time|update time by gps|setCurrentTimeMillis')
    parser.add_argument('-C', type=int, default=5)
    parser.add_argument('--dump', type=re.compile, help='Show raw instructions for matching class/method names')
    args = parser.parse_args()
    for path in args.apk:
        with ZipFile(path) as apk:
            for entry in apk.namelist():
                if entry.endswith('.dex'):
                    inspect(apk.read(entry), re.compile(args.match, re.I), args.C, args.dump)
