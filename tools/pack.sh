#!/bin/sh
# Packs the guest helper scripts (overlay/) into build/assets/overlay.pack, which the
# app lays over every freshly unpacked rootfs.
set -e
cd "$(dirname "$0")/.."
. tools/env.sh
mkdir -p build/assets
"$PYTHON" tools/pack.py overlay build/assets/overlay.pack
