#!/usr/bin/env python3
"""Packs overlay/ into build/assets/overlay.pack (a gzip-compressed tar; Android's asset
merger would silently rename and unpack a file ending in .tar.gz) with fixed POSIX modes.

Run on any OS (including Windows, where checkout bits are not reliable).
Files under usr/local/bin become 0755; everything else 0644; folders 0755.
"""
import gzip
import io
import os
import sys
import tarfile
import time


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: pack.py SRC_DIR OUT_TAR_GZ")
    src, out = sys.argv[1], sys.argv[2]
    os.makedirs(os.path.dirname(out) or ".", exist_ok=True)
    entries = []
    for root, dirs, files in os.walk(src):
        dirs.sort(); files.sort()
        for d in dirs:
            full = os.path.join(root, d)
            entries.append((os.path.relpath(full, src).replace(os.sep, "/"), full, True))
        for f in files:
            full = os.path.join(root, f)
            entries.append((os.path.relpath(full, src).replace(os.sep, "/"), full, False))
    entries.sort(key=lambda x: x[0])
    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode="w", format=tarfile.PAX_FORMAT) as tf:
        for rel, full, is_dir in entries:
            info = tf.gettarinfo(full, arcname=rel)
            info.uid = info.gid = 0
            info.uname = info.gname = "root"
            info.mtime = 1700000000
            if is_dir:
                info.mode = 0o755
                info.type = tarfile.DIRTYPE
                tf.addfile(info)
            else:
                info.mode = 0o755 if rel.startswith("usr/local/bin/") else 0o644
                with open(full, "rb") as fh:
                    tf.addfile(info, fh)
    data = gzip.compress(raw.getvalue(), compresslevel=9, mtime=1700000000)
    with open(out, "wb") as fh:
        fh.write(data)
    print("pack: %s (%d entries, %d bytes)" % (out, len(entries), len(data)))


if __name__ == "__main__":
    main()
