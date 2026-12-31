package openlinux

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogTest {
    @Test fun everyImageIsAnArm64ArchiveWithAUniqueId() {
        assertTrue(Catalog.offers.size >= 6)
        assertEquals(Catalog.offers.size, Catalog.offers.map { it.id }.toSet().size)
        for (o in Catalog.offers) {
            assertTrue(o.id.matches(Fleet.rule), o.id)
            assertTrue(o.url.endsWith(".tar.gz") || o.url.endsWith(".tar.xz"), o.url)
            assertTrue(o.url.contains("arm64") || o.url.contains("aarch64"), o.url)
            assertTrue(o.shell.startsWith("/bin/"), o.shell)
            assertTrue(o.family in setOf("apt", "apk", "pacman"))
            assertTrue(o.downloadBytes > 0 && o.diskBytes >= o.downloadBytes)
            assertTrue(o.note(true).isNotBlank() && o.note(false).isNotBlank())
        }
        assertEquals(Catalog.UBUNTU_2404, Catalog.offers.first().id)
        assertNotNull(Catalog.find(Catalog.UBUNTU_2404))
        assertNotNull(Catalog.find(Catalog.UBUNTU_2404_BASE))
        assertNull(Catalog.find("no-such-image"))
    }

    @Test fun everyImageComesFromTheDistributionsOfficialWebsite() {
        val official = setOf(
            "cloud-images.ubuntu.com", "cdimage.ubuntu.com", "cloud.debian.org",
            "dl-cdn.alpinelinux.org", "os.archlinuxarm.org",
        )
        for (o in Catalog.offers) {
            assertTrue(o.sourceHost in official, "${o.id}: ${o.sourceHost}")
            assertTrue(o.url.startsWith("https://") || o.id == Catalog.ARCH_ARM, o.url)
        }
        // The full Ubuntu server image is the default: the minimal base is an explicit, separate offer.
        val ubuntu = Catalog.find(Catalog.UBUNTU_2404)!!
        assertTrue(ubuntu.downloadBytes > 150_000_000L, "full Ubuntu image expected")
        assertTrue(ubuntu.sourceHost == "cloud-images.ubuntu.com")
        assertTrue(Catalog.find(Catalog.UBUNTU_2404_BASE)!!.downloadBytes < 50_000_000L)
        assertTrue(Catalog.find(Catalog.DEBIAN_13)!!.sourceHost == "cloud.debian.org")
        assertTrue(Catalog.find(Catalog.DEBIAN_13)!!.downloadBytes > 150_000_000L)
    }

    @Test fun familyAndShellAreDetectedFromTheRoot() {
        assertEquals("apk", Catalog.familyFromRoot(setOf("/etc/alpine-release", "/bin/sh")))
        assertEquals("pacman", Catalog.familyFromRoot(setOf("/etc/arch-release", "/etc/pacman.conf")))
        assertEquals("apt", Catalog.familyFromRoot(setOf("/etc/os-release", "/usr/bin/apt-get"), "ID=ubuntu\nVERSION_ID=\"24.04\""))
        assertEquals("apk", Catalog.familyFromRoot(emptySet(), "NAME=\"Alpine Linux\""))
        assertEquals("apk", Catalog.familyFromName("alpine-minirootfs-3.25.1-aarch64.tar.gz"))
        assertEquals("pacman", Catalog.familyFromName("ArchLinuxARM-aarch64-latest.tar.gz"))
        assertEquals("apt", Catalog.familyFromName("debian-13-rootfs.tar.xz"))
        assertEquals("/bin/ash", Catalog.shellFor("apk", hasBash = true, hasAsh = true))
        assertEquals("/bin/bash", Catalog.shellFor("apt", hasBash = true, hasAsh = false))
        assertEquals("/bin/sh", Catalog.shellFor("apt", hasBash = false, hasAsh = false))
        assertEquals("/bin/ash", Catalog.shellFor("apt", hasBash = false, hasAsh = true))
    }

    @Test fun freeSpaceRequirementHasHeadroom() {
        val ubuntu = Catalog.find(Catalog.UBUNTU_2404)!!
        val need = Catalog.requiredBytes(ubuntu.downloadBytes, ubuntu.diskBytes)
        assertTrue(need > ubuntu.diskBytes + ubuntu.downloadBytes)
        assertTrue(Catalog.requiredBytes(1_000, 1_000) >= 200_000_000)
    }
}

class LaunchTest {
    private val proot = "/data/app/lib/arm64/libproot.so"
    private val rootfs = "/data/user/0/org.openlinux.app/files/containers/c1/rootfs"
    private val binds = listOf("/dev", "/proc", "/sys", "/tmp/shm:/dev/shm", "/sdcard")

    @Test fun loginShellIsRootInsideTheRootfs() {
        val a = Launch.loginArgs(proot, rootfs, binds, "/bin/bash")
        assertEquals(proot, a[0])
        assertTrue("--kill-on-exit" in a)
        assertTrue("--link2symlink" in a)
        val zero = a.indexOf("-0")
        assertTrue(zero > 0)
        assertEquals("-r", a[a.indexOf("-r")]); assertEquals(rootfs, a[a.indexOf("-r") + 1])
        assertEquals(5, a.count { it == "-b" })
        assertContains(a, "/sdcard")
        val w = a.indexOf("-w"); assertEquals("/root", a[w + 1])
        val env = a.indexOf("/usr/bin/env")
        assertEquals("-i", a[env + 1])
        assertContains(a, "HOME=/root")
        assertContains(a, "LANG=C.UTF-8")
        assertContains(a, "SHELL=/bin/bash")
        assertContains(a, "TERM=xterm-256color")
        assertFalse(a.any { it.startsWith("DISPLAY=") })
        assertEquals(listOf("/bin/bash", "-l"), a.takeLast(2))
    }

    @Test fun commandAndDesktopDisplay() {
        val a = Launch.commandArgs(proot, rootfs, binds, "/bin/ash", "apk add xvfb", display = ":1")
        assertContains(a, "DISPLAY=:1")
        assertContains(a, "SHELL=/bin/ash")
        assertEquals(listOf("/bin/ash", "-lc", "apk add xvfb"), a.takeLast(3))
    }

    @Test fun desktopCommandsForEachPackageManager() {
        for (family in listOf("apt", "apk", "pacman")) {
            val c = Launch.desktopInstallCommand(family)
            assertNotNull(c, family)
            assertContains(c, Launch.DESKTOP_READY)
            assertContains(c, "x11vnc")
            assertNotNull(Launch.desktopPackages(family))
        }
        assertNull(Launch.desktopInstallCommand("unknown"))
        val d = Launch.desktopCommand(1280, 800)
        assertContains(d, "Xvfb :1 -screen 0 1280x800x24")
        assertContains(d, "x11vnc -display :1")
        assertContains(d, "-rfbport 5901")
        assertContains(d, "-listen 127.0.0.1")
        assertContains(d, "openbox")
        assertContains(d, "jwm")
        assertContains(d, "xterm")
        assertTrue(d.trimEnd().endsWith("wait"))
    }

    @Test fun bundledDesktopOnlyForNewerAptRootfs() {
        assertTrue(Launch.canUseBundledDesktop("apt", "Ubuntu", "24.04.5 LTS"))
        assertTrue(Launch.canUseBundledDesktop("apt", "Ubuntu", "26.04.1 LTS"))
        assertTrue(Launch.canUseBundledDesktop("apt", "Debian", "13 Trixie"))
        assertFalse(Launch.canUseBundledDesktop("apt", "Ubuntu", "22.04.5 LTS"))
        assertFalse(Launch.canUseBundledDesktop("apt", "Debian", "12 Bookworm"))
        assertFalse(Launch.canUseBundledDesktop("apk", "Alpine Linux", "3.25.1"))
        assertFalse(Launch.canUseBundledDesktop("pacman", "Arch Linux ARM", "Rolling"))
        val b = Launch.desktopBundledCommand()
        assertContains(b, Launch.BUNDLED_DESKTOP_DIR)
        assertContains(b, "dpkg -i")
        assertContains(b, "dpkg-query -s")
        assertContains(b, "install ok installed")
        assertContains(b, Launch.DESKTOP_READY)
        assertFalse(b.contains("apt-get update"))
        assertContains(Launch.desktopCommand(1280, 800), "DejaVu Sans Mono")
    }

    @Test fun quotingAndRuntimeEnvironment() {
        assertEquals("'it'\\''s'", Launch.quote("it's"))
        val e = Launch.runtimeEnv("/lib/libproot-loader.so", "/tmp/c1", "/tmp/c1/l2s")
        assertContains(e, "PROOT_LOADER=/lib/libproot-loader.so")
        assertContains(e, "PROOT_TMP_DIR=/tmp/c1")
        assertContains(e, "PROOT_L2S_DIR=/tmp/c1/l2s")
    }
}

class MeterTest {
    @Test fun sizes() {
        assertEquals("0 B", Meter.size(0))
        assertEquals("1023 B", Meter.size(1023))
        assertEquals("1 KB", Meter.size(1024))
        assertEquals("1.5 KB", Meter.size(1536))
        assertEquals("29.3 MB", Meter.size(30_800_000))
        assertEquals("114 MB", Meter.size(120_000_000))
        assertEquals("2.4 GB", Meter.size(2_600_000_000))
        assertEquals("—", Meter.size(-1))
    }

    @Test fun speedAndDuration() {
        assertEquals("", Meter.speed(0))
        assertEquals("1.5 MB/s", Meter.speed(1_572_864))
        assertEquals("", Meter.remaining(0))
        assertEquals("<1 min", Meter.remaining(42))
        assertEquals("2 min", Meter.remaining(61))
        assertEquals("1 h 1 min", Meter.remaining(3660))
        assertEquals("1970-01-01 00:00 UTC", Meter.clock(0))
        assertEquals("2023-11-14 22:13 UTC", Meter.clock(1_700_000_000))
    }
}

class FleetTest {
    @Test fun idsAndNames() {
        assertTrue(Fleet.valid("c1"))
        assertFalse(Fleet.valid("../etc"))
        assertFalse(Fleet.valid(""))
        assertEquals("c4", Fleet.fresh(listOf("c1", "c2", "c3")))
        assertEquals("c1", Fleet.fresh(emptyList()))
        assertEquals("Ubuntu 24.04", Fleet.uniqueName("Ubuntu 24.04", listOf("Debian 13")))
        assertEquals("Ubuntu 24.04 2", Fleet.uniqueName("Ubuntu 24.04", listOf("Ubuntu 24.04")))
        assertEquals("Ubuntu 24.04 3", Fleet.uniqueName("Ubuntu 24.04", listOf("Ubuntu 24.04", "Ubuntu 24.04 2")))
        assertEquals("rootfs.tar.xz", Fleet.safeFileName("https://example.org/a/b/rootfs.tar.xz?token=1"))
        assertEquals("tar.gz", Fleet.safeFileName("https://example.org/中文.tar.gz"))
    }
}

class SettingsTest {
    @Test fun roundTripAndDefaults() {
        val s = Settings("name=My Linux\nshell=/bin/ash\n# comment\nempty=\n")
        assertEquals("My Linux", s[Settings.NAME])
        assertEquals("/bin/ash", s[Settings.SHELL])
        assertEquals("apt", s[Settings.FAMILY])
        assertEquals("1", s[Settings.KEEP_ARCHIVE])
        assertEquals("1", s[Settings.WIFI_ONLY])
        s[Settings.NAME] = "Renamed"
        s[Settings.FAMILY] = "apt" // default: not written
        assertFalse(s.has(Settings.FAMILY))
        assertTrue(s.toString().contains("name=Renamed\n"))
        assertFalse(s.toString().contains("family="))
        assertEquals(1280, Settings("").number(Settings.VNC_WIDTH, 0))
        assertEquals(31L, Settings("x=31").long("x", 0L))
    }
}

class AccountTest {
    @Test fun editionsHaveTwoChoicesAndPanelIsDefault() {
        assertEquals(listOf(Editions.PANEL, Editions.STANDARD), Editions.all)
        assertEquals(Editions.PANEL, Editions.of(null))
        assertEquals(Editions.PANEL, Editions.of("something-else"))
        assertEquals(Editions.STANDARD, Editions.of(Editions.STANDARD))
        assertTrue(Editions.isPanel(Editions.PANEL))
        assertFalse(Editions.isPanel(Editions.STANDARD))
        for (e in Editions.all) {
            assertTrue(Editions.label(e, true).isNotBlank())
            assertTrue(Editions.label(e, false).isNotBlank())
            assertTrue(Editions.summary(e, true).isNotBlank())
            assertTrue(Editions.detail(e, false).isNotBlank())
        }
        assertEquals("面板版", Editions.label(Editions.PANEL, true))
        assertEquals("普通版", Editions.label(Editions.STANDARD, true))
    }

    @Test fun accountNamesAreSanitised() {
        assertEquals("Alice", AccountNames.clean("  Alice  "))
        assertEquals("A B", AccountNames.clean("A\t\n B"))
        assertEquals(AccountNames.MAX, AccountNames.clean("x".repeat(80)).length)
        assertTrue(AccountNames.valid(" 工作 "))
        assertFalse(AccountNames.valid("   "))
        assertEquals("默认账户", AccountNames.fallback("default"))
        assertEquals("ab12", AccountNames.fallback("ab12"))
    }

    @Test fun accountRoundTripKeepsEditionAndName() {
        val a = Account("u1", "工作账户", Editions.STANDARD, 1_700_000_000L)
        val back = Account.fromSettings("u1", a.toSettings())
        assertEquals(a, back)
        assertFalse(back.panel)
        assertTrue(Account("u2", "Home", Editions.PANEL).panel)
        // Old accounts without an edition keep the panel edition.
        val legacy = Account.fromSettings("u3", Settings("name=Old\n"))
        assertEquals(Editions.PANEL, legacy.edition)
        assertEquals("Old", legacy.name)
    }

    @Test fun containerMetadataCarriesEditionAndAccount() {
        val conf = Settings("name=Box\ndistro=Ubuntu\nedition=standard\naccount=u1\n")
        val d = Device("c1", conf)
        assertEquals(Editions.STANDARD, d.edition)
        assertFalse(d.panel)
        assertEquals("u1", d.account)
        assertTrue(Device("c2", Settings("")).panel)
    }
}

class TermTest {
    private val replies = StringBuilder()

    @Test fun printsTextAndKeepsHistory() {
        val t = Term(20, 3) { replies.append(it) }
        t.feed("hello\r\nworld\r\nline3\r\nline4")
        assertEquals("line4", t.row(2).text())
        assertEquals("line3", t.row(1).text())
        assertEquals("world", t.row(0).text())
        assertTrue(t.history.isNotEmpty())
        assertEquals(1, t.history.size)
        assertEquals("hello", t.history.first().text())
    }

    @Test fun cursorMovementAndColours() {
        val t = Term(20, 4) { replies.append(it) }
        t.feed("\u001b[31mred\u001b[0m normal")
        assertEquals("red normal", t.row(0).text())
        assertEquals(1, t.row(0).fg[0])
        assertEquals(-1, t.row(0).fg[4])
        t.feed("\u001b[2;5Hpos")
        assertEquals("    pos", t.row(1).text())
        t.feed("\u001b[6n")
        assertEquals("\u001b[2;8R", replies.toString())
    }

    @Test fun resizeAndAlternateScreen() {
        val t = Term(10, 3)
        t.feed("0123456789\r\nabcdefghij\r\nklmnopqrst")
        t.resize(8, 2)
        assertEquals(8, t.cols); assertEquals(2, t.rows)
        t.feed("\u001b[?1049hALT")
        assertTrue(t.row(0).text().startsWith("ALT"))
        t.feed("\u001b[?1049l")
        assertTrue(t.row(0).text().startsWith("abcdefgh"))
    }

    @Test fun widthOfWideCharacters() {
        assertEquals(0, Term.width(0x0301))
        assertEquals(2, Term.width('中'.code))
        assertEquals(1, Term.width('a'.code))
    }
}
