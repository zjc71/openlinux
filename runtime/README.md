# The runtime

OpenLinux does not emulate a CPU and does not start a virtual machine.  Every Linux
program is an ordinary AArch64 process of the app, started on the phone's own cores.

Android apps may not call `chroot(2)`, `mount(2)` or `setuid(0)`.  The runtime that
fills that gap is [PRoot](https://proot-me.github.io/) 5.1.107.106, built by the
Termux project for Android/arm64:

* `runtime/fetch.sh` downloads the pinned Termux packages (PRoot, talloc,
  libandroid-shmem) and verifies their SHA-256 sums;
* `runtime/patch_proot.py` extracts `proot`, its guest ELF loader (`loader`), and the
  two shared libraries, then rewrites PRoot's dynamic strings in place:
  its RUNPATH becomes `$ORIGIN` and `libtalloc.so.2` becomes `libtalloc.so`, because
  Android only extracts APK libraries whose names end in `.so`;
* the four results live in `build/jni/arm64-v8a/` as `libproot.so`,
  `libproot-loader.so`, `libtalloc.so` and `libandroid-shmem.so` together with
  `libolpty.so` (our JNI PTY helper, `native/pty.cc`).

At run time the app starts `libproot.so` from its `nativeLibraryDir`:

```
libproot.so --kill-on-exit --link2symlink -0 \
  -r <files>/containers/<id>/rootfs \
  -b /dev -b /proc -b /sys \
  -b <files>/containers/<id>/tmp/shm:/dev/shm \
  -b <external files dir>:/sdcard \
  -w /root \
  /usr/bin/env -i HOME=/root USER=root LOGNAME=root TERM=xterm-256color \
     LANG=C.UTF-8 PATH=... SHELL=/bin/bash \
  /bin/bash -l
```

`-0` makes every process believe it is root inside the container, `-r` makes the
extracted rootfs its `/`, and `-b` hands selected Android paths (devices, procfs,
sysfs, shared folder) through.  File-system and credential changes are answered by
PRoot in user space; nothing outside the container is modified.

`PROOT_TMP_DIR` and `PROOT_L2S_DIR` point into the container's `tmp/` directory and
`PROOT_LOADER` points at `libproot-loader.so` in `nativeLibraryDir`.

## Limits

* Root inside the container is an illusion provided by PRoot; the Linux kernel still
  runs these processes as an ordinary Android app.
* Android does not let an app create device nodes.  `/dev` is the phone's own `/dev`
  bound into the container.
* Because Linux runs on the Android kernel without namespaces, all containers share
  the app's network and process table.  Only one graphical desktop is run at a time
  (port 5901 on loopback).
* This release bundles only the AArch64 runtime (`arm64-v8a`).
