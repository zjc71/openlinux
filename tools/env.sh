# Where the tools are. Sourced by every build script with the repository root as cwd.
# Anything can be overridden in the environment or in local.env (not in git):
#   ANDROID_HOME=... NDK=... OPENLINUX_KEY=...
[ ! -f local.env ] || . ./local.env

# Android SDK: environment first, then the usual places on Linux, macOS and Windows.
if [ -z "${ANDROID_HOME:-}" ]; then
    for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "/c/Users/${USERNAME:-$USER}/AppData/Local/Android/Sdk" "/c/Android/Sdk"; do
        [ -d "$d" ] && { ANDROID_HOME="$d"; break; }
    done
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -n "${LOCALAPPDATA:-}" ] && command -v cygpath >/dev/null 2>&1; then
    d="$(cygpath -u "$LOCALAPPDATA")/Android/Sdk"
    [ -d "$d" ] && ANDROID_HOME="$d"
fi
[ -n "${ANDROID_HOME:-}" ] && export ANDROID_HOME
NDK=${NDK:-$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1)}
[ -n "${NDK:-}" ] && [ -d "$NDK" ] && export ANDROID_NDK_HOME="$NDK"
NDKBIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin 2>/dev/null | head -1)
CXX=${CXX:-$NDKBIN/aarch64-linux-android31-clang++}
if [ ! -x "$CXX" ] && [ -x "$CXX.cmd" ]; then CXX="$CXX.cmd"; fi
PYTHON=${PYTHON:-python3}
command -v "$PYTHON" >/dev/null 2>&1 || PYTHON=python
need() { [ -e "$2" ] || { echo "missing: $1 ($2). See docs/building.md" >&2; exit 1; }; }
need "the Android SDK" "$ANDROID_HOME"
need "the Android NDK" "$NDK"
need "the NDK C++ compiler" "$CXX"
