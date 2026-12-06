"""Build the pinned QuickJS command-line runner for Android (NDK r28)."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tarfile
from urllib.request import urlretrieve

VERSION = '2026-06-04'
SHA256 = 'b376e839b322978313d929fd20663b11ba58b75df5a46c126dd19ea2fa70ad2a'
TARGETS = {'arm64-v8a': 'aarch64-linux-android', 'armeabi-v7a': 'armv7a-linux-androideabi',
           'x86_64': 'x86_64-linux-android'}


def main(sdk, work, output, abis):
    work, output = Path(work), Path(output)
    work.mkdir(parents=True, exist_ok=True)
    archive = work / f'quickjs-{VERSION}.tar.xz'
    if not archive.exists():
        temporary = archive.with_suffix('.partial')
        urlretrieve(f'https://bellard.org/quickjs/{archive.name}', temporary)
        if hashlib.sha256(temporary.read_bytes()).hexdigest() != SHA256:
            raise RuntimeError('QuickJS archive checksum mismatch')
        temporary.replace(archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != SHA256:
        raise RuntimeError('QuickJS archive checksum mismatch')
    with tarfile.open(archive, 'r:xz') as tar:
        for item in tar.getmembers():
            path = Path(item.name)
            if (path.parts[:1] == (f'quickjs-{VERSION}',) and '..' not in path.parts
                    and item.isfile() and path.suffix in ('.h', '.c')):
                target = work / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(tar.extractfile(item).read())
    source = work / f'quickjs-{VERSION}'
    stub = work / 'no-repl.c'
    stub.write_text('#include <stdint.h>\nconst uint8_t qjsc_repl[]={0};\nconst uint32_t qjsc_repl_size=0;\n', encoding='ascii')
    prebuilt = Path(sdk) / 'ndk' / '28.2.13676358' / 'toolchains' / 'llvm' / 'prebuilt'
    toolchain = next(prebuilt.glob('windows-*' if os.name == 'nt' else ('darwin-*' if sys.platform == 'darwin' else 'linux-*')))
    clang = toolchain / 'bin' / ('clang.exe' if os.name == 'nt' else 'clang')
    for abi in abis.split(','):
        dst = output / abi / 'libprippi_qjs.so'
        dst.parent.mkdir(parents=True, exist_ok=True)
        files = ['qjs', 'quickjs', 'quickjs-libc', 'dtoa', 'libregexp', 'libunicode', 'cutils']
        subprocess.run([str(clang), '--target=' + TARGETS[abi] + '24', '-Os', '-fPIE', '-pie',
                        '-D_GNU_SOURCE', f'-DCONFIG_VERSION="{VERSION}"', '-Wl,-z,max-page-size=16384',
                        '-Wl,--strip-all', '-o', str(dst), *[str(source / (name + '.c')) for name in files],
                        str(stub), '-lm', '-ldl'], check=True)


if __name__ == '__main__':
    main(*sys.argv[1:])
