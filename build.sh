#!/bin/sh
# build.sh [all]: builds the app, build/openlinux.apk.
#   all    also fetches PRoot from Termux, builds libolpty.so and packs the overlay first
#   (none) only the app, from what is already in build/
# VARIANT=debug builds build/openlinux-debug.apk; leave it unset for a release build.
# Signing: OPENLINUX_KEY, OPENLINUX_KEY_ALIAS and the passphrase in OPENLINUX_KEY_PASS_FILE
# (or OPENLINUX_KEY_PASS). Without them the dev key build/debug.jks is made and used.
set -e
cd "$(dirname "$0")"
. tools/env.sh

if [ "$1" = all ]; then
    sh runtime/fetch.sh
    sh native/build.sh
    sh tools/pack.sh
    sh tools/desktop.sh
fi

need "PRoot, run 'build.sh all'" build/jni/arm64-v8a/libproot.so
need "PRoot's loader, run 'build.sh all'" build/jni/arm64-v8a/libproot-loader.so
need "libtalloc, run 'build.sh all'" build/jni/arm64-v8a/libtalloc.so
need "libandroid-shmem, run 'build.sh all'" build/jni/arm64-v8a/libandroid-shmem.so
need "libolpty, run 'build.sh all'" build/jni/arm64-v8a/libolpty.so
need "the guest overlay, run 'build.sh all'" build/assets/overlay.pack
need "the desktop payload, run 'build.sh all'" build/assets/desktop-apt.pack

V=${VARIANT:-release}
[ "$V" != debug ] || unset OPENLINUX_KEY OPENLINUX_KEY_ALIAS OPENLINUX_KEY_PASS OPENLINUX_KEY_PASS_FILE
if [ -n "$OPENLINUX_KEY" ]; then
    need "the key" "$OPENLINUX_KEY"
    [ -z "$OPENLINUX_KEY_PASS_FILE" ] || { need "the key's passphrase" "$OPENLINUX_KEY_PASS_FILE"; OPENLINUX_KEY_PASS=$(cat "$OPENLINUX_KEY_PASS_FILE"); }
    export OPENLINUX_KEY OPENLINUX_KEY_ALIAS=${OPENLINUX_KEY_ALIAS:-openlinux} OPENLINUX_KEY_PASS
fi
[ -n "$OPENLINUX_KEY" ] || export OPENLINUX_KEY=$PWD/build/debug.jks
[ -f "$OPENLINUX_KEY" ] || "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keystore "$OPENLINUX_KEY" -storepass android -keypass android -alias openlinux -keyalg RSA -keysize 2048 -validity 9000 -dname CN=OpenLinux > /dev/null 2>&1

case $V in release) T=Release;; debug) T=Debug;; *) echo "VARIANT is release or debug"; exit 1;; esac
rm -rf build/gradle/app/outputs/apk build/gradle/app/intermediates/incremental/package$T
./gradlew --console=plain -q :shared:jvmTest :app:assemble$T
if [ "$V" = debug ]; then OUT=build/openlinux-debug.apk; else OUT=build/openlinux.apk; fi
cp build/gradle/app/outputs/apk/$V/app-$V.apk "$OUT"
ls -la "$OUT"
