package openlinux

/** Builds the PRoot command lines and the shell snippets that run inside a container. */
object Launch {
    const val DEFAULT_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    const val DESKTOP_READY = "/root/.openlinux-desktop-ready"
    const val DESKTOP_DISPLAY = ":1"
    const val DESKTOP_PORT = 5901
    const val XTERM_GEOMETRY = "100x30+40+40"

    /** Environment for the host-side PRoot process itself. */
    fun runtimeEnv(prootLoader: String, tmpDir: String, l2sDir: String): List<String> = listOf(
        "PROOT_LOADER=$prootLoader",
        "PROOT_TMP_DIR=$tmpDir",
        "PROOT_L2S_DIR=$l2sDir",
        // Keep a predictable PATH for PRoot itself; the guest environment is built separately.
        "PATH=/system/bin:/system/xbin:/vendor/bin:$tmpDir",
    )

    /** Environment handed to the Linux program by `/usr/bin/env -i`. */
    fun guestEnv(shell: String, display: String? = null, extra: List<String> = emptyList()): List<String> = buildList {
        add("HOME=/root")
        add("USER=root")
        add("LOGNAME=root")
        add("SHELL=$shell")
        add("TERM=xterm-256color")
        add("LANG=C.UTF-8")
        add("PATH=$DEFAULT_PATH")
        if (display != null) add("DISPLAY=$display")
        addAll(extra)
    }

    /**
     * PRoot options shared by terminals, one-off commands and the desktop session.
     * `binds` uses PRoot's `host:guest` syntax (or a single path to bind at the same place).
     */
    fun prootArgs(
        proot: String,
        rootfs: String,
        binds: List<String>,
        workdir: String,
        guestCommand: List<String>,
        rootId: Boolean = true,
        link2Symlink: Boolean = true,
        killOnExit: Boolean = true,
    ): List<String> = buildList {
        add(proot)
        if (killOnExit) add("--kill-on-exit")
        if (link2Symlink) add("--link2symlink")
        if (rootId) add("-0")
        add("-r"); add(rootfs)
        for (b in binds) { add("-b"); add(b) }
        if (workdir.isNotEmpty()) { add("-w"); add(workdir) }
        addAll(guestCommand)
    }

    /** An interactive login shell, as the terminal page starts it. */
    fun loginArgs(
        proot: String, rootfs: String, binds: List<String>, shell: String,
        display: String? = null, extraEnv: List<String> = emptyList(),
    ): List<String> = prootArgs(
        proot, rootfs, binds, "/root",
        listOf("/usr/bin/env", "-i") + guestEnv(shell, display, extraEnv) + listOf(shell, "-l"),
    )

    /** A non-interactive shell command (`shell -lc command`) on a PTY. */
    fun commandArgs(
        proot: String, rootfs: String, binds: List<String>, shell: String, command: String,
        display: String? = null, extraEnv: List<String> = emptyList(),
    ): List<String> = prootArgs(
        proot, rootfs, binds, "/root",
        listOf("/usr/bin/env", "-i") + guestEnv(shell, display, extraEnv) + listOf(shell, "-lc", command),
    )

    const val BUNDLED_DESKTOP_DIR = "/opt/openlinux-desktop"

    /** Packages needed for the Xvfb + x11vnc + window manager + taskbar + xterm desktop, or null. */
    fun desktopPackages(family: String): String? = when (family) {
        "apt" -> "xvfb x11vnc openbox xterm xfonts-base jwm"
        "apk" -> "xvfb x11vnc openbox xterm font-misc-misc jwm"
        "pacman" -> "xorg-server-xvfb x11vnc openbox xterm jwm"
        else -> null
    }

    /**
     * True when the desktop packages bundled in the APK can be installed into this container:
     * the payload is built for Ubuntu 24.04 (glibc 2.39), which also runs on Ubuntu 26.04 and
     * Debian 13 (newer glibc). Older releases (Ubuntu 22.04, Debian 12) install online.
     */
    fun canUseBundledDesktop(family: String, distro: String, release: String): Boolean {
        if (family != "apt") return false
        val r = release.lowercase()
        if ("24.04" in r || "26.04" in r || "noble" in r || "resolute" in r) return true
        return distro.startsWith("Debian", ignoreCase = true) && ("13" in r || "trixie" in r)
    }

    /**
     * Installs the desktop from the packages unpacked to BUNDLED_DESKTOP_DIR — no network.
     * Packages that are already installed (libc, dpkg, core libraries, ...) are left alone so
     * the distribution's own newer versions are never replaced by the bundled ones. Prints
     * "BUNDLED_DESKTOP_FAILED" and exits non-zero when a needed binary is still missing.
     */
    fun desktopBundledCommand(): String = buildString {
        append("export DEBIAN_FRONTEND=noninteractive; ")
        append("LIST=''; ")
        append("for f in $BUNDLED_DESKTOP_DIR/*.deb; do ")
        append("p=\$(basename \"\$f\"); p=\${p%%_*}; ")
        append("dpkg-query -s \"\$p\" 2>/dev/null | grep -q '^Status: install ok installed' || LIST=\"\$LIST \$f\"; ")
        append("done; ")
        append("if [ -n \"\$LIST\" ]; then dpkg -i \$LIST || true; dpkg --configure -a || true; fi; ")
        append("rm -rf $BUNDLED_DESKTOP_DIR; ")
        append("if command -v Xvfb >/dev/null 2>&1 && command -v x11vnc >/dev/null 2>&1 && command -v xterm >/dev/null 2>&1 && ")
        append("(command -v jwm >/dev/null 2>&1 || command -v openbox >/dev/null 2>&1); then ")
        append("touch $DESKTOP_READY; else echo BUNDLED_DESKTOP_FAILED; exit 1; fi")
    }

    /**
     * Installs a small X11 desktop inside the container with the container's own package
     * manager and writes the ready marker (online install for every family).
     */
    fun desktopInstallCommand(family: String): String? = when (family) {
        "apt" -> "export DEBIAN_FRONTEND=noninteractive; " +
            "apt-get update && apt-get install -y --no-install-recommends xvfb x11vnc openbox xterm xfonts-base jwm && " +
            "touch $DESKTOP_READY"
        "apk" -> "apk update && apk add --no-cache xvfb x11vnc openbox xterm font-misc-misc jwm && touch $DESKTOP_READY"
        "pacman" -> "pacman -Sy --noconfirm --needed xorg-server-xvfb x11vnc openbox xterm jwm && touch $DESKTOP_READY"
        else -> null
    }

    /**
     * Starts a virtual X server, a loopback-only VNC bridge, a window manager with a taskbar
     * (JWM, falling back to Openbox) and a terminal in one persistent shell. `wait` keeps
     * the session (and therefore the container) alive.
     */
    fun desktopCommand(width: Int, height: Int, port: Int = DESKTOP_PORT): String = buildString {
        append("export DISPLAY=$DESKTOP_DISPLAY\n")
        append("mkdir -p /tmp/.X11-unix\n")
        // A stale X1 socket and lock from an earlier desktop session would let the wait loop
        // below pass before the new Xvfb is ready; x11vnc would then fail to connect.
        append("rm -f /tmp/.X11-unix/X1 /tmp/.X1-lock\n")
        // -ac: no Xauthority cookie. Inside PRoot the cookie file is not found by x11vnc,
        // which otherwise exits with "cannot find X authority" and never opens the VNC port.
        append("Xvfb $DESKTOP_DISPLAY -screen 0 ${width}x${height}x24 -nolisten tcp -ac >/tmp/openlinux-xvfb.log 2>&1 &\n")
        append("n=0; while [ ${'$'}n -lt 60 ] && [ ! -S /tmp/.X11-unix/X1 ]; do sleep 0.25; n=${'$'}((n+1)); done\n")
        // -noshm: Android's seccomp rejects SysV shmget (ENOSYS); x11vnc exits with status 1
        // right after "shmget(scanline) failed" unless MIT-SHM is disabled.
        append("x11vnc -display $DESKTOP_DISPLAY -forever -shared -rfbport $port -listen 127.0.0.1 -nopw -quiet -noxdamage -noshm >/tmp/openlinux-vnc.log 2>&1 &\n")
        append("if command -v jwm >/dev/null 2>&1; then jwm >/tmp/openlinux-wm.log 2>&1 & elif command -v openbox >/dev/null 2>&1; then openbox >/tmp/openlinux-wm.log 2>&1 & fi\n")
        append("if command -v xterm >/dev/null 2>&1; then (xterm -fa \"DejaVu Sans Mono\" -fs 11 -geometry $XTERM_GEOMETRY || xterm -geometry $XTERM_GEOMETRY) >/tmp/openlinux-xterm.log 2>&1 & fi\n")
        append("wait\n")
    }

    /** POSIX single-quote escaping for shell snippets we build ourselves. */
    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
