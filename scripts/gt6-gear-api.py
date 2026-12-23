"""Inspect OEM gear methods, or search for references in a local GT6 system APK."""
import argparse
import re
import sys
from functools import lru_cache
from io import BytesIO
from struct import unpack_from
from zipfile import ZipFile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--apk", default=".local/EventCenter.apk", help="Local APK path or - for stdin")
parser.add_argument("--dex", default="classes.dex")
parser.add_argument("--refs", help="Show references matching a regular expression")
parser.add_argument("--method", help="Dump matching method names")
parser.add_argument("--signatures", action="store_true", help="Include DEX parameter and return types")
parser.add_argument("--class-filter", default=r"^Lcom/szchoiceway/",
                    help="Class descriptor pattern, e.g. ^Landroid/serialport/")
args = parser.parse_args()
refs = re.compile(args.refs, re.I) if args.refs else None
methods = re.compile(args.method or "^(getGearType|sendGearTypeChange|sendGearMessage)$")
classes = re.compile(args.class_filter)
with ZipFile(BytesIO(sys.stdin.buffer.read()) if args.apk == "-" else args.apk) as apk:
    dex = apk.read(args.dex)


def u32(p):
    return unpack_from("<I", dex, p)[0]


def leb(p):
    n = 0
    shift = 0
    while True:
        b = dex[p]
        n |= (b & 127) << shift
        p += 1
        if b < 128:
            return n, p
        shift += 7


@lru_cache(None)
def string(i):
    _, p = leb(u32(u32(60) + 4*i))
    return dex[p:dex.index(0, p)].decode(errors="replace")


@lru_cache(None)
def member(table, i):
    return string(u32(u32(table) + 8*i + 4))


def descriptor(i):
    return string(u32(u32(68) + i*4))


@lru_cache(None)
def method_ref(i):
    name = member(92, i)
    if not args.signatures:
        return name
    proto = u32(76) + 12 * unpack_from("<H", dex, u32(92) + 8*i + 2)[0]
    params = u32(proto + 8)
    types = unpack_from("<%dH" % u32(params), dex, params + 4) if params else ()
    return name + "(" + "".join(map(descriptor, types)) + ")" + descriptor(u32(proto + 4))


# Standard APK DEX, in 16-bit code units. Operand words and switch tables
# often look like valid method, field or string references on their own.
# https://source.android.com/docs/core/runtime/dalvik-bytecode
width = [1] * 256
for op in (2, 5, 8, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23,
           0x29, *range(0x2d, 0x3e), *range(0x44, 0x6e), *range(0x90, 0xb0),
           *range(0xd0, 0xe3), 0xfe, 0xff):
    width[op] = 2
for op in (3, 6, 9, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c,
           *range(0x6e, 0x73), *range(0x74, 0x79), 0xfc, 0xfd):
    width[op] = 3
width[0xfa] = width[0xfb] = 4
width[0x18] = 5


def instructions(words):
    pos = 0
    while pos < len(words):
        word = words[pos]
        size = width[word & 255]
        if word == 0x100:
            size = 4 + 2 * words[pos+1]
        elif word == 0x200:
            size = 2 + 4 * words[pos+1]
        elif word == 0x300:
            count = words[pos+2] | (words[pos+3] << 16)
            size = 4 + (words[pos+1] * count + 1) // 2
        if pos + size > len(words):
            raise ValueError(f"Bad instruction length at {name} {method} +{pos}")
        yield pos, word, size
        pos += size


for c in range(u32(96)):
    base = u32(100) + c*32
    name = descriptor(u32(base))
    if not classes.search(name):
        continue
    p = u32(base + 24)
    if not p:
        continue
    counts = []
    for _ in range(4):
        n, p = leb(p)
        counts.append(n)
    for _ in range(sum(counts[:2])):
        _, p = leb(leb(p)[1])
    for count in counts[2:]:
        idx = 0
        for _ in range(count):
            diff, p = leb(p)
            idx += diff
            _, p = leb(p)
            code, p = leb(p)
            method = member(92, idx)
            if not code or (not refs and not methods.search(method)):
                continue
            if not refs:
                print(name, method_ref(idx))
            words = unpack_from("<%dH" % u32(code+12), dex, code+16)
            for i, word, size in instructions(words):
                op = word & 255
                desc = ""
                if i+1 < len(words):
                    ref = words[i+1]
                    if op == 26 and ref < u32(56):
                        desc = string(ref)
                    if op == 27 and i+2 < len(words):
                        full = ref + (words[i+2] << 16)
                        if full < u32(56):
                            desc = string(full)
                    if 0x52 <= op <= 0x6d and ref < u32(80):
                        desc = member(84, ref)
                    if (0x6e <= op <= 0x78 or op in (0xfa, 0xfb)) and ref < u32(88):
                        desc = method_ref(ref)
                if refs:
                    if desc and refs.search(desc):
                        print(name, method, i, desc[:180])
                else:
                    print("%3d %04x %s" % (i, word, desc))
                    for j in range(i+1, i+size):
                        print("%3d %04x" % (j, words[j]))
