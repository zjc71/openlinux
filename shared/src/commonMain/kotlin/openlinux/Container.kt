package openlinux

/** One Linux container: its folder under files/containers/ID, and the metadata kept beside it. */
class Device(val id: String, val conf: Settings) {
    val name: String get() = conf[Settings.NAME].ifEmpty { id }
    val distro: String get() = conf[Settings.DISTRO].ifEmpty { "Linux" }
    val release: String get() = conf[Settings.RELEASE]
    val family: String get() = conf[Settings.FAMILY].ifEmpty { "apt" }
    val shell: String get() = conf[Settings.SHELL].ifEmpty { "/bin/bash" }
    val image: String get() = conf[Settings.IMAGE]
    val display: String get() = (distro + " " + release).trim()
    val edition: String get() = Editions.of(conf[Settings.EDITION])
    val panel: Boolean get() = Editions.isPanel(edition)
    val account: String get() = conf[Settings.ACCOUNT]
    val created: Long get() = conf.long(Settings.CREATED, 0L)
    val diskBytes: Long get() = conf.long(Settings.DISK, 0L)
}

object Fleet {
    val rule = Regex("[a-z0-9][a-z0-9-]{0,31}")

    fun valid(id: String) = rule.matches(id)

    /** The next free container directory: c1, c2, ... skipping ids that are installed or being made. */
    fun fresh(taken: Collection<String>): String {
        var i = 1
        while ("c$i" in taken) i++
        return "c$i"
    }

    /** A container name not used yet, e.g. "Ubuntu 24.04", "Ubuntu 24.04 2". */
    fun uniqueName(base: String, existing: Collection<String>): String {
        val b = base.trim().ifEmpty { base }
        if (b !in existing) return b
        var i = 2
        while ("$b $i" in existing) i++
        return "$b $i"
    }

    /** Directory name for a downloaded custom URL, safe on every file system. */
    fun safeFileName(url: String, fallback: String = "rootfs.tar.gz"): String {
        val raw = url.substringBefore('?').substringAfterLast('/').substringAfterLast('\\')
        val clean = raw.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._-") it else '_' }.joinToString("")
        val name = clean.trim('.', '_').ifEmpty { fallback }
        return name.take(80)
    }
}
