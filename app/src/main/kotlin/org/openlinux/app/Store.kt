package org.openlinux.app

import android.content.Context
import openlinux.Account
import openlinux.AccountNames
import openlinux.Catalog
import openlinux.Device
import openlinux.Editions
import openlinux.Fleet
import openlinux.Settings
import java.io.File
import java.util.Locale

/**
 * Where everything lives. Every account has its own subtree, so accounts never share
 * containers, preferences, caches or /sdcard contents:
 *
 *   files/accounts.conf                    active account id
 *   files/app.conf                         global flags (first-run guide seen)
 *   files/accounts/<account>/account.conf  account name, edition, creation time
 *   files/accounts/<account>/app.conf      per-account preferences
 *   files/accounts/<account>/containers/<id>/container.conf + rootfs/ + tmp/
 *   cache/accounts/<account>/images/       downloaded or imported archives (*.part while downloading)
 *   externalFilesDir/accounts/<account>/shared/   shared folder, visible as /sdcard in containers
 *
 * Data from versions before accounts (files/containers, files/app.conf, cache/images) is
 * migrated once into a "default" account so existing containers keep working.
 */
class Store(private val ctx: Context) {
    val files: File = ctx.filesDir
    val accountsDir = File(files, "accounts")
    val nativeDir = File(ctx.applicationInfo.nativeLibraryDir)
    private val accountsFile = File(files, "accounts.conf")
    private val globalFile = File(files, "app.conf")

    /** Id of the account whose data is currently shown. */
    var accountId: String = "default"
        private set

    val proot = File(nativeDir, "libproot.so")
    val loader = File(nativeDir, "libproot-loader.so")

    init {
        ensureAccounts()
    }

    // ------------------------------------------------------------ accounts

    private fun validAccountId(id: String) = Fleet.valid(id) && id != "accounts"

    private fun accountDirOf(id: String) = File(accountsDir, id)

    private fun readAccountsConf(): Settings = Settings(if (accountsFile.isFile) runCatching { accountsFile.readText() }.getOrDefault("") else "")

    private fun writeAccountsConf(id: String) {
        val s = readAccountsConf()
        s[Settings.ACTIVE_ACCOUNT] = id
        accountsFile.parentFile?.mkdirs()
        accountsFile.writeText(s.toString())
    }

    fun listAccounts(): List<Account> = (accountsDir.listFiles() ?: emptyArray())
        .filter { it.isDirectory && validAccountId(it.name) && File(it, "account.conf").isFile }
        .mapNotNull { loadAccount(it.name) }
        .sortedWith(compareBy<Account> { it.created }.thenBy { it.id })

    fun loadAccount(id: String): Account? {
        if (!validAccountId(id)) return null
        val f = File(accountDirOf(id), "account.conf")
        if (!f.isFile) return null
        return Account.fromSettings(id, Settings(runCatching { f.readText() }.getOrDefault("")))
    }

    fun currentAccount(): Account = loadAccount(accountId) ?: Account(accountId, AccountNames.fallback(accountId))

    fun saveAccount(a: Account) {
        if (!validAccountId(a.id)) return
        val dir = accountDirOf(a.id).also { it.mkdirs() }
        File(dir, "account.conf").writeText(Account(a.id, AccountNames.clean(a.name).ifEmpty { AccountNames.fallback(a.id) }, Editions.of(a.edition), a.created).toSettings().toString())
    }

    /** Creates an empty account with its own directory tree; does not switch to it. */
    fun createAccount(name: String, edition: String): Account {
        accountsDir.mkdirs()
        var stamp = System.currentTimeMillis().toString(36)
        var id = "u$stamp"
        var n = 1
        while (accountDirOf(id).exists()) { id = "u$stamp-${n++}" }
        val acc = Account(id, AccountNames.clean(name).ifEmpty { AccountNames.fallback(id) }, Editions.of(edition), System.currentTimeMillis() / 1000L)
        accountDirOf(id).mkdirs()
        File(accountDirOf(id), "containers").mkdirs()
        saveAccount(acc)
        return acc
    }

    /** Switches the active account. Returns false for an unknown account. */
    fun setActiveAccount(id: String): Boolean {
        if (!validAccountId(id) || !File(accountDirOf(id), "account.conf").isFile) return false
        accountId = id
        writeAccountsConf(id)
        return true
    }

    /** Deletes an account and everything that belongs to it. The active account cannot be removed. */
    fun deleteAccount(id: String): Boolean {
        if (!validAccountId(id) || id == accountId) return false
        if (File(accountDirOf(id), "account.conf").isFile) {
            accountDirOf(id).deleteRecursively()
            File(ctx.cacheDir, "accounts/$id").deleteRecursively()
            File(externalRoot(), "accounts/$id").deleteRecursively()
            return true
        }
        return false
    }

    private fun ensureAccounts() {
        accountsDir.mkdirs()
        if (listAccounts().isEmpty()) {
            // First run after upgrading from a pre-account build: adopt old data into "default".
            val legacyContainers = File(files, "containers")
            val def = accountDirOf("default").also { it.mkdirs() }
            val legacyText = if (globalFile.isFile) runCatching { globalFile.readText() }.getOrDefault("") else ""
            val legacy = Settings(legacyText)
            val accountPrefs = Settings()
            val global = Settings()
            for (k in legacy.keys) {
                when (k) {
                    Settings.ONBOARDED, Settings.ACTIVE_ACCOUNT, Settings.WIFI_ONLY -> global[k] = legacy[k]
                    // Defaults are omitted by Settings; only copy values the user actually changed.
                    else -> accountPrefs[k] = legacy[k]
                }
            }
            if (legacy.has(Settings.ONBOARDED)) global[Settings.ONBOARDED] = "1"
            globalFile.writeText(global.toString())
            File(def, "app.conf").writeText(accountPrefs.toString())
            if (legacyContainers.isDirectory) moveDir(legacyContainers, File(def, "containers"))
            accountId = "default"
            writeAccountsConf("default")
            saveAccount(Account("default", defaultName(), Editions.PANEL, System.currentTimeMillis() / 1000L))
            val legacyCache = File(ctx.cacheDir, "images")
            if (legacyCache.isDirectory) moveDir(legacyCache, File(ctx.cacheDir, "accounts/default/images"))
            val ext = ctx.getExternalFilesDir(null)
            if (ext != null && ext.isDirectory) {
                val shared = File(ext, "accounts/default/shared").also { it.mkdirs() }
                for (f in ext.listFiles() ?: emptyArray()) {
                    if (f.name != "accounts") moveDir(f, File(shared, f.name))
                }
            }
        } else {
            // Drop a stale pointer from another install and fall back to the oldest account.
            val wanted = readAccountsConf()[Settings.ACTIVE_ACCOUNT]
            val accounts = listAccounts()
            val pick = accounts.firstOrNull { it.id == wanted } ?: accounts.first()
            accountId = pick.id
            writeAccountsConf(pick.id)
        }
    }

    private fun defaultName(): String = if (Locale.getDefault().language == "zh") "默认账户" else "Default account"

    private fun externalRoot(): File = ctx.getExternalFilesDir(null) ?: File(files, "shared")

    private fun moveDir(src: File, dst: File) {
        if (!src.exists()) return
        dst.parentFile?.mkdirs()
        if (dst.exists()) {
            // Merge rather than overwrite something that is already there.
            if (src.isDirectory && dst.isDirectory) {
                for (f in src.listFiles() ?: emptyArray()) moveDir(f, File(dst, f.name))
                runCatching { src.delete() }
            }
            return
        }
        if (runCatching { src.renameTo(dst) }.getOrDefault(false)) return
        runCatching {
            if (src.isDirectory) src.copyRecursively(dst, overwrite = false) else src.copyTo(dst, overwrite = false)
            src.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ per-account paths

    fun containerDir(id: String) = File(containersDir, id)
    fun rootfs(id: String) = File(containerDir(id), "rootfs")
    fun tmpDir(id: String) = File(containerDir(id), "tmp")
    fun shmDir(id: String) = File(tmpDir(id), "shm")
    fun l2sDir(id: String) = File(tmpDir(id), "l2s")
    fun confFile(id: String) = File(containerDir(id), "container.conf")
    fun desktopMarker(id: String) = File(rootfs(id), "root/.openlinux-desktop-ready")

    val containersDir: File get() = File(accountDirOf(accountId), "containers")
    val cacheDir: File get() = File(ctx.cacheDir, "accounts/$accountId/images")
    val sharedDir: File get() = File(externalRoot(), "accounts/$accountId/shared")

    private val appFile: File get() = File(accountDirOf(accountId), "app.conf")

    /** Preferences of the active account. */
    @Synchronized fun app(): Settings = Settings(if (appFile.exists()) runCatching { appFile.readText() }.getOrDefault("") else "")
    @Synchronized fun saveApp(s: Settings) {
        appFile.parentFile?.mkdirs()
        appFile.writeText(s.toString())
    }
    @Synchronized fun updateApp(block: (Settings) -> Unit) {
        val s = app()
        block(s)
        saveApp(s)
    }

    /** App-wide settings that do not belong to a single account (first-run guide, ...). */
    @Synchronized fun global(): Settings = Settings(if (globalFile.exists()) runCatching { globalFile.readText() }.getOrDefault("") else "")
    @Synchronized fun updateGlobal(block: (Settings) -> Unit) {
        val s = global()
        block(s)
        files.mkdirs()
        globalFile.writeText(s.toString())
    }

    // ------------------------------------------------------------ containers

    fun listIds(): List<String> = (containersDir.listFiles() ?: emptyArray())
        .filter { it.isDirectory && Fleet.valid(it.name) && File(it, "container.conf").isFile }
        .map { it.name }

    fun load(id: String): Device? {
        if (!Fleet.valid(id)) return null
        val f = confFile(id)
        if (!f.isFile) return null
        return Device(id, Settings(runCatching { f.readText() }.getOrDefault("")))
    }

    fun loadAll(): List<Device> = listIds().mapNotNull { load(it) }.sortedBy { it.conf.long(Settings.CREATED, 0L) }

    fun saveConf(d: Device) {
        containerDir(d.id).mkdirs()
        confFile(d.id).writeText(d.conf.toString())
    }

    /** Deletes a container folder. Guarded so only directories directly below containers/ can go. */
    fun delete(id: String): Boolean {
        if (!Fleet.valid(id)) return false
        val base = containersDir.canonicalFile
        val dir = containerDir(id).canonicalFile
        if (dir.parentFile != base) return false
        return dir.deleteRecursively()
    }

    /** Removes half-made container folders left behind by a killed app process. */
    fun cleanOrphans() {
        (containersDir.listFiles() ?: emptyArray()).forEach { f ->
            if (f.isDirectory && Fleet.valid(f.name) && !File(f, "container.conf").isFile) f.deleteRecursively()
        }
    }

    fun du(dir: File): Long {
        if (!dir.exists()) return 0
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val f = stack.removeLast()
            if (f.isLink()) continue
            if (f.isDirectory) {
                val kids = f.listFiles()
                if (kids != null) for (k in kids) stack.addLast(k)
            } else if (f.isFile) total += f.length()
        }
        return total
    }

    fun cacheBytes(): Long = (cacheDir.listFiles() ?: emptyArray()).filter { it.isFile }.sumOf { it.length() }

    /** Cached bytes of any account (used by the account page to show per-account usage). */
    fun cacheBytesOf(id: String): Long = (File(ctx.cacheDir, "accounts/$id/images").listFiles() ?: emptyArray()).filter { it.isFile }.sumOf { it.length() }

    fun containerCountOf(id: String): Int = (File(accountDirOf(id), "containers").listFiles() ?: emptyArray())
        .count { it.isDirectory && Fleet.valid(it.name) && File(it, "container.conf").isFile }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    /** Fills in the fields of a new container's metadata. */
    fun newConf(
        id: String, name: String, offerId: String, distro: String, release: String, family: String, shell: String, source: String,
        edition: String = Editions.PANEL, account: String = accountId,
    ): Settings {
        val s = Settings()
        s[Settings.NAME] = name
        s[Settings.IMAGE] = offerId
        s[Settings.DISTRO] = distro
        s[Settings.RELEASE] = release
        s[Settings.FAMILY] = family
        s[Settings.SHELL] = shell
        s[Settings.SOURCE] = source
        s[Settings.ARCH] = "arm64"
        s[Settings.EDITION] = Editions.of(edition)
        s[Settings.ACCOUNT] = account
        s[Settings.CREATED] = (System.currentTimeMillis() / 1000L).toString()
        s[Settings.DISK] = "0"
        return s
    }

    /** Reads family/shell from an unpacked rootfs. Handles usrmerge (`/bin` may be a symlink into `/usr/bin`). */
    fun inspectRootfs(id: String) {
        val root = rootfs(id)
        fun has(guest: String): Boolean = File(root, guest.removePrefix("/")).exists()
        val sets = setOf("/etc/alpine-release", "/etc/apk", "/etc/arch-release", "/etc/pacman.conf", "/etc/os-release", "/usr/bin/apt-get")
        val present = sets.filter { has(it) }.toSet()
        val release = runCatching { File(root, "etc/os-release").readText() }.getOrDefault("")
        val family = Catalog.familyFromRoot(present, release)
        val shell = Catalog.shellFor(family, has("/bin/bash") || has("/usr/bin/bash"), has("/bin/ash") || has("/bin/busybox"))
        val d = load(id) ?: return
        d.conf[Settings.FAMILY] = family
        d.conf[Settings.SHELL] = shell
        saveConf(d)
    }
}

/** True for symbolic links; never throws. */
internal fun File.isLink(): Boolean = try { java.nio.file.Files.isSymbolicLink(toPath()) } catch (_: Throwable) { false }
