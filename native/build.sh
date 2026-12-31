#!/bin/sh
# Builds libolpty.so, the app's own JNI helper. Output: build/jni/arm64-v8a/libolpty.so.
# Needs the Android NDK (tools/env.sh finds it).
set -e
cd "$(dirname "$0")/.."
. tools/env.sh
OUT=build/jni/arm64-v8a
OBJ=build/o/native
mkdir -p "$OUT" "$OBJ"
echo "native: compiling libolpty.so"
"$CXX" -std=c++17 -O2 -fPIC -shared -s -fno-exceptions -fno-rtti -fvisibility=hidden \
    -Wall -Wno-unused-parameter -nostdlib++ \
    -Wl,-z,max-page-size=16384 -Wl,--no-undefined \
    native/pty.cc -o "$OUT/libolpty.so"
ls -la "$OUT/libolpty.so"
