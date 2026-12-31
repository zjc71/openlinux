<p align="center">
  <h1 align="center">OpenLinux</h1>
  <p align="center"><b>Run real ARM64 Linux distributions on your Android phone — no root, no unlock, no virtual machine.</b></p>
  <p align="center">
    <img alt="Platform" src="https://img.shields.io/badge/platform-Android%2012%2B-3DDC84?logo=android&logoColor=white">
    <img alt="Arch" src="https://img.shields.io/badge/arch-arm64--v8a-orange">
    <img alt="Version" src="https://img.shields.io/badge/version-1.3.8-blue">
    <img alt="License" src="https://img.shields.io/badge/license-AGPL--3.0-blueviolet">
  </p>
  <p align="center">
    <a href="#highlights">Highlights</a> ·
    <a href="#screenshots">Screenshots</a> ·
    <a href="#quick-start">Quick start</a> ·
    <a href="#how-it-works">How it works</a> ·
    <a href="docs/building.md">Building</a> ·
    <a href="README.zh.md">简体中文</a>
  </p>
</p>

---

**OpenLinux** is a natively implemented Android app (Kotlin + Jetpack Compose) that installs official ARM64 Linux root filesystems — Ubuntu, Debian, Alpine Linux, Arch Linux ARM — straight onto your phone. It downloads each image from the distribution's **official servers**, validates the archive, unpacks it into private app storage, and runs Linux programs natively on the phone's CPU through a PRoot runtime.

The result is a complete Linux system with a **real terminal** and a **built-in graphical desktop** (taskbar, Start menu, xterm windows) — no root, no bootloader unlock, no Termux, and no third-party VNC viewer. Open the app, tap a few times, and you are running `apt`, Python, and a desktop on your phone within minutes.

> About the kernel: like every PRoot-based solution, OpenLinux shares the phone's own Android kernel (PRoot emulates `chroot` in user space and does not provide a separate kernel). See [Limitations](#limitations).

## Screenshots

| Home | Container details | Built-in desktop |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="260"> | <img src="docs/screenshots/container.png" width="260"> | <img src="docs/screenshots/desktop.png" width="260"> |

## Highlights

- **One-tap official ARM64 images** — Ubuntu 24.04 / 26.04 / 22.04 LTS, Ubuntu 24.04 Base, Debian 13 / 12, Alpine 3.25 and Arch Linux ARM. Every image comes from the distribution's **official domain** (`cloud-images.ubuntu.com`, `cdimage.ubuntu.com`, `cloud.debian.org`, `dl-cdn.alpinelinux.org`, `os.archlinuxarm.org`), supports HTTP resume, and is validated (gzip/xz checksum and tar structure) before unpacking; damaged downloads are deleted and fetched again. Each image card shows its official source domain and links to the official folder for verification.
- **Bring your own rootfs** — paste a direct URL (`.tar.gz` / `.tar.xz` / `.tar`) or import an archive from the phone's file picker; the package family (apt / apk / pacman) and login shell (bash / ash) are detected automatically from the unpacked files.
- **A real terminal** — our own JNI PTY library (`forkpty`, window-size sync, process-group teardown) and our own terminal emulator (256/true colour, alternate screen, scroll-back, CSI/OSC sequences), sticky Ctrl/Alt keys, an extra keys row, clipboard paste/copy and adjustable font size. A foreground service keeps the shell alive while you switch apps.
- **A Linux desktop, built in** — Xvfb + x11vnc + the JWM window manager (taskbar and Start menu, Openbox fallback) + xterm, rendered by our **own RFB 3.8 VNC client** right inside the app: touchscreen as a touchpad, long-press for right click, two-finger scroll, on-screen keyboard with Ctrl/Alt.
  **For Ubuntu 24.04 / 26.04 and Debian 13, all 159 desktop packages ship inside the APK and install offline — zero data traffic.** Other distributions install them online once over Wi-Fi.
- **Accounts and containers** — every account keeps its own containers, preferences, image cache and shared folder (`files/accounts/<account>/…`); accounts can be renamed and switched. Each container has its own rootfs, deleting one leaves the others untouched, and containers can be **renamed** (Details → Rename). Choose **Panel** (terminal + desktop) or **Standard** (terminal only, less storage) when creating a container.
- **Strictly Wi-Fi-only downloads** — images, custom URLs and online desktop installs are only allowed over Wi-Fi (including phone hotspots) or Ethernet. On mobile data they pause or abort immediately, and switching from Wi-Fi to mobile data mid-transfer stops the stream at once; there is no bypass switch. Validated archives are kept in the cache and reused, so another container from the same image downloads nothing.
- **Online out of the box** — the app reads the phone's current DNS servers before each start and writes `/etc/resolv.conf`, `/etc/hostname` and `/etc/hosts` inside the container. The container's `/sdcard` maps directly to the account's shared folder, with no storage permission needed.
- **First-run guide and bilingual UI** — a short first-launch guide explains image sources, private storage, desktop packages and Android's limits (reachable later from Settings → Guide & important notes). The UI follows the system language (English / 简体中文).
- **Fully offline desktop payload** — at build time the app resolves the complete dependency closure of `xvfb x11vnc xterm jwm` from the official Ubuntu 24.04 (noble) arm64 indexes, downloads every `.deb` from `ports.ubuntu.com` and verifies it. At run time only packages not already installed in the container are installed, so the distribution's own libc/dpkg are never downgraded.

## Supported images

| Id | Distribution | Package manager | Shell | Official source |
| --- | --- | --- | --- | --- |
| `ubuntu-2404` | Ubuntu 24.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com server cloud root filesystem (~200 MB) |
| `ubuntu-2604` | Ubuntu 26.04.1 LTS | apt | /bin/bash | cloud-images.ubuntu.com (~230 MB) |
| `ubuntu-2204` | Ubuntu 22.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com (~386 MB) |
| `ubuntu-2404-base` | Ubuntu 24.04.5 Base | apt | /bin/bash | cdimage.ubuntu.com (minimal, ~29 MB) |
| `debian-13` | Debian 13 Trixie | apt | /bin/bash | cloud.debian.org (~205 MB) |
| `debian-12` | Debian 12 Bookworm | apt | /bin/bash | cloud.debian.org (~198 MB) |
| `alpine-325` | Alpine Linux 3.25.1 | apk | /bin/ash | dl-cdn.alpinelinux.org minirootfs (~4 MB) |
| `archarm` | Arch Linux ARM | pacman | /bin/bash | os.archlinuxarm.org |
| Custom URL / local file | Any AArch64 userland | detected | detected | your `.tar` / `.tar.gz` / `.tar.xz` |

## Quick start

### Install

Download `openlinux.apk` from [Releases](../../releases/latest), or build it yourself (below):

```sh
adb install -r build/openlinux.apk
```

Requirements: an **ARM64 (arm64-v8a)** Android phone or tablet on **Android 12 (API 31) or newer**. The APK only ships arm64 native code and cannot run containers on x86/x86_64 emulators.

### Using it

1. **New container** → step-by-step wizard: source (official / URL / import) → image → edition (Panel / Standard) → account (set a name or create one) → name → confirm. You can leave the progress page; downloading and unpacking continue in the background.
2. When ready, tap **Terminal** for a root shell inside Linux, or **Desktop**.
3. **Desktop** (Panel edition only): the first open installs Xvfb, x11vnc, JWM (Openbox fallback) and xterm — from the APK's bundled offline packages on Ubuntu 24.04/26.04 and Debian 13 (no data traffic), or online over Wi-Fi once for other distributions — then starts and connects automatically.
4. Tap a container card to see its details (distro, package manager, shell, architecture, runtime, kernel, disk usage, created time, image source, shared folder); rename it via **Details → Rename** or delete it.
5. The account button / gear icon opens Settings: accounts & edition, Wi-Fi-only download status, keep archives, desktop resolution, terminal font size, storage summary, clear image cache, stop all containers.

## How it works

| Piece | What it is |
| --- | --- |
| Runtime | PRoot 5.1.107.106 (Termux arm64 build), patched in place (RUNPATH and dependency names) and loaded from Android's `nativeLibraryDir` |
| Linux programs | Plain AArch64 processes executed natively on the phone's CPU; ptrace-based PRoot emulates `chroot`, bind mounts and uid 0 in user space |
| Terminal | Our JNI library `libolpty.so` (`forkpty` / `TIOCSWINSZ` / process-group kill) + our terminal emulator `openlinux.Term` |
| Images | Official ARM64 rootfs archives (gzip/xz checksum + tar structure validation) → `files/accounts/<account>/containers/<id>/rootfs` |
| Desktop | Xvfb `:1` (`-ac`) + x11vnc on `127.0.0.1:5901` only (`-noshm`) + JWM (taskbar/Start menu, Openbox fallback) + xterm; bundled offline packages for Ubuntu 24.04+/Debian 13; drawn by our RFB 3.8 client |
| Background | Foreground service with a notification and a "Stop all" action; containers keep running while you switch apps |

No external VNC app, no Termux dependency and no daemon: every container is just a tree of ordinary processes traced by PRoot inside the app process. Read [docs/how-it-works.md](docs/how-it-works.md) for the full picture.

## Project layout

```
app/        Android app (Kotlin + Jetpack Compose Material 3, minSdk 31, targetSdk 34)
  src/main/kotlin/org/openlinux/app/        Live, Store, Rootfs, Session, RfbClient, Desktop, Home …
  src/main/kotlin/org/openlinux/app/ui/     ContainersPage, CreatePage, JobPage, ContainerPage,
                                            TerminalPage, DesktopPage, SettingsPage, AboutPage
shared/     Kotlin Multiplatform module (image catalog, PRoot arguments, settings, terminal emulator, tests)
native/     JNI PTY helper pty.cc and build script → libolpty.so
runtime/    fetch.sh + patch_proot.py: PRoot, loader, libtalloc, libandroid-shmem
overlay/    helper files laid into every rootfs (/etc/openlinux-release, /etc/profile.d, openlinux-info)
tools/      env.sh, pack.py/pack.sh (overlay.pack), desktop_payload.py/desktop.sh (bundled desktop
            packages → build/assets/desktop-apt.pack)
docs/       building.md, how-it-works.md, screenshots/
build.sh    one-shot build → build/openlinux.apk
```

## Building

```sh
./build.sh all
```

This downloads the pinned PRoot packages and verifies their SHA-256 sums, builds `libolpty.so` with the NDK, packs the overlay, resolves the Ubuntu 24.04 arm64 official indexes to build the bundled desktop payload (159 `.deb` files), runs the shared unit tests and assembles a signed APK at `build/openlinux.apk` (~96 MB). Prerequisites (JDK 17/21, Android SDK 34, NDK r27+, Python 3.9+, Git Bash works on Windows) and signing variables are documented in [docs/building.md](docs/building.md).

```sh
./gradlew :shared:jvmTest     # unit tests only
VARIANT=debug ./build.sh      # debug APK → build/openlinux-debug.apk
```

## Limitations

- **The kernel is always the phone's own Android kernel, not a separate one** — PRoot only emulates chroot in user space, so every container shares the Android kernel (`uname -r` inside a container shows the Android kernel version — 4.19.191+ on the test phone — and installing a newer Ubuntu does not change it; the downloaded rootfs contains no kernel, so an empty `/boot` is normal). PRoot is not a kernel: no kernel modules, no Docker, no real namespaces; some software that requires specific kernel features may misbehave. Performance is native except on syscall-heavy paths. A genuinely separate kernel would require a full-system VM (QEMU under pure software emulation); the test phone exposes no `/dev/kvm` and no Android Virtualization Framework (AVF/pKVM), so such a VM would be very slow and is not implemented in this app.
- Only ARM64 is supported in this release.
- The desktop runs only while the app's built-in viewer is connected; closing the page or starting a desktop in another container stops the previous one.
- The bundled desktop payload is built for Ubuntu 24.04 (glibc 2.39) and used on Ubuntu 24.04/26.04 and Debian 13; if it cannot run there the app falls back to an online install.
- Typical storage use: about 1 GB for full Ubuntu/Debian images, a few MB for Alpine, about 3 GB for Arch Linux ARM, plus about 310 MB for desktop packages.

## FAQ

### Why is the image 200 MB and not the 3.9 GB on the website?

The 3.9 GB ARM64 file on `ubuntu.com/download/desktop` is a desktop **installation ISO** (`ubuntu-26.04.1-desktop-arm64.iso`, 4.15 GB): a PC kernel, an installer and the desktop as a squashfs. Android + PRoot uses the phone's own kernel and cannot boot an ISO or the kernel inside it. OpenLinux downloads the official Ubuntu cloud image **root filesystem** `root.tar.xz` from `cloud-images.ubuntu.com`: 200.5 MB compressed, 1068.9 MB unpacked (47,185 files), with apt, bash, Python, SSH, the dpkg database and the complete server system. No kernel or installer is inside, which is why the archive is about 200 MB. Debian likewise uses the official `cloud.debian.org` cloud root filesystem (~205 MB).

### Why does `uname -r` report 4.19.191+ and why is `/boot` empty?

PRoot does not emulate a CPU or load a kernel: Linux programs run directly on the phone's Android kernel, so `uname` is always answered by the phone kernel, and the downloaded root filesystem contains no kernel files (`/boot` is empty). This is inherent to PRoot, not an incomplete Ubuntu install; even `apt install linux-image-generic` only places files in `/boot` — nothing can boot them.

### Does the desktop need the network? Will it use mobile data?

On Ubuntu 24.04/26.04 and Debian 13 the desktop packages are bundled in the APK and install offline, using no data at all; other distributions install them online once over Wi-Fi. Every download (images, URLs, online desktop install) is restricted to Wi-Fi / Ethernet and blocked on mobile data.

## Changelog

- **1.3.8**: fixes a crash when touching the desktop (`NetworkOnMainThreadException`: RfbClient pointer/wheel/key messages are now sent from a dedicated background thread). Verified on HONOR LLY-AN00: tap, drag, right-click, wheel, soft keyboard and stopping/restarting the desktop all work.
- **1.3.7**: fixes the bundled desktop — the payload is unpacked under `/opt/openlinux-desktop` (it was unpacked at the root, so `dpkg` found no `.deb` files), Xvfb runs with `-ac` and a stale `/tmp/.X11-unix/X1` is removed, x11vnc runs with `-noshm` (Android's seccomp rejects `shmget` and x11vnc exited), and the RFB client flushes its handshake with a timeout. Verified on HONOR LLY-AN00: the Ubuntu 24.04 desktop starts (JWM taskbar + xterm).
- **1.3.2**: container rename in the details page; all built-in images and apt sources verified to come from the distributions' official domains.
- **1.3.1**: explicit kernel disclosure in container details, About, onboarding and the home hero tag (“shared Android kernel”, with the real kernel version shown); Ubuntu 26.04.1 LTS verified on the HONOR LLY-AN00 (created from the official cloud image, terminal starts, apt 3.2.2 works).
- **1.3.0**: strictly enforced Wi-Fi-only downloads (no mobile bypass; transfers abort when the network leaves Wi-Fi), post-download archive validation with automatic re-download of damaged files, multi-account storage isolated per account with automatic migration of pre-account data, editable account names and Panel/Standard edition selection.
- **1.2.0**: official full images and the step-by-step creation wizard, with each image card showing its official source domain and an official-folder link. Verified on a HONOR LLY-AN00 (Android 14, arm64): install, creation wizard, and creating an Ubuntu 24.04.5 container with the PRoot terminal.
- **1.1.0**: strictly Wi-Fi-only downloads, bundled offline desktop packages (taskbar and Start menu), and the first-run guide.
- **1.0.0**: initial release (PRoot runtime, terminal, multiple containers).

## License

OpenLinux is released under the GNU Affero General Public License v3.0 (see `LICENSE`). Bundled third-party components keep their own licenses: PRoot (GPL-2.0-or-later, Termux build), libtalloc (LGPL-3.0-or-later), libandroid-shmem (Apache-2.0 / BSD-2-Clause), Apache Commons Compress (Apache-2.0), XZ for Java (Public Domain / 0BSD), Jetpack Compose and Kotlin (Apache-2.0). Linux distributions' root filesystems are downloaded from their official servers and remain under their respective licenses.
