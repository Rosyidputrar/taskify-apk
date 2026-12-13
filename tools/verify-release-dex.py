#!/usr/bin/env python3
"""Gerbang refleksi DEX rilis.

R8 bisa menghapus/mengganti nama kelas yang dicari lewat nama (Glance ActionCallback, Room
WorkDatabase_Impl, QuickJS JNI, Koin) tanpa membuat kompilasi gagal. Skrip ini memeriksa APK
rilis yang SUDAH dibangun (tidak membangun ulang) dan memakai `mapping.txt` supaya kelas yang
ter-obfuscate tetap bisa dicocokkan. Kelas markdown/highlights sengaja TIDAK diperiksa: keduanya
dipanggil langsung dan boleh di-merge/inline R8 (bukan kontrak refleksi).

Pemakaian:
    python3 tools/verify-release-dex.py <apk> <mapping.txt>

Keluar dengan kode 1 bila ada kelas wajib yang tidak ada di DEX.
"""

from __future__ import annotations

import re
import sys
import zipfile

# Kelas yang punya jalur refleksi / dipanggil lewat nama. Nama asli (sebelum R8).
REQUIRED = [
    # Glance membuat ActionCallback lewat nama kelas (proguard-rules.pro).
    "com.rosyidputrar.taskify.widget.CompleteTaskAction",
    # Room/WorkManager membuat WorkDatabase_Impl lewat Class.getDeclaredConstructor().
    "androidx.work.impl.WorkDatabase_Impl",
    # QuickJS memuat native method & kelas runtime-nya.
    "com.dokar.quickjs.QuickJs",
    # Koin merakit graph runtime; hilang = crash saat start (nama boleh ter-obfuscate,
    # `mapping.txt` dipakai untuk mencocokkan).
    "org.koin.core.Koin",
]

CLASS_LINE = re.compile(r"^(\S+) -> (\S+):$")


def read_mapping(path: str) -> dict[str, str]:
    mapping: dict[str, str] = {}
    with open(path, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            match = CLASS_LINE.match(line.rstrip("\n"))
            if match:
                original, obfuscated = match.groups()
                mapping[original] = obfuscated
    return mapping


def dex_blobs(apk: str) -> list[bytes]:
    with zipfile.ZipFile(apk) as archive:
        names = sorted(name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name))
        if not names:
            raise SystemExit(f"Tidak ada classes*.dex di {apk}")
        return [archive.read(name) for name in names]


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    apk, mapping_path = sys.argv[1], sys.argv[2]
    mapping = read_mapping(mapping_path)
    dexs = dex_blobs(apk)

    missing: list[str] = []
    for original in REQUIRED:
        emitted = mapping.get(original, original)
        descriptor = f"L{emitted.replace('.', '/')};".encode()
        if any(descriptor in dex for dex in dexs):
            print(f"ok   {original} -> {emitted}")
        else:
            print(f"GAGAL {original} -> {emitted} (tidak ada di DEX)")
            missing.append(original)

    if missing:
        print(f"\n{len(missing)} kelas refleksi hilang: {', '.join(missing)}", file=sys.stderr)
        print("Tambahkan keep rule yang sempit di app/proguard-rules.pro, jangan keep satu paket.", file=sys.stderr)
        return 1
    print(f"\nSemua {len(REQUIRED)} kelas refleksi ada di DEX rilis ({len(dexs)} dex).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
