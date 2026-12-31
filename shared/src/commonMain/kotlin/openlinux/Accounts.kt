package openlinux

/**
 * The two ways a container can be set up:
 *  - PANEL:    the full edition with the desktop (Xvfb + VNC + JWM taskbar/Start menu) and terminal.
 *  - STANDARD: terminal only, no desktop panel; smaller and lighter for servers and development.
 */
object Editions {
    const val PANEL = "panel"
    const val STANDARD = "standard"

    val all: List<String> = listOf(PANEL, STANDARD)

    fun of(value: String?): String = if (value == STANDARD) STANDARD else PANEL

    fun isPanel(value: String?): Boolean = of(value) == PANEL

    fun label(edition: String, zh: Boolean): String = when (of(edition)) {
        STANDARD -> if (zh) "普通版" else "Standard"
        else -> if (zh) "面板版" else "Panel"
    }

    /** Short one-line summary used on cards and summaries. */
    fun summary(edition: String, zh: Boolean): String = when (of(edition)) {
        STANDARD -> if (zh) "仅终端，不带桌面面板，占用更少" else "Terminal only, no desktop panel, lighter on storage"
        else -> if (zh) "带桌面面板（任务栏与开始菜单）和终端" else "Desktop with taskbar/Start menu, plus terminal"
    }

    /** Longer explanation used on the edition picker. */
    fun detail(edition: String, zh: Boolean): String = when (of(edition)) {
        STANDARD -> if (zh)
            "只有 Linux 终端和命令行环境，不安装 Xvfb/VNC/窗口管理器，适合服务器、开发和省空间的场景。之后仍可在终端里手动安装桌面程序。"
        else
            "Linux terminal only, without Xvfb/VNC/window manager. Best for servers, development and saving storage; desktop programs can still be installed by hand later."
        else -> if (zh)
            "在终端之外提供轻量 X11 桌面：Xvfb 虚拟屏幕、仅本机可访问的 x11vnc、带任务栏和开始菜单的 JWM 窗口管理器以及 xterm，由内置 VNC 查看器显示。Ubuntu 24.04/26.04 与 Debian 13 可离线安装预置组件。"
        else
            "Terminal plus a lightweight X11 desktop: Xvfb, loopback-only x11vnc, JWM with a taskbar and Start menu and xterm, shown by the built-in VNC viewer. Ubuntu 24.04/26.04 and Debian 13 can install it offline from bundled packages."
    }
}

/**
 * An app-level account. Every account keeps its own containers, image cache, preferences and
 * shared folder under files/accounts/<id>/, so nothing is mixed in one global local bucket.
 */
data class Account(
    val id: String,
    val name: String,
    val edition: String = Editions.PANEL,
    val created: Long = 0L,
) {
    val panel: Boolean get() = Editions.isPanel(edition)

    fun toSettings(): Settings {
        val s = Settings()
        s[Settings.NAME] = name
        s[Settings.EDITION] = Editions.of(edition)
        if (created > 0) s[Settings.CREATED] = created.toString()
        return s
    }

    companion object {
        fun fromSettings(id: String, s: Settings): Account {
            val n = AccountNames.clean(s[Settings.NAME]).ifEmpty { AccountNames.fallback(id) }
            return Account(
                id = id,
                name = n,
                edition = Editions.of(s[Settings.EDITION]),
                created = s.long(Settings.CREATED, 0L),
            )
        }
    }
}

object AccountNames {
    const val MAX = 24

    /** Trims, drops control characters and limits the length; empty when nothing usable is left. */
    fun clean(raw: String): String = raw.filter { it >= ' ' && it != '\u007f' }.trim().replace(Regex("\\s+"), " ").take(MAX).trim()

    fun valid(raw: String): Boolean = clean(raw).isNotEmpty()

    fun fallback(id: String): String = if (id == "default") "默认账户" else id.ifBlank { "账户" }
}
