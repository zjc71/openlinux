# Building OpenLinux

## What you need

| Tool | Version used | Notes |
| --- | --- | --- |
| JDK | 17 or 21 | Gradle 8.7, AGP 8.5.2, Kotlin 2.0.21 |
| Android SDK | platform 34, build-tools 34/35 | `ANDROID_HOME` or `local.properties` (`sdk.dir=...`) |
| Android NDK | r27+ (tested: 29.0.13599879) | only for `libolpty.so` |
| Python | 3.9+ | runs `patch_proot.py` and `pack.py` |
| curl, sha256sum | any | `runtime/fetch.sh` |
| POSIX sh | Git Bash works on Windows | `WSL` is not required |

`tools/env.sh` locates the SDK, NDK and the NDK's `aarch64-linux-android31-clang++`; override anything
by environment variables or a `local.env` file (not in git):

```sh
ANDROID_HOME=/path/to/Sdk
NDK=/path/to/Sdk/ndk/29.0.13599879
PYTHON=python3
```

On Windows, run everything from **Git Bash**. `local.properties` must point at the SDK, e.g.
`sdk.dir=C:/Users/you/AppData/Local/Android/Sdk`.

## One-shot build

```sh
./build.sh all
```

The `all` argument runs, in order:

1. `runtime/fetch.sh` — downloads the pinned Termux `.deb` packages
   (`proot_5.1.107.106_aarch64.deb`, `libtalloc_2.6.0_aarch64.deb`, `libandroid-shmem_0.7_aarch64.deb`),
   verifies their SHA-256 sums, extracts `proot`, `loader` and both libraries, patches the RUNPATH to
   `$ORIGIN` and `libtalloc.so.2` to `libtalloc.so`, and writes `libproot.so`, `libproot-loader.so`,
   `libtalloc.so`, `libandroid-shmem.so` into `build/jni/arm64-v8a/`.
2. `native/build.sh` — compiles `native/pty.cc` with the NDK into `build/jni/arm64-v8a/libolpty.so`
   (16 KB page aligned, hidden visibility, no libc++).
3. `tools/pack.sh` — packs `overlay/` into `build/assets/overlay.pack` with deterministic modes and
   timestamps (independent of the host file system). `overlay/` also carries the JWM/Openbox menu
   configuration used by the desktop.
4. `tools/desktop.sh` — resolves the dependency closure of `xvfb x11vnc xterm jwm` against the
   Ubuntu 24.04 (noble) arm64 `main` + `universe` indexes, downloads the 159 `.deb` files from
   ports.ubuntu.com (about 76 MB, cached in `build/desktop/apt-noble/debs/`) and writes
   `build/assets/desktop-apt.pack`. The app uses it for offline desktop installs on Ubuntu
   24.04/26.04 and Debian 13. Needs network at build time only.
5. `./gradlew :shared:jvmTest :app:assembleRelease` — runs the shared-module unit tests and builds the APK.
6. Copies the result to `build/openlinux.apk` (about 96 MB with the desktop payload).

Without `all`, `./build.sh` only runs Gradle, reusing whatever is already in `build/`.

`runtime/fetch.sh` is idempotent; set `FORCE=1` to download and patch again. Pre-built artifacts are
cached in `build/runtime/deb/`.

## Variants and signing

- `VARIANT=release` (default) → `build/openlinux.apk`
- `VARIANT=debug` → `build/openlinux-debug.apk` (uses the throw-away dev key, ignores real key variables)

Release signing reads:

| Variable | Meaning |
| --- | --- |
| `OPENLINUX_KEY` | keystore path (default `build/debug.jks`, generated if missing) |
| `OPENLINUX_KEY_ALIAS` | key alias (default `openlinux`) |
| `OPENLINUX_KEY_PASS` or `OPENLINUX_KEY_PASS_FILE` | store/key passphrase (default `android`) |

Keep the key: Android only updates an installed app with an APK signed by the same key.

## Build outputs

```
build/jni/arm64-v8a/libproot.so          PRoot 5.1.107.106 (patched)
build/jni/arm64-v8a/libproot-loader.so   PRoot's guest ELF loader
build/jni/arm64-v8a/libtalloc.so         libtalloc 2.6.0
build/jni/arm64-v8a/libandroid-shmem.so  libandroid-shmem 0.7
build/jni/arm64-v8a/libolpty.so          JNI PTY helper (native/pty.cc)
build/assets/overlay.pack                guest helper files (overlay/)
build/assets/desktop-apt.pack            bundled desktop .debs for offline install (75 MB)
build/openlinux.apk                      the app (arm64-v8a only, ~96 MB)
```

Gradle's own output goes to `build/gradle/` (set in the root `build.gradle.kts`), so it never mixes
with these files.

The APK is assembled with `useLegacyPackaging = true` and `keepDebugSymbols += "**/*.so"`:
the native libraries must exist as real, uncompressed files in `nativeLibraryDir` so PRoot can be
`execve`'d and find its loader and libraries, and AGP must not strip them.

## Tests

```sh
./gradlew :shared:jvmTest
```

`shared/src/commonTest/kotlin/openlinux/SharedTests.kt` covers the image catalog (URLs, families,
shells, sizes), PRoot argument construction, settings/metadata parsing, container id/name validation,
size/time formatting and the terminal emulator (escape sequences, scrolling, alternate screen).

## Troubleshooting

- **`No resources.properties`** — the project needs `app/src/main/res/resources.properties`
  (contains `unqualifiedResLocale=en`) because `generateLocaleConfig = true` is enabled.
- **`Keystore ... not found`** — run `./build.sh` once so it creates `build/debug.jks`, or set
  `OPENLINUX_KEY`.
- **`the Android NDK` / `the NDK C++ compiler` missing** — point `ANDROID_HOME` (and `NDK` if you have
  several NDK versions) at a valid installation.
- **First Gradle run is slow** — dependencies are downloaded from Google Maven and Maven Central once.
