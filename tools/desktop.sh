#!/bin/sh
# Builds build/assets/desktop-apt.pack: an offline copy of the X11 desktop packages
# (Xvfb, x11vnc, xterm, jwm and their dependencies) for Ubuntu 24.04 arm64.  Containers
# of Ubuntu 24.04/26.04 and Debian 13 install the desktop from it without downloading.
# Needs network at build time (about 76 MB from ports.ubuntu.com); the result is cached.
set -e
cd "$(dirname "$0")/.."
. tools/env.sh
DIR=build/desktop/apt-noble
OUT=build/assets/desktop-apt.pack
ROOTS=xvfb,x11vnc,xterm,jwm
mkdir -p "$DIR" build/assets
if [ ! -f "$DIR/Packages-main.gz" ] || [ ! -f "$DIR/Packages-universe.gz" ]; then
    "$PYTHON" tools/desktop_payload.py fetch-index --suite noble --dir "$DIR"
fi
"$PYTHON" tools/desktop_payload.py build --dir "$DIR" --roots "$ROOTS" --cache "$DIR/debs" --out "$OUT" --jobs 4
