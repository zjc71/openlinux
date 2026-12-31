#!/bin/sh
# Fetches PRoot 5.1.107.106 and its two helpers for arm64 from Termux's package
# repository, verifies the pinned packages, patches PRoot for our nativeLibraryDir
# and puts the four files in build/jni/arm64-v8a/.  Needs curl, sha256sum, python.
set -e
cd "$(dirname "$0")/.."
. tools/env.sh
OUT=build/jni/arm64-v8a
CACHE=build/runtime/deb
mkdir -p "$OUT" "$CACHE"
V=5.1.107.106
BASE=https://packages.termux.dev/apt/termux-main/pool/main
PROOT_DEB=proot_${V}_aarch64.deb
TALLOC_DEB=libtalloc_2.6.0_aarch64.deb
SHMEM_DEB=libandroid-shmem_0.7_aarch64.deb
# sha256 of the Termux packages this release was tested with
PROOT_SHA=0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa
TALLOC_SHA=9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d
SHMEM_SHA=0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6

if [ "${FORCE:-0}" != 1 ] && [ -f "$OUT/libproot.so" ] && [ -f "$OUT/libproot-loader.so" ] && [ -f "$OUT/libtalloc.so" ] && [ -f "$OUT/libandroid-shmem.so" ]; then
    echo "runtime: already fetched (FORCE=1 to fetch again)"
    exit 0
fi

fetch() { # name sha256 url
    f="$CACHE/$1"
    if [ -f "$f" ] && [ "$(sha256sum "$f" | cut -d' ' -f1)" = "$2" ]; then return 0; fi
    echo "runtime: downloading $1"
    curl -fSL --retry 3 --connect-timeout 20 -o "$f.part" "$3"
    got=$(sha256sum "$f.part" | cut -d' ' -f1)
    [ "$got" = "$2" ] || { echo "runtime: checksum mismatch for $1: $got" >&2; rm -f "$f.part"; exit 1; }
    mv "$f.part" "$f"
}

fetch "$PROOT_DEB"  "$PROOT_SHA"  "$BASE/p/proot/$PROOT_DEB"
fetch "$TALLOC_DEB" "$TALLOC_SHA" "$BASE/libt/libtalloc/$TALLOC_DEB"
fetch "$SHMEM_DEB"  "$SHMEM_SHA"  "$BASE/liba/libandroid-shmem/$SHMEM_DEB"

echo "runtime: patching PRoot for Android"
"$PYTHON" runtime/patch_proot.py "$CACHE/$PROOT_DEB" "$CACHE/$TALLOC_DEB" "$CACHE/$SHMEM_DEB" "$OUT"
echo "runtime: done"
