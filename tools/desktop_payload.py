#!/usr/bin/env python3
"""Builds the bundled desktop payload for apt-family containers (Ubuntu 24.04 arm64).

Reads the arm64 Packages indexes (main + universe) of one Ubuntu suite, resolves the
full Depends/Pre-Depends closure of the desktop packages, downloads every .deb over
HTTP and writes a gzip-compressed tar ("desktop-apt.pack") with the layout

    openlinux-desktop/*.deb
    openlinux-desktop/manifest.txt

Usage:
    desktop_payload.py fetch-index --suite noble --dir build/desktop/apt-noble
    desktop_payload.py list        --dir build/desktop/apt-noble --roots xvfb,x11vnc,...
    desktop_payload.py build       --dir build/desktop/apt-noble --roots ... --out build/assets/desktop-apt.pack
"""
import argparse
import collections
import concurrent.futures
import gzip
import hashlib
import io
import os
import sys
import tarfile
import time
import urllib.request

BASE = "http://ports.ubuntu.com/ubuntu-ports"
COMPONENTS = ("main", "universe")


def fetch(url, dest, tries=4, timeout=120):
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "OpenLinux-build/1.0"})
            with urllib.request.urlopen(req, timeout=timeout) as r, open(dest + ".part", "wb") as f:
                while True:
                    chunk = r.read(1 << 16)
                    if not chunk:
                        break
                    f.write(chunk)
            os.replace(dest + ".part", dest)
            return
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(1 + i)
    raise RuntimeError(f"download failed {url}: {last}")


def fetch_index(suite, directory):
    os.makedirs(directory, exist_ok=True)
    for comp in COMPONENTS:
        name = f"Packages-{comp}.gz"
        dest = os.path.join(directory, name)
        url = f"{BASE}/dists/{suite}/{comp}/binary-arm64/Packages.gz"
        print(f"index: {url}")
        fetch(url, dest)


def parse_index(path):
    pkgs = {}
    with gzip.open(path, "rt", encoding="utf-8", errors="replace") as f:
        stanza = {}
        for line in f:
            line = line.rstrip("\n")
            if not line:
                if stanza.get("Package"):
                    pkgs.setdefault(stanza["Package"], []).append(stanza)
                stanza = {}
            elif line[0] in " \t":
                continue
            elif ":" in line:
                k, v = line.split(":", 1)
                stanza[k] = v.strip()
        if stanza.get("Package"):
            pkgs.setdefault(stanza["Package"], []).append(stanza)
    return pkgs


def load(directory):
    pkgs = {}
    for comp in COMPONENTS:
        p = os.path.join(directory, f"Packages-{comp}.gz")
        if os.path.isfile(p):
            for k, v in parse_index(p).items():
                pkgs.setdefault(k, []).extend(v)
    provides = {}
    for name, entries in pkgs.items():
        for st in entries:
            for p in st.get("Provides", "").split(","):
                pn = p.strip().split(" ")[0].split(":")[0]
                if pn:
                    provides.setdefault(pn, set()).add(name)
    return pkgs, provides


def deps_of(st):
    out = []
    for key in ("Pre-Depends", "Depends"):
        for grp in st.get(key, "").split(","):
            alts = []
            for a in grp.split("|"):
                name = a.strip().split(" ")[0].split(":")[0]
                if name:
                    alts.append(name)
            if alts:
                out.append(alts)
    return out


class Resolver:
    def __init__(self, pkgs, provides):
        self.pkgs = pkgs
        self.provides = provides

    def pick_entry(self, name):
        entries = self.pkgs[name]
        # highest version string; all noble packages of one name share a version, keep deterministic
        return sorted(entries, key=lambda s: s.get("Version", ""))[-1]

    def choose(self, name, seen):
        if name in self.pkgs:
            return name
        if name in self.provides:
            for c in sorted(self.provides[name]):
                if c in seen:
                    return c
            return sorted(self.provides[name])[0]
        return None

    def closure(self, roots):
        seen = {}
        missing = set()
        queue = collections.deque(roots)
        while queue:
            n = queue.popleft()
            real = self.choose(n, seen)
            if real is None:
                missing.add(n)
                continue
            if real in seen:
                continue
            st = self.pick_entry(real)
            seen[real] = st
            for alts in deps_of(st):
                # Prefer an alternative that is already part of the closure (e.g. xterm for
                # x-terminal-emulator), so light packages are not replaced by meta packages.
                chosen = [self.choose(a, seen) for a in alts]
                chosen = [c for c in chosen if c]
                inside = [c for c in chosen if c in seen]
                if inside:
                    queue.append(inside[0])
                elif chosen:
                    queue.append(chosen[0])
                else:
                    missing.add(alts[0])
        return seen, missing


def total(seen):
    dl = sum(int(s.get("Size", 0)) for s in seen.values())
    inst = sum(int(s.get("Installed-Size", 0)) * 1024 for s in seen.values())
    return dl, inst


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    fi = sub.add_parser("fetch-index")
    fi.add_argument("--suite", default="noble")
    fi.add_argument("--dir", required=True)
    for p in ("list", "build"):
        sp = sub.add_parser(p)
        sp.add_argument("--dir", required=True)
        sp.add_argument("--roots", required=True, help="comma separated package names")
        if p == "build":
            sp.add_argument("--out", required=True)
            sp.add_argument("--cache", default=None)
            sp.add_argument("--jobs", type=int, default=4)
    ap.add_argument("--trace", default="")
    args = ap.parse_args()

    if args.cmd == "fetch-index":
        fetch_index(args.suite, args.dir)
        return
    pkgs, provides = load(args.dir)
    if not pkgs:
        raise SystemExit(f"no Packages-*.gz in {args.dir}; run fetch-index first")
    r = Resolver(pkgs, provides)
    roots = [x.strip() for x in args.roots.split(",") if x.strip()]
    seen, missing = r.closure(roots)
    dl, inst = total(seen)
    print(f"{len(seen)} packages, download {dl / 1e6:.1f} MB, installed {inst / 1e6:.1f} MB")
    if missing:
        print("missing:", ", ".join(sorted(missing)))
        if args.cmd == "list":
            raise SystemExit(1)
    if args.cmd == "list":
        rows = sorted(((int(s.get("Size", 0)), n, s.get("Version", "")) for n, s in seen.items()), reverse=True)
        for sz, n, v in rows:
            print(f"{sz / 1e6:7.2f} MB  {n} {v}")
        return

    cache = args.cache or os.path.join(args.dir, "debs")
    os.makedirs(cache, exist_ok=True)
    os.makedirs(os.path.dirname(args.out) or ".", exist_ok=True)

    def ensure(item):
        n, st = item
        fn = os.path.basename(st["Filename"])
        dest = os.path.join(cache, fn)
        want = st.get("SHA256")
        if os.path.isfile(dest) and os.path.getsize(dest) == int(st.get("Size", -1)):
            if not want or hashlib.sha256(open(dest, "rb").read()).hexdigest() == want:
                return dest
        url = f"{BASE}/{st['Filename']}"
        fetch(url, dest)
        if want:
            got = hashlib.sha256(open(dest, "rb").read()).hexdigest()
            if got != want:
                os.remove(dest)
                raise RuntimeError(f"sha256 mismatch for {fn}")
        return dest

    items = sorted(seen.items())
    paths = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.jobs) as ex:
        futs = {ex.submit(ensure, it): it[0] for it in items}
        done = 0
        for fut in concurrent.futures.as_completed(futs):
            name = futs[fut]
            paths[name] = fut.result()
            done += 1
            if done % 10 == 0 or done == len(items):
                print(f"debs: {done}/{len(items)}")

    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode="w", format=tarfile.PAX_FORMAT) as tf:
        for n in sorted(paths):
            st = seen[n]
            info = tarfile.TarInfo(f"openlinux-desktop/{os.path.basename(paths[n])}")
            info.size = os.path.getsize(paths[n])
            info.mode = 0o644
            info.mtime = 1700000000
            info.uid = info.gid = 0
            info.uname = info.gname = "root"
            with open(paths[n], "rb") as fh:
                tf.addfile(info, fh)
        manifest = "".join(f"{n} {seen[n].get('Version', '')} {os.path.basename(paths[n])}\n" for n in sorted(paths)).encode()
        info = tarfile.TarInfo("openlinux-desktop/manifest.txt")
        info.size = len(manifest)
        info.mode = 0o644
        info.mtime = 1700000000
        info.uid = info.gid = 0
        info.uname = info.gname = "root"
        tf.addfile(info, io.BytesIO(manifest))
    data = gzip.compress(raw.getvalue(), compresslevel=9, mtime=1700000000)
    with open(args.out, "wb") as fh:
        fh.write(data)
    print(f"pack: {args.out} ({len(paths)} debs, {len(data) / 1e6:.1f} MB)")


if __name__ == "__main__":
    main()
