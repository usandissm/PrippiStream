#!/usr/bin/env python3
"""Audit ELF PT_LOAD alignment, including native modules in Chaquopy assets."""
import io
import struct
import sys
import zipfile


def scan(data, name):
    if data[:4] != b'\x7fELF':
        return []
    bits, order = data[4], data[5]
    endian = '<' if order == 1 else '>'
    if bits == 2:
        phoff = struct.unpack_from(endian + 'Q', data, 32)[0]
        size, count = struct.unpack_from(endian + 'HH', data, 54)
        phfmt = endian + 'IIQQQQQQ'
        align = 7
    elif bits == 1:
        phoff = struct.unpack_from(endian + 'I', data, 28)[0]
        size, count = struct.unpack_from(endian + 'HH', data, 42)
        phfmt = endian + 'IIIIIIII'
        align = 7
    else:
        raise ValueError('unsupported ELF: ' + name)
    segments = [struct.unpack_from(phfmt, data, phoff + i * size)
                for i in range(count)]
    return [x[align] for x in segments if x[0] == 1]


def walk(data, path, depth=0):
    if data.startswith(b'\x7fELF'):
        sizes = scan(data, path)
        print(('OK ' if sizes and min(sizes) >= 16384 else 'FAIL ') +
              path + ' ' + ','.join(hex(x) for x in sizes))
        return int(not sizes or min(sizes) < 16384), 1
    if depth > 3 or not zipfile.is_zipfile(io.BytesIO(data)):
        return 0, 0
    failures = total = 0
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for info in archive.infolist():
            if info.is_dir() or info.file_size > 100 * 1024 * 1024:
                continue
            if info.filename.endswith(('.so', '.imy', '.zip', '.apk', '.whl')):
                bad, count = walk(archive.read(info), path + '!' + info.filename, depth + 1)
                failures += bad
                total += count
    return failures, total


with open(sys.argv[1], 'rb') as apk:
    failures, total = walk(apk.read(), 'apk')
print('ELF:', total, 'non allineati:', failures)
sys.exit(1 if failures or not total else 0)
