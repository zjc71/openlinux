# How OpenLinux works

OpenLinux runs a full Linux userland on an unrooted Android phone. This document describes the
moving parts.

## 1. Why PRoot

Android apps are ordinary unprivileged processes: no `chroot(2)`, no `mount(2)`, no `setuid(0)`.
A Linux distribution needs exactly those. [PRoot](https://proot-me.github.io/) solves this with
`ptrace`: it intercepts the affected system calls of every process in a traced process tree and
emulates them in user space.

- `-r <rootfs>` (equivalent to `chroot`) is emulated by rewriting path lookups: paths inside the
  rootfs are translated to host paths, and paths outside it are hidden or bound.
- `-b` bind mounts are emulated by path translation.
- `-0` fakes uid/gid 0 for all processes.
- `--link2symlink` turns hard links that Android's file system rejects into symlinks (needed by `dpkg`).
- `--kill-on-exit` ties every traced process to PRoot's lifetime.

Every Linux binary is a normal AArch64 ELF executed directly by the phone's kernel on the phone's
cores. There is no instruction translation and no virtual machine; the overhead is the `ptrace`
trap on the emulated syscalls only.

### The runtime files

Termux's arm64 PRoot build expects to live in `/data/data/com.termux/files/usr/lib` and links
`libtalloc.so.2`. Android only extracts APK files named `lib*.so` into `nativeLibraryDir`, and that
directory is not Termux's prefix. `runtime/patch_proot.py` therefore rewrites the binaries in place
(same length, no patchelf needed):

- the ELF RUNPATH `/data/data/com.termux/files/usr/lib` becomes `$ORIGIN`;
- the string `libtalloc.so.2` becomes `libtalloc.so`;
- the files are renamed to `libproot.so`, `libproot-loader.so`, `libtalloc.so`, `libandroid-shmem.so`.

At run time `PROOT_LOADER`, `PROOT_TMP_DIR` and `PROOT_L2S_DIR` are passed through the environment.
`PROOT_TMP_DIR` / `PROOT_L2S_DIR` live in `files/accounts/<account>/containers/<id>/tmp/` (one per container), so
`--link2symlink` and temporary translation files never collide.

A typical command line (built by `shared/.../Launch.kt`):

```
libproot.so --kill-on-exit --link2symlink -0
  -r files/accounts/<account>/containers/<id>/rootfs
  -b /dev -b /proc -b /sys
  -b files/accounts/<account>/containers/<id>/tmp/shm:/dev/shm
  -b <externalFilesDir>:/sdcard
  -w /root
  /usr/bin/env -i HOME=/root USER=root LOGNAME=root SHELL=/bin/bash
      TERM=xterm-256color LANG=C.UTF-8 PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
  /bin/bash -l
```

## 2. Creating a container

`Live.runJob` executes four observable steps on a background dispatcher:

1. **Prepare** — allocate a fresh container id and folder.
2. **Get image** — either download an official image / URL with HTTP Range resume and progress, or
   copy a user-picked archive from a content URI. Archives are cached in `cache/images/` and reused
   when the same image is requested again; they are deleted after a successful install unless
   *Keep downloaded archives* is enabled.
3. **Unpack rootfs** — `Rootfs.extract` sniffs the stream by magic bytes (gzip, xz, plain tar) and
   unpacks with Apache Commons Compress + XZ for Java (pure JVM, no native tar). Entries are
   validated against path traversal and absolute paths; symlinks, hard links, directories and regular
   files are restored with their modes. The `overlay.pack` asset is then unpacked over the rootfs
   (`/etc/openlinux-release`, `/etc/profile.d/openlinux.sh`, `/usr/local/bin/openlinux-info`).
4. **Configure** — inspect the rootfs to detect the package family (`apt` / `apk` / `pacman`) and the
   login shell, write `container.conf`, compute the on-disk size.

Jobs can be cancelled at any step (the partial folder is removed) and failed jobs can be retried.
While any job is downloading/unpacking, `Live` shows it on the home page and in its own page.

Container metadata (`container.conf`) is a simple `key=value` file:

```
name=Ubuntu 24.04
image=ubuntu-2404
distro=Ubuntu
release=24.04.5 LTS
family=apt
shell=/bin/bash
source=https://cdimage.ubuntu.com/...
arch=arm64
created=1735600000
disk.bytes=123456789
```

## 3. Images

`Catalog` (in `shared/.../Images.kt`) lists the built-in offers:

| Id | Distro | Release | Family | Shell | Source |
| --- | --- | --- | --- | --- | --- |
| `ubuntu-2404` | Ubuntu | 24.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com server-cloudimg arm64 root.tar.xz (about 200 MB) |
| `ubuntu-2604` | Ubuntu | 26.04.1 LTS | apt | /bin/bash | cloud-images.ubuntu.com server-cloudimg arm64 root.tar.xz (about 230 MB) |
| `ubuntu-2204` | Ubuntu | 22.04.5 LTS | apt | /bin/bash | cloud-images.ubuntu.com server-cloudimg arm64 root.tar.xz (about 386 MB) |
| `ubuntu-2404-base` | Ubuntu | 24.04.5 Base | apt | /bin/bash | cdimage.ubuntu.com ubuntu-base arm64 (minimal, about 29 MB) |
| `debian-13` | Debian | 13 Trixie | apt | /bin/bash | cloud.debian.org debian-13-genericcloud-arm64.tar.xz (about 205 MB) |
| `debian-12` | Debian | 12 Bookworm | apt | /bin/bash | cloud.debian.org debian-12-genericcloud-arm64.tar.xz (about 198 MB) |
| `alpine-325` | Alpine Linux | 3.25.1 | apk | /bin/ash | dl-cdn.alpinelinux.org aarch64 minirootfs |
| `archarm` | Arch Linux ARM | Rolling | pacman | /bin/bash | os.archlinuxarm.org aarch64 latest |

All offers come from the distributions' own websites; each card in the picker prints the source
domain. The full Ubuntu server and Debian cloud root filesystems are the defaults — a real complete
system of roughly 200–400 MB compressed. `ubuntu-2404-base` stays available as a small (about 29 MB)
official alternative, and Alpine's official minirootfs is about 4 MB by design.

Any other `.tar` / `.tar.gz` / `.tar.xz` with an AArch64 userland can be supplied by URL or imported
from local storage; after unpacking, the family and shell are detected from the rootfs itself.

The new-container flow is a step-by-step wizard: where the system comes from (official / URL /
import), which image (or the URL / file), the edition (Panel / Standard), the account, its name,
and a final check with the storage estimate and the keep-archive switch. Each question is its own
page with a progress bar at the top and Back / Next at the foot; the last button creates the
container and opens its job page.

## 4. Terminal

`native/pty.cc` exposes four JNI calls on `org.openlinux.app.Pty`:

- `open(argv, envp, cols, rows, pidOut)` — `forkpty` + `execve`, returns the PTY master fd;
- `size(fd, cols, rows)` — `TIOCSWINSZ`;
- `reap(pid)` — `waitpid`;
- `hang(pid)` — `SIGHUP`, then `SIGKILL`, to the process group and the process.

`Session` wraps one PTY: a reader thread feeds the bytes into `openlinux.Term` (a Kotlin terminal
emulator handling CSI/OSC sequences, 256/true colour, scroll regions, alternate screen, resize,
scroll-back) and invokes change callbacks; a single-thread executor serialises writes. The Compose
`TermView` draws the `Term` screen buffer and uses an `InputConnection` to receive soft-keyboard text.

`Live` keeps one login shell per container alive across page changes. `TerminalPage` attaches to it,
so returning to the terminal shows the same scroll-back and the same running commands. A foreground
service (`RunningService`) with a low-importance notification keeps the process alive while the user
is in another app; its "Stop all" action is a broadcast receiver that stops every container.

## 5. Desktop

A desktop is a shell command run inside the container (`Launch.desktopCommand`):

```sh
export DISPLAY=:1
mkdir -p /tmp/.X11-unix
rm -f /tmp/.X11-unix/X1 /tmp/.X1-lock
Xvfb :1 -screen 0 1280x800x24 -nolisten tcp -ac &
n=0; while [ $n -lt 60 ] && [ ! -S /tmp/.X11-unix/X1 ]; do sleep 0.25; n=$((n+1)); done
x11vnc -display :1 -forever -shared -rfbport 5901 -listen 127.0.0.1 -nopw -quiet -noxdamage -noshm &
jwm &      # or openbox when jwm is missing
xterm -fa "DejaVu Sans Mono" -fs 11 -geometry 100x30+40+40 &
wait
```

Three details are needed on Android inside PRoot: a stale `/tmp/.X11-unix/X1` from an earlier session is removed
before waiting for the new socket; Xvfb runs with `-ac` because x11vnc cannot read an Xauthority cookie there;
and x11vnc runs with `-noshm` because Android's seccomp rejects SysV `shmget` (ENOSYS) and x11vnc would exit.

The window manager is JWM (taskbar + Start/root menu, configured by `overlay/root/.jwmrc`), with
Openbox as fallback (`overlay/root/.config/openbox/menu.xml`); xterm starts with the DejaVu Sans Mono
Xft font and falls back to core fonts.

Before the first start the packages are installed and `/root/.openlinux-desktop-ready` is written.
For apt-family containers on Ubuntu 24.04/26.04 and Debian 13, OpenLinux unpacks the bundled
`assets/desktop-apt.pack` (whose entries start with `openlinux-desktop/`) under the container's `/opt`
so the `.deb` files appear in `/opt/openlinux-desktop`, runs `dpkg -i` on the packages that are not
installed yet (so the distribution's own libc/dpkg are never downgraded), then deletes the unpacked
`.deb`s. Nothing is downloaded. If the binaries still do not work, or for other
distributions, the app falls back to `Launch.desktopInstallCommand` (`apt-get install xvfb x11vnc
openbox xterm xfonts-base jwm`, `apk add xvfb x11vnc openbox xterm font-misc-misc jwm` or `pacman -S
xorg-server-xvfb x11vnc openbox xterm jwm`) — only when downloads are allowed.

### Data usage rules (strictly Wi-Fi only)

`Live.networkState()` classifies the active network: `WIFI` when it has Wi-Fi/Ethernet transport and
`NET_CAPABILITY_INTERNET` (phone hotspots count as Wi-Fi even when Android marks them metered);
cellular data is `MOBILE`; VPN-only and other connections are `OTHER`; no network is `NONE`.
`Live.downloadsAllowed()` is true only for `WIFI` — there is no preference that allows mobile
downloads (the legacy `wifi.only` key is always treated as on). `Live.wifiMetered()` tells the UI to
flag a metered hotspot. Image and URL downloads check it before starting and again through a throttled gate
(`Rootfs.download(..., gate)`) on every chunk and redirect, so switching from Wi-Fi to mobile data
mid-transfer throws `DataBlockedException` and stops immediately; the `.part` file is kept for resuming
on Wi-Fi. The Create page polls the same state every second and disables its button; online desktop
installs refuse on non-Wi-Fi and a watcher closes the package-manager shell if the network leaves Wi-Fi.
Bundled offline desktop packages need no network and are allowed on any connection.

After a download (and before reusing a cached archive) `Rootfs.verifyArchive` reads every tar entry
and drains the gzip/xz stream so checksums/trailers are validated. A failed validation deletes the
archive and `.part` and downloads once more from scratch; verified files get a `.verified` marker with
size+mtime. Downloaded images are kept in the active account's cache
(`cache/accounts/<account>/images/`) by default (`keep.archive=1`) so another container from the same
image in the same account never downloads it again.

### Accounts and editions

Every account has its own directory tree under `files/accounts/<id>/` (account.conf, app.conf,
containers/), its own cache under `cache/accounts/<id>/images/` and its own shared folder under
`externalFilesDir/accounts/<id>/shared/`. `files/accounts.conf` remembers the active account id.
`Store.ensureAccounts()` migrates pre-account data (`files/containers`, `files/app.conf`,
`cache/images`, external shared files) into the `default` account once. Switching accounts stops all
running containers/desktops, clears jobs and loads that account's containers and preferences. Each
container records `account` and `edition` (`panel` = terminal + desktop, `standard` = terminal only);
standard containers hide/disable the desktop and `Live` refuses desktop setup for them.

`RfbClient` is a small RFB 3.8 client (security type None, Raw encoding, 32-bit true colour)
that connects to `127.0.0.1:5901` inside the app process and decodes frames into an
`ARGB_8888` bitmap; `VncView` draws it and maps gestures (touchpad-style pointer, long-press right
click, two-finger wheel) and key events to RFB pointer/key messages. The handshake flushes every
client message before reading the server's reply, and all client-to-server messages (pointer, click,
wheel, key) are queued on a single background thread (`ol-rfb-tx`) so touch events never touch the
socket on the UI thread (which would raise `NetworkOnMainThreadException`). x11vnc listens on loopback only,
so nothing is exposed to the network. A desktop is exclusive: starting one in another container stops
the previous one, because the bridge uses the single port 5901.

## 6. Files and paths

```
files/accounts.conf                            active account id
files/app.conf                                 global flags (onboarded)
files/accounts/<account>/account.conf          account name, edition, created
files/accounts/<account>/app.conf              per-account preferences (keep.archive, vnc.*, term.size …)
files/accounts/<account>/containers/<id>/container.conf   metadata (see above, includes account + edition)
files/accounts/<account>/containers/<id>/rootfs/          the Linux root filesystem
files/accounts/<account>/containers/<id>/tmp/             PROOT_TMP_DIR
files/accounts/<account>/containers/<id>/tmp/l2s/         PROOT_L2S_DIR (--link2symlink)
files/accounts/<account>/containers/<id>/tmp/shm/         bound to /dev/shm
files/accounts/<account>/containers/<id>/rootfs/sdcard/   mount point for the shared folder
cache/accounts/<account>/images/               downloaded / imported archives (*.part, *.verified)
externalFilesDir/accounts/<account>/shared/    shared folder, seen as /sdcard inside that account's containers
```

Before each start the app rewrites `etc/resolv.conf` (DNS servers of the active Android network plus
1.1.1.1 / 8.8.8.8), `etc/hostname` (`openlinux`) and `etc/hosts`.

## 7. Process model

```
OpenLinuxApp process
├── Compose UI (Home → pages)
├── Live (state: containers, jobs, running sessions, desktops)
├── RunningService (foreground while anything runs)
├── Session threads: ol-pty-<pid>  → libproot.so (traced process tree: shell, desktop, package manager)
├── RfbClient thread (only while a desktop is shown)
└── Job coroutines (download, extract) on Dispatchers.IO
```

There is no separate Linux kernel, daemon or VM. Stopping a container closes its PTY (SIGHUP to the
process group), which tears down the traced tree via PRoot; stopping a desktop additionally closes
the VNC socket and the desktop session.
