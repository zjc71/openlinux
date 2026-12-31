package openlinux

/**
 * A Linux root filesystem OpenLinux can fetch. Every offer is an official AArch64 (ARM64)
 * build hosted on the distribution's own website: cloud-images.ubuntu.com and
 * cdimage.ubuntu.com (Canonical), cloud.debian.org (Debian), dl-cdn.alpinelinux.org
 * (Alpine) and os.archlinuxarm.org (Arch Linux ARM).
 */
data class ImageOffer(
    val id: String,
    val distro: String,
    val release: String,
    val codename: String,
    val family: String,          // apt, apk or pacman
    val shell: String,           // login shell present in the rootfs
    val url: String,
    val downloadBytes: Long,
    val diskBytes: Long,         // rough unpacked size, for the free-space check
    val color: Long,             // ARGB accent used by the container badge
    val noteEn: String,
    val noteZh: String,
) {
    /** File name suggested for the downloaded archive. */
    val fileName: String get() = url.substringAfterLast('/').substringBefore('?')

    /** Domain the archive comes from, shown in the picker so the official source is visible. */
    val sourceHost: String get() = url.substringAfter("://").substringBefore("/")

    /** Official folder listing that holds this exact file, for the "verify on the official site" button. */
    val sourcePage: String get() = url.substringBeforeLast('/') + "/"
    fun note(zh: Boolean): String = if (zh) noteZh else noteEn
}

object Catalog {
    const val UBUNTU_2604 = "ubuntu-2604"
    const val UBUNTU_2404 = "ubuntu-2404"
    const val UBUNTU_2204 = "ubuntu-2204"
    const val UBUNTU_2404_BASE = "ubuntu-2404-base"
    const val DEBIAN_13 = "debian-13"
    const val DEBIAN_12 = "debian-12"
    const val ALPINE_325 = "alpine-325"
    const val ARCH_ARM = "archarm"

    private const val UBUNTU_CLOUD = "https://cloud-images.ubuntu.com/releases"
    private const val UBUNTU_BASE = "https://cdimage.ubuntu.com/ubuntu-base/releases"
    private const val DEBIAN_CLOUD = "https://cloud.debian.org/images/cloud"
    private const val ALPINE = "https://dl-cdn.alpinelinux.org/alpine"

    val offers: List<ImageOffer> = listOf(
        ImageOffer(
            UBUNTU_2404, "Ubuntu", "24.04.5 LTS", "Noble Numbat", "apt", "/bin/bash",
            "$UBUNTU_CLOUD/24.04/release/ubuntu-24.04-server-cloudimg-arm64-root.tar.xz",
            210_312_616L, 1_250_000_000L, 0xFFE95420,
            "The complete official Ubuntu 24.04 LTS Server image (ARM64 root filesystem) from cloud-images.ubuntu.com — apt, bash, Python, SSH and the full base toolchain. Recommended for the desktop.",
            "Ubuntu 官方完整服务器镜像（ARM64 根文件系统），来自 cloud-images.ubuntu.com：自带 apt、bash、Python、SSH 和完整基础工具。推荐用来安装桌面。",
        ),
        ImageOffer(
            UBUNTU_2604, "Ubuntu", "26.04.1 LTS", "Resolute Raccoon", "apt", "/bin/bash",
            "$UBUNTU_CLOUD/26.04/release/ubuntu-26.04-server-cloudimg-arm64-root.tar.xz",
            241_502_076L, 1_350_000_000L, 0xFFE95420,
            "The newest Ubuntu LTS Server image from cloud-images.ubuntu.com: the freshest toolchain, slightly larger than 24.04.",
            "最新的 Ubuntu LTS 官方服务器镜像，来自 cloud-images.ubuntu.com：工具链最新，体积比 24.04 略大。",
        ),
        ImageOffer(
            UBUNTU_2204, "Ubuntu", "22.04.5 LTS", "Jammy Jellyfish", "apt", "/bin/bash",
            "$UBUNTU_CLOUD/22.04/release/ubuntu-22.04-server-cloudimg-arm64-root.tar.xz",
            405_244_364L, 1_800_000_000L, 0xFFE95420,
            "The older Ubuntu LTS Server image from cloud-images.ubuntu.com for software that still expects glibc 2.35.",
            "上一代 Ubuntu LTS 官方服务器镜像，来自 cloud-images.ubuntu.com，适合依赖 glibc 2.35 的旧软件。",
        ),
        ImageOffer(
            UBUNTU_2404_BASE, "Ubuntu", "24.04.5 Base", "Noble Numbat", "apt", "/bin/bash",
            "$UBUNTU_BASE/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
            29_936_675L, 150_000_000L, 0xFFE95420,
            "The minimal Ubuntu base rootfs from cdimage.ubuntu.com: only the essentials (about 29 MB). Small and quick, for when data is tight; add packages yourself with apt.",
            "官方最小化基础镜像（ubuntu-base），来自 cdimage.ubuntu.com：只含最基本的系统（约 29 MB），省流量、解压快；需要什么软件再用 apt 安装。",
        ),
        ImageOffer(
            DEBIAN_13, "Debian", "13 Trixie", "Trixie", "apt", "/bin/bash",
            "$DEBIAN_CLOUD/trixie/latest/debian-13-genericcloud-arm64.tar.xz",
            215_169_452L, 1_250_000_000L, 0xFFD70A53,
            "The official Debian 13 Trixie cloud image root filesystem (ARM64) from cloud.debian.org. Stable, complete and apt-powered.",
            "Debian 官方 Debian 13 Trixie 云镜像根文件系统（ARM64），来自 cloud.debian.org：稳定、完整、自带 apt。",
        ),
        ImageOffer(
            DEBIAN_12, "Debian", "12 Bookworm", "Bookworm", "apt", "/bin/bash",
            "$DEBIAN_CLOUD/bookworm/latest/debian-12-genericcloud-arm64.tar.xz",
            207_099_128L, 1_200_000_000L, 0xFFD70A53,
            "The official Debian 12 Bookworm cloud image root filesystem (ARM64) from cloud.debian.org: a rock-solid base for servers and desktops.",
            "Debian 官方 Debian 12 Bookworm 云镜像根文件系统（ARM64），来自 cloud.debian.org：稳定可靠，服务器和桌面都合适。",
        ),
        ImageOffer(
            ALPINE_325, "Alpine Linux", "3.25.1", "Mini rootfs", "apk", "/bin/ash",
            "$ALPINE/v3.25/releases/aarch64/alpine-minirootfs-3.25.1-aarch64.tar.gz",
            4_048_131L, 12_000_000L, 0xFF0F6E9E,
            "Alpine's own official mini rootfs (aarch64) from dl-cdn.alpinelinux.org: BusyBox, musl and apk. About 4 MB by design — it downloads in seconds and is ideal for quick tests.",
            "Alpine 官方 aarch64 minirootfs，来自 dl-cdn.alpinelinux.org：BusyBox、musl 与 apk。它本来就是约 4 MB 的精简系统，几秒即可下载完成，适合快速体验。",
        ),
        ImageOffer(
            ARCH_ARM, "Arch Linux ARM", "Rolling", "aarch64", "pacman", "/bin/bash",
            "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
            829_367_415L, 3_000_000_000L, 0xFF1793D1,
            "Arch Linux ARM's official aarch64 rootfs from os.archlinuxarm.org with pacman. A large download (about 830 MB) and needs about 3 GB free.",
            "Arch Linux ARM 官方 aarch64 根文件系统，来自 os.archlinuxarm.org，使用 pacman。下载较大（约 830 MB），需要约 3 GB 可用空间。",
        ),
    )

    fun find(id: String): ImageOffer? = offers.firstOrNull { it.id == id }

    /** Family guessed from a custom archive's file name, refined after unpacking. */
    fun familyFromName(name: String): String {
        val n = name.lowercase()
        return when {
            "alpine" in n -> "apk"
            "arch" in n -> "pacman"
            else -> "apt"
        }
    }

    /**
     * Family from the files a distribution puts at its root. `files` are absolute guest paths
     * that exist (`/etc/os-release`, `/etc/alpine-release`, `/etc/arch-release`, ...).
     */
    fun familyFromRoot(files: Set<String>, osRelease: String = ""): String {
        val text = osRelease.lowercase()
        return when {
            "/etc/alpine-release" in files || "/etc/apk" in files || "alpine" in text -> "apk"
            "/etc/arch-release" in files || "/etc/pacman.conf" in files || "arch linux" in text -> "pacman"
            else -> "apt"
        }
    }

    fun shellFor(family: String, hasBash: Boolean, hasAsh: Boolean): String = when {
        family == "apk" && hasAsh -> "/bin/ash"
        hasBash -> "/bin/bash"
        hasAsh -> "/bin/ash"
        else -> "/bin/sh"
    }

    /** Free bytes needed before a container is created: unpacked size plus headroom for the archive. */
    fun requiredBytes(downloadBytes: Long, diskBytes: Long): Long = maxOf(200_000_000L, diskBytes + minOf(downloadBytes, 200_000_000L) + 50_000_000L)
}

/** Human-readable sizes and durations. */
object Meter {
    fun size(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes / 1024.0
        var i = 0
        while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
        return if (v >= 100) "${v.toLong()} ${units[i]}" else {
            val r = (v * 10).toLong() / 10.0
            if (r == r.toLong().toDouble()) "${r.toLong()} ${units[i]}" else "$r ${units[i]}"
        }
    }

    fun speed(bytesPerSecond: Long): String = if (bytesPerSecond <= 0) "" else size(bytesPerSecond) + "/s"

    fun remaining(seconds: Long): String = when {
        seconds <= 0 -> ""
        seconds < 60 -> "<1 min"
        seconds < 3600 -> "${(seconds + 59) / 60} min"
        else -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
    }

    fun clock(epochSeconds: Long): String {
        // Civil date from Unix time (UTC); enough for container metadata, no platform date API in commonMain.
        var days = epochSeconds / 86400
        val secs = ((epochSeconds % 86400) + 86400) % 86400
        var z = days + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + if (mp < 10) 3 else -9
        val year = y + if (m <= 2) 1 else 0
        fun two(v: Int) = if (v < 10) "0$v" else "$v"
        return "$year-${two(m.toInt())}-${two(d.toInt())} ${two((secs / 3600).toInt())}:${two((secs / 60 % 60).toInt())} UTC"
    }
}
