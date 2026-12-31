package openlinux

/** A small "key=value" store used for the app's preferences and for each container's metadata. */
class Settings(text: String = "") {
    private val map = LinkedHashMap<String, String>()

    init {
        for (l in text.lines()) {
            val i = l.indexOf('=')
            if (i > 0 && !l.startsWith("#")) map[l.substring(0, i).trim()] = l.substring(i + 1).trim()
        }
    }

    operator fun get(k: String): String = map[k] ?: DEFAULTS[k] ?: ""
    operator fun set(k: String, v: String) {
        val c = v.filter { it >= ' ' }.trim()
        if (c == (DEFAULTS[k] ?: "")) map.remove(k) else map[k] = c
    }

    fun has(k: String) = map.containsKey(k)
    fun on(k: String) = get(k) == "1"
    fun number(k: String, or: Int) = get(k).toIntOrNull() ?: or
    fun long(k: String, or: Long) = get(k).toLongOrNull() ?: or
    val keys: Set<String> get() = map.keys.toSet()
    override fun toString() = map.entries.joinToString("") { "${it.key}=${it.value}\n" }

    companion object {
        // per container
        const val NAME = "name"
        const val IMAGE = "image"
        const val DISTRO = "distro"
        const val RELEASE = "release"
        const val FAMILY = "family"
        const val SHELL = "shell"
        const val SOURCE = "source"
        const val CREATED = "created"
        const val DISK = "disk.bytes"
        const val ARCH = "arch"
        const val EDITION = "edition"
        const val ACCOUNT = "account"

        // app-wide / account
        const val LAST = "last"
        const val KEEP_ARCHIVE = "keep.archive"
        const val VNC_WIDTH = "vnc.width"
        const val VNC_HEIGHT = "vnc.height"
        const val TERM_SIZE = "term.size"
        const val ONBOARDED = "onboarded"
        const val WIFI_ONLY = "wifi.only"
        const val ACTIVE_ACCOUNT = "active.account"

        val DEFAULTS = mapOf(
            FAMILY to "apt", SHELL to "/bin/bash", ARCH to "arm64",
            EDITION to "panel",
            KEEP_ARCHIVE to "1", WIFI_ONLY to "1", VNC_WIDTH to "1280", VNC_HEIGHT to "800", TERM_SIZE to "13",
        )
    }
}
