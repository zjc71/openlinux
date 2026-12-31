#!/usr/bin/env python3
"""Unpack the Termux PRoot packages and turn them into Android library files.

The APK can only carry native files whose names look like lib*.so, and Android's
linker has to find PRoot's helpers beside it.  This script:

  * extracts proot, its bundled guest loader, libtalloc and libandroid-shmem from
    the three pinned .deb files;
  * rewrites two strings in proot's .dynstr, in place and without growing it:
        /data/data/com.termux/files/usr/lib  ->  $ORIGIN
        libtalloc.so.2                      ->  libtalloc.so
    so the executable finds its neighbours in the app's nativeLibraryDir;
  * writes them with names the Android package manager extracts:
        libproot.so  libproot-loader.so  libtalloc.so  libandroid-shmem.so
"""
import hashlib
import io
import lzma
import os
import struct
import sys
import tarfile

PROOT = "proot"
LOADER = "loader"
TALLOC = "libtalloc.so.2.6.0"
SHMEM = "libandroid-shmem.so"

PATCHES = [
    (b"/data/data/com.termux/files/usr/lib\x00", b"$ORIGIN\x00"),
    (b"libtalloc.so.2\x00", b"libtalloc.so\x00\x00"),
]


def deb_tar(path: str):
    """Return the decompressed data.tar bytes of an ar archive (.deb)."""
    data = open(path, "rb").read()
    if data[:8] != b"!<arch>\n":
        raise SystemExit("%s is not a Debian package" % path)
    off = 8
    while off + 60 <= len(data):
        hdr = data[off:off + 60]
        name = hdr[:16].decode("ascii", "replace").strip().rstrip("/")
        size = int(hdr[48:58].decode("ascii").strip())
        off += 60
        body = data[off:off + size]
        off += size + (size & 1)
        if name.startswith("data.tar"):
            if name.endswith(".xz"):
                return lzma.decompress(body)
            if name.endswith(".gz"):
                import gzip
                return gzip.decompress(body)
            return body
    raise SystemExit("no data.tar in %s" % path)


def extract(deb: str, wanted):
    """Extract members whose basename is in `wanted`, returning {basename: bytes}."""
    out = {}
    tf = tarfile.open(fileobj=io.BytesIO(deb_tar(deb)), mode="r:")
    for m in tf.getmembers():
        if not m.isfile():
            continue
        base = os.path.basename(m.name)
        if base in wanted:
            f = tf.extractfile(m)
            if f is not None:
                out[base] = f.read()
    return out


def patch_proot(data: bytes) -> bytes:
    buf = bytearray(data)
    for old, new in PATCHES:
        at = buf.find(old)
        if at < 0:
            raise SystemExit("proot binary: cannot find %r to patch" % old)
        if buf.find(old, at + 1) >= 0:
            raise SystemExit("proot binary: %r occurs more than once" % old)
        buf[at:at + len(old)] = new + b"\x00" * (len(old) - len(new))
    if b"libtalloc.so.2" in buf:
        raise SystemExit("proot binary: libtalloc.so.2 still present")
    if b"/data/data/com.termux/files/usr/lib\x00" in buf:
        raise SystemExit("proot binary: Termux RUNPATH still present")
    return bytes(buf)


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def main():
    if len(sys.argv) != 5:
        raise SystemExit("usage: patch_proot.py PROOT_DEB TALLOC_DEB SHMEM_DEB OUT_DIR")
    proot_deb, talloc_deb, shmem_deb, out = sys.argv[1:]
    parts = extract(proot_deb, {PROOT, LOADER})
    parts.update(extract(talloc_deb, {TALLOC}))
    parts.update(extract(shmem_deb, {SHMEM}))
    for need in (PROOT, LOADER, TALLOC, SHMEM):
        if need not in parts:
            raise SystemExit("missing %s in packages" % need)
    files = {
        "libproot.so": patch_proot(parts[PROOT]),
        "libproot-loader.so": parts[LOADER],
        "libtalloc.so": parts[TALLOC],
        "libandroid-shmem.so": parts[SHMEM],
    }
    os.makedirs(out, exist_ok=True)
    for name, data in files.items():
        dst = os.path.join(out, name)
        with open(dst, "wb") as f:
            f.write(data)
        try:
            os.chmod(dst, 0o755)
        except OSError:
            pass
        print("  %-22s %8d  %s" % (name, len(data), sha(data)[:16]))


if __name__ == "__main__":
    main()
