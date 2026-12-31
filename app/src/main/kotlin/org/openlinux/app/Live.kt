package org.openlinux.app

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import openlinux.Account
import openlinux.AccountNames
import openlinux.Build
import openlinux.Catalog
import openlinux.Device
import openlinux.Editions
import openlinux.Fleet
import openlinux.ImageOffer
import openlinux.Launch
import openlinux.Meter
import openlinux.Settings
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * The application's single source of truth: installed containers, running jobs, live
 * terminal sessions, desktop sessions and preferences. It lives in the Application
 * process, so rotating the phone or going to another page keeps every Linux process
 * (and the terminal scroll-back) alive.
 */
class Live private constructor(val app: Application) {
    val store = Store(app)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Accounts stored on the phone, and the one whose data is shown right now. */
    val accounts = mutableStateListOf<Account>()
    var account by mutableStateOf(store.currentAccount())
        private set

    /** Installed containers of the active account, oldest first. Compose observes this list. */
    val containers = mutableStateListOf<Device>()
    val jobs = mutableStateListOf<Job>()

    /** Containers with at least one live Linux process (shell, desktop setup or desktop). */
    val running = mutableStateMapOf<String, Boolean>()

    private val sessions = mutableMapOf<String, Session>()
    private val desktops = mutableMapOf<String, DesktopRuntime>()
    private var jobSerial = 0

    init {
        refreshAccounts()
        refresh()
        scope.launch(Dispatchers.IO) {
            runCatching { store.cleanOrphans() }
        }
    }

    fun refresh() {
        val fresh = store.loadAll()
        containers.clear()
        containers.addAll(fresh)
    }

    // ------------------------------------------------------------ accounts

    fun refreshAccounts() {
        val fresh = store.listAccounts()
        accounts.clear()
        accounts.addAll(fresh)
        account = store.currentAccount()
    }

    fun newAccount(name: String, edition: String): Account? {
        if (jobs.any { it.running }) return null
        val acc = store.createAccount(name, edition)
        refreshAccounts()
        return acc
    }

    fun updateAccount(a: Account) {
        val clean = AccountNames.clean(a.name).ifEmpty { account.name }
        store.saveAccount(a.copy(name = clean, edition = Editions.of(a.edition)))
        refreshAccounts()
    }

    fun deleteAccount(id: String): Boolean {
        if (id == account.id || jobs.any { it.running }) return false
        val ok = store.deleteAccount(id)
        if (ok) refreshAccounts()
        return ok
    }

    /** Switches the active account and its whole data set (containers, cache, preferences). */
    fun switchAccount(id: String): Boolean {
        if (id == account.id) return true
        if (jobs.any { it.running }) return false
        stopAll()
        resetRuntimes()
        jobs.clear()
        if (!store.setActiveAccount(id)) return false
        refreshAccounts()
        refresh()
        return true
    }

    /** Forgets every in-memory session/desktop of the previous account so container ids cannot collide. */
    private fun resetRuntimes() {
        sessions.clear()
        synchronized(desktops) { desktops.clear() }
        running.clear()
        RunningService.sync(app)
    }

    fun device(id: String): Device? = containers.firstOrNull { it.id == id } ?: store.load(id)

    fun runningCount(): Int = running.size

    // ------------------------------------------------------------ shell sessions

    @Synchronized
    fun terminalSession(id: String): Session? = sessions[id]?.takeIf { it.alive }

    /** Returns the live login shell for [id], starting one when needed. Never returns a dead session. */
    @Synchronized
    fun ensureTerminal(id: String): Session {
        val d = device(id) ?: throw IOException("Container $id does not exist")
        sessions[id]?.let { if (it.alive) return it }
        sessions.remove(id)?.close()
        prepareRootfs(id, d)
        val s = Session(
            Launch.loginArgs(store.proot.path, store.rootfs(id).path, binds(id), d.shell),
            runtimeEnv(id), 80, 24,
        )
        val dead: () -> Unit = { main.post { syncRunning(id) } }
        s.onDeath = dead
        sessions[id] = s
        syncRunning(id)
        return s
    }

    fun stopTerminal(id: String) {
        sessions.remove(id)?.close()
        syncRunning(id)
    }

    /** Stops every Linux process of a container (terminal shell, desktop session, desktop install). */
    fun stopContainer(id: String) {
        sessions.remove(id)?.close()
        stopDesktopInternal(id)
        syncRunning(id)
    }

    /** Changes the display name of an installed container (container.conf `name`). */
    fun renameContainer(id: String, newName: String): Boolean {
        val clean = newName.trim().take(40)
        if (clean.isEmpty()) return false
        val d = device(id) ?: return false
        if (d.name == clean) return true
        d.conf[Settings.NAME] = clean
        store.saveConf(d)
        val i = containers.indexOfFirst { it.id == id }
        if (i >= 0) containers[i] = d
        return true
    }

    /** Stops every process of a container and deletes its folder. */
    fun deleteContainer(id: String): Boolean {
        stopContainer(id)
        val ok = store.delete(id)
        refresh()
        return ok
    }

    /** Stops all running containers. Used by the notification action and the settings page. */
    fun stopAll() {
        for (id in running.keys.toList()) stopContainer(id)
    }

    fun syncRunning(id: String) {
        val rt = desktops[id]
        val rtBusy = rt != null && (rt.phase == DesktopPhase.INSTALLING || rt.phase == DesktopPhase.STARTING || rt.phase == DesktopPhase.RUNNING)
        val on = (sessions[id]?.alive == true) || rtBusy
        if (on) running[id] = true else running.remove(id)
        RunningService.sync(app)
    }

    // ------------------------------------------------------------ PRoot environment

    private fun runtimeEnv(id: String): Map<String, String> {
        val tmp = store.tmpDir(id)
        val l2s = store.l2sDir(id)
        tmp.mkdirs(); l2s.mkdirs()
        return Launch.runtimeEnv(store.loader.path, tmp.path, l2s.path).associate {
            it.substringBefore('=') to it.substringAfter('=', "")
        }
    }

    /** Android paths handed to the guest. All of them exist before PRoot is started. */
    private fun binds(id: String): List<String> {
        val shm = store.shmDir(id).also { it.mkdirs() }
        val shared = store.sharedDir.also { it.mkdirs() }
        store.rootfs(id).resolve("sdcard").mkdirs()
        return listOf("/dev", "/proc", "/sys", "${shm.path}:/dev/shm", "${shared.path}:/sdcard")
    }

    /** Writes the few files that must follow the phone: DNS servers, hosts, hostname. */
    private fun prepareRootfs(id: String, d: Device) {
        val root = store.rootfs(id)
        if (!root.isDirectory) throw IOException("The root filesystem of ${d.name} is missing")
        store.tmpDir(id).mkdirs(); store.shmDir(id).mkdirs(); store.l2sDir(id).mkdirs()
        File(root, "sdcard").mkdirs()
        File(root, "tmp").mkdirs()

        val servers = dnsServers().distinct()
        writeGuest(root, "etc/resolv.conf", (servers + listOf("1.1.1.1", "8.8.8.8")).distinct().joinToString("") { "nameserver $it\n" } + "options timeout:2 attempts:2\n")
        writeGuest(root, "etc/hostname", "openlinux\n")
        writeGuest(root, "etc/hosts", "127.0.0.1 localhost openlinux\n::1 localhost ip6-localhost ip6-loopback\n")
    }

    private fun writeGuest(root: File, guest: String, text: String) {
        val target = File(root, guest)
        if (target.isDirectory) return
        if (target.isLink() || target.exists()) {
            // resolv.conf can be a symlink to a stub resolver that does not exist here; replace it with a real file.
            if (!target.delete() && target.exists()) return
        }
        target.parentFile?.mkdirs()
        runCatching { target.writeText(text) }
    }

    private fun dnsServers(): List<String> {
        val out = ArrayList<String>()
        try {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            val network = cm?.activeNetwork
            val lp = if (network != null) cm.getLinkProperties(network) else null
            lp?.dnsServers?.forEach { addr ->
                val h = addr.hostAddress?.substringBefore('%')
                if (!h.isNullOrBlank()) out.add(h)
            }
        } catch (_: Throwable) {}
        return out
    }

    // ------------------------------------------------------------ creating containers

    private fun allocateId(): String = Fleet.fresh(store.listIds() + jobs.mapNotNull { if (it.running) it.containerId else null })

    private fun offerName(offer: ImageOffer): String = "${offer.distro} ${offer.release.substringBefore(' ')}"

    fun suggestedName(source: Source, offer: ImageOffer? = null): String {
        val base = when (source) {
            is Source.Offer -> offer?.let { offerName(it) } ?: "Linux"
            is Source.Url -> Fleet.safeFileName(source.url).substringBefore(".tar").ifBlank { "Linux" }
            is Source.Local -> source.fileName.substringBefore(".tar").substringBefore(".tgz").ifBlank { "Linux" }
        }
        return Fleet.uniqueName(base.take(32), containers.map { it.name } + jobs.filter { it.running }.map { it.title })
    }

    fun createFromOffer(offer: ImageOffer, name: String, edition: String = Editions.PANEL): Job =
        startJob(name.trim().ifEmpty { offerName(offer) }, Source.Offer(offer.id), offer, edition)

    fun createFromUrl(url: String, name: String, edition: String = Editions.PANEL): Job {
        val clean = url.trim()
        return startJob(name.trim().ifEmpty { Fleet.uniqueName("Linux", containers.map { it.name }) }, Source.Url(clean), null, edition)
    }

    fun createFromLocal(uri: Uri, fileName: String, size: Long, name: String, edition: String = Editions.PANEL): Job {
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val base = fileName.substringBefore(".tar").substringBefore(".tgz").ifBlank { "Linux" }
        return startJob(name.trim().ifEmpty { Fleet.uniqueName(base.take(32), containers.map { it.name }) }, Source.Local(uri.toString(), fileName, size), null, edition)
    }

    private fun startJob(name: String, source: Source, offer: ImageOffer?, edition: String): Job {
        val id = allocateId()
        val job = Job(++jobSerial, name, source, offer, id, Editions.of(edition), store.accountId)
        job.totalBytes = when (source) {
            is Source.Offer -> offer?.downloadBytes ?: 0L
            is Source.Local -> source.size
            is Source.Url -> 0L
        }
        jobs.add(job)
        scope.launch { runJob(job) }
        return job
    }

    fun retry(job: Job): Job? {
        if (job.running) return null
        val old = job.source
        val fresh = Job(++jobSerial, job.title, old, job.offer, allocateId(), job.edition, job.account)
        fresh.totalBytes = job.totalBytes
        jobs.add(fresh)
        scope.launch { runJob(fresh) }
        return fresh
    }

    fun removeJob(job: Job) {
        if (!job.running) jobs.remove(job)
    }

    private fun archiveFor(job: Job): File = store.cacheDir.also { it.mkdirs() }

    /** How many finished jobs remain; the home page keeps them until dismissed. */
    fun finishedJobs(): List<Job> = jobs.filter { !it.running }

    private suspend fun runJob(job: Job) {
        val id = job.containerId
        val dir = store.containerDir(id)
        job.state = JobState.RUNNING
        job.step = 0
        job.whole = 0.02f
        job.detail = ""
        try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                store.tmpDir(id).mkdirs()
            }
            if (job.stopRequested) throw CancelledException()

            // ---- step 1: get the archive (download, or copy the file the user picked)
            job.step = 1
            job.part = 0f
            job.whole = 0.05f
            job.detail = ""
            val archive: File = when (val src = job.source) {
                is Source.Offer -> {
                    val offer = Catalog.find(src.offerId) ?: throw IOException("Unknown image ${src.offerId}")
                    val ext = if (offer.url.endsWith(".xz", true)) "tar.xz" else "tar.gz"
                    val target = File(archiveFor(job), "${offer.id}.$ext")
                    fetchArchive(job, offer.url, target)
                }
                is Source.Url -> {
                    val key = "url-" + Integer.toHexString(src.url.hashCode()) + "-" + Fleet.safeFileName(src.url)
                    val target = File(archiveFor(job), key)
                    fetchArchive(job, src.url, target)
                }
                is Source.Local -> {
                    val target = File(archiveFor(job), "local-${System.currentTimeMillis()}-${Fleet.safeFileName(src.fileName, "import.tar.gz")}")
                    withContext(Dispatchers.IO) {
                        Rootfs.copyUri(app, Uri.parse(src.uri), target, { job.stopRequested }, { done, total, speed ->
                            val totalEff = if (total > 0) total else src.size
                            val frac = if (total > 0) (done.toDouble() / total).coerceIn(0.0, 1.0) else 0.0
                            main.post {
                                if (job.state == JobState.RUNNING && job.step == 1) {
                                    job.doneBytes = done; job.totalBytes = totalEff; job.speed = speed
                                    job.part = frac.toFloat(); job.whole = (0.05 + 0.60 * frac).toFloat()
                                    job.detail = if (total > 0) "${Meter.size(done)} / ${Meter.size(total)}" else Meter.size(done)
                                    job.left = if (speed > 0 && total > done) (total - done) / speed else null
                                }
                            }
                        })
                    }
                    target
                }
            }
            if (job.stopRequested) throw CancelledException()

            // ---- step 2: unpack into the container's rootfs and lay our helpers over it
            job.step = 2
            job.part = 0f
            job.whole = 0.65f
            job.detail = ""
            job.speed = 0L
            job.left = null
            val rootfs = store.rootfs(id)
            withContext(Dispatchers.IO) {
                FileInputStream(archive).use { input ->
                    Rootfs.extract(input, archive.name, rootfs, overlay = false, cancelled = { job.stopRequested }) { count ->
                        if (count % 200 == 0) main.post {
                            if (job.state == JobState.RUNNING) {
                                job.whole = (0.65 + 0.27 * minOf(1.0, count / 40000.0)).toFloat()
                                job.detail = "$count"
                            }
                        }
                    }
                }
                app.assets.open("overlay.pack").use { input ->
                    Rootfs.extract(input, "overlay.pack", rootfs, overlay = true, cancelled = { job.stopRequested })
                }
                File(rootfs, "sdcard").mkdirs()
                File(rootfs, "tmp").mkdirs()
            }
            if (job.stopRequested) throw CancelledException()

            // ---- step 3: detect the distribution's package manager and shell, write metadata
            job.step = 3
            job.part = 0.5f
            job.whole = 0.94f
            withContext(Dispatchers.IO) {
                val offer = job.offer
                val fallbackFamily = offer?.family ?: Catalog.familyFromName(archive.name)
                val distroGuess = offer?.distro ?: guessDistro(archive.name)
                val releaseGuess = offer?.release ?: "ARM64 rootfs"
                val sourceLabel = when (val s = job.source) {
                    is Source.Offer -> offer?.url ?: ""
                    is Source.Url -> s.url
                    is Source.Local -> "file:${s.fileName}"
                }
                val conf = store.newConf(
                    id, job.title, offer?.id ?: "custom", distroGuess, releaseGuess, fallbackFamily,
                    if (fallbackFamily == "apk") "/bin/ash" else "/bin/bash", sourceLabel,
                    edition = job.edition, account = job.account,
                )
                store.saveConf(Device(id, conf))
                store.inspectRootfs(id)
                val disk = store.du(rootfs)
                val saved = store.load(id)
                if (saved != null) {
                    saved.conf[Settings.DISK] = disk.toString()
                    store.saveConf(saved)
                }
                job.detail = Meter.size(disk)
                // Keep the archive only if asked; a failed or stopped job never reaches this line.
                if (!store.app().on(Settings.KEEP_ARCHIVE)) runCatching { archive.delete() }
            }

            job.whole = 1f
            job.part = 1f
            job.detail = ""
            job.state = JobState.DONE
            refresh()
        } catch (e: CancelledException) {
            job.error = null
            job.speed = 0L
            job.state = JobState.STOPPED
            withContext(Dispatchers.IO) { store.delete(id) }
        } catch (e: Exception) {
            Log.w("openlinux", "job ${job.number} failed", e)
            job.error = friendly(e)
            job.speed = 0L
            job.state = JobState.FAILED
            withContext(Dispatchers.IO) { store.delete(id) }
        }
    }

    // ------------------------------------------------------------ downloads (Wi-Fi only)

    /**
     * Returns a usable archive for [url] at [target]: reuses a verified cache file, or downloads
     * it over Wi-Fi only. If the finished download fails archive validation it is deleted and
     * fetched once more from the beginning. A network error mid-way keeps the `.part` file so the
     * next attempt can resume. A switch from Wi-Fi to mobile data stops the transfer immediately.
     */
    private suspend fun fetchArchive(job: Job, url: String, target: File): File {
        val cached = withContext(Dispatchers.IO) {
            if (target.isFile && target.length() > 0) {
                if (cacheHealthy(target)) true else { cleanupArchive(target); false }
            } else false
        }
        if (cached) {
            job.doneBytes = target.length(); job.totalBytes = target.length(); job.whole = 0.65f; job.part = 1f
            return target
        }
        if (!downloadsAllowed()) throw IOException(dataBlockedMessage())
        var lastVerifyError: String? = null
        for (attempt in 0..1) {
            val gate = dataGate()
            download(job, url, target, gate)
            val valid = withContext(Dispatchers.IO) {
                val good = verifyArchive(target)
                if (!good) cleanupArchive(target)
                good
            }
            if (valid) return target
            lastVerifyError = if (java.util.Locale.getDefault().language == "zh")
                "下载完成的压缩包校验失败（文件损坏或不完整），请重试。"
            else
                "The downloaded archive failed validation (damaged or incomplete). Please try again."
            // A corrupt finished file was removed together with its .part, so the second attempt starts clean.
            if (!downloadsAllowed()) throw IOException(dataBlockedMessage())
        }
        throw IOException(lastVerifyError ?: "Archive validation failed")
    }

    private fun cleanupArchive(target: File) {
        runCatching { target.delete() }
        runCatching { File(target.path + ".part").delete() }
        runCatching { File(target.path + ".verified").delete() }
    }

    /** True when the cache file is intact. Full archive validation is remembered per size/mtime. */
    private fun cacheHealthy(target: File): Boolean {
        val stamp = "${target.length()}:${target.lastModified()}"
        val marker = File(target.path + ".verified")
        if (marker.isFile && runCatching { marker.readText().trim() }.getOrNull() == stamp) return true
        return verifyArchive(target)
    }

    private fun verifyArchive(target: File): Boolean {
        if (!target.isFile || target.length() == 0L) return false
        val ok = runCatching { Rootfs.verifyArchive(target, target.name) }.getOrDefault(false)
        if (!ok) return false
        runCatching { File(target.path + ".verified").writeText("${target.length()}:${target.lastModified()}") }
        return true
    }

    /** Checks the Wi-Fi-only rule at most twice a second while a transfer is running. */
    private fun dataGate(): () -> String? {
        var last = 0L
        var reason: String? = null
        return {
            val now = SystemClock.elapsedRealtime()
            if (last == 0L || now - last >= 400L) {
                last = now
                reason = if (onWifi()) null else dataBlockedMessage()
            }
            reason
        }
    }

    private suspend fun download(job: Job, url: String, target: File, gate: () -> String?) {
        withContext(Dispatchers.IO) {
            Rootfs.download(url, target, { job.stopRequested }, { done, total, speed ->
                val totalEff = if (total > 0) total else 0L
                val frac = if (total > 0) (done.toDouble() / total).coerceIn(0.0, 1.0) else 0.0
                main.post {
                    if (job.state == JobState.RUNNING && job.step == 1) {
                        job.doneBytes = done; job.totalBytes = totalEff; job.speed = speed
                        job.part = frac.toFloat()
                        job.whole = (0.05 + 0.60 * frac).toFloat()
                        job.detail = if (total > 0) "${Meter.size(done)} / ${Meter.size(total)}" else Meter.size(done)
                        job.left = if (speed > 0 && total > done) (total - done) / speed else null
                    }
                }
            }, gate)
        }
    }

    private fun guessDistro(name: String): String {
        val n = name.lowercase()
        return when {
            "alpine" in n -> "Alpine Linux"
            "arch" in n -> "Arch Linux ARM"
            "debian" in n -> "Debian"
            "ubuntu" in n -> "Ubuntu"
            "kali" in n -> "Kali Linux"
            "fedora" in n -> "Fedora"
            else -> "Linux"
        }
    }

    private fun friendly(e: Throwable): String {
        val m = e.message?.trim().orEmpty()
        return when {
            e is java.net.UnknownHostException -> "Cannot resolve host ${e.message.orEmpty()}"
            m.isNotEmpty() -> m
            else -> e.javaClass.simpleName
        }
    }

    // ------------------------------------------------------------ desktop sessions

    /** The desktop state of a container, created on first use. */
    fun desktop(id: String): DesktopRuntime = synchronized(desktops) {
        desktops.getOrPut(id) {
            val rt = DesktopRuntime(id)
            val marker = store.desktopMarker(id)
            if (!marker.isFile) {
                // The user may have installed x11vnc themselves; treat that as ready too.
                val r = store.rootfs(id)
                if (File(r, "usr/bin/x11vnc").isFile || File(r, "bin/x11vnc").isFile) {
                    marker.parentFile?.mkdirs()
                    runCatching { marker.writeText("1\n") }
                }
            }
            rt.ready = marker.isFile
            rt.phase = if (rt.ready) DesktopPhase.IDLE else DesktopPhase.IDLE
            rt
        }
    }

    /** Called once when the desktop page is shown: start a ready desktop, otherwise leave the install button. */
    fun onDesktopPageOpened(id: String) {
        val d = device(id) ?: return
        if (!d.panel) return
        val rt = desktop(id)
        if (!store.desktopMarker(id).isFile && rt.phase == DesktopPhase.IDLE) {
            val r = store.rootfs(id)
            if (File(r, "usr/bin/x11vnc").isFile || File(r, "bin/x11vnc").isFile) {
                store.desktopMarker(id).parentFile?.mkdirs(); runCatching { store.desktopMarker(id).writeText("1\n") }
            }
        }
        rt.ready = store.desktopMarker(id).isFile
        if (rt.ready && (rt.phase == DesktopPhase.IDLE || rt.phase == DesktopPhase.STOPPED)) startDesktop(id)
    }

    /** True when the APK ships the offline desktop packages (desktop-apt.pack). */
    private val hasDesktopPayload: Boolean by lazy {
        runCatching { app.assets.open("desktop-apt.pack").use { true } }.getOrDefault(false)
    }

    enum class NetState { WIFI, MOBILE, OTHER, NONE }

    /**
     * Classifies the active connection for the Wi-Fi-only rule:
     *  - WIFI:   Wi-Fi (including a phone hotspot, which Android may mark as metered) or Ethernet,
     *            with internet access.
     *  - MOBILE: cellular data.
     *  - OTHER:  anything else (VPN without a Wi-Fi transport, local-only networks, ...).
     *  - NONE:   no usable network.
     */
    fun networkState(): NetState = try {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = if (network != null) cm.getNetworkCapabilities(network) else null
        when {
            caps == null -> NetState.NONE
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetState.NONE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetState.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetState.MOBILE
            else -> NetState.OTHER
        }
    } catch (_: Throwable) { NetState.NONE }

    /** True on Wi-Fi/Ethernet (the only connection type downloads are allowed on). */
    fun onWifi(): Boolean = networkState() == NetState.WIFI

    /** True when the active Wi-Fi is marked metered by Android (e.g. a phone hotspot). Still Wi-Fi. */
    fun wifiMetered(): Boolean = try {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = if (network != null) cm.getNetworkCapabilities(network) else null
        caps != null &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } catch (_: Throwable) { false }

    /** Kept for older screens: true when the connection is not Wi-Fi. */
    fun isMetered(): Boolean = networkState() != NetState.WIFI

    /**
     * Resource archives and online desktop packages may only be downloaded over Wi-Fi.
     * Mobile data is never allowed — there is no setting that bypasses this rule.
     */
    fun downloadsAllowed(): Boolean = onWifi()

    /** Message shown when a download is refused or stopped by the Wi-Fi-only rule. */
    fun dataBlockedMessage(): String {
        val zh = java.util.Locale.getDefault().language == "zh"
        return when (networkState()) {
            NetState.MOBILE -> if (zh)
                "当前正在使用移动数据，已禁止下载（仅允许 Wi-Fi 下载）。请连接 Wi-Fi 后重试。"
            else
                "Mobile data is active, so downloads are blocked (Wi-Fi only). Connect to Wi-Fi and try again."
            NetState.NONE -> if (zh)
                "当前没有可用的 Wi-Fi 网络，已暂停下载。请连接 Wi-Fi 后重试。"
            else
                "No usable Wi-Fi network is available, so the download is paused. Connect to Wi-Fi and try again."
            else -> if (zh)
                "当前网络不是 Wi-Fi，已禁止下载。请连接 Wi-Fi 后重试。"
            else
                "The active connection is not Wi-Fi, so downloads are blocked. Connect to Wi-Fi and try again."
        }
    }

    /** True if this container's desktop can be installed from the bundled packages (no network needed). */
    fun desktopBundledAvailable(d: Device): Boolean = hasDesktopPayload && Launch.canUseBundledDesktop(d.family, d.distro, d.release)

    /** Installs Xvfb, x11vnc, JWM/Openbox (with taskbar), xterm inside the container, then starts the desktop. */
    fun startDesktopSetup(id: String) {
        val rt = desktop(id)
        if (rt.phase == DesktopPhase.INSTALLING || rt.phase == DesktopPhase.STARTING || rt.phase == DesktopPhase.RUNNING) return
        val d = device(id) ?: return
        if (!d.panel) {
            rt.ready = false
            rt.phase = DesktopPhase.FAILED
            rt.error = "普通版（仅终端）不含桌面面板，请新建容器时选择面板版。"
            return
        }
        val bundled = desktopBundledAvailable(d)
        val onlineCmd = Launch.desktopInstallCommand(d.family)
        if (!bundled && onlineCmd == null) {
            rt.phase = DesktopPhase.FAILED
            rt.error = "No desktop packages are known for ${d.family}"
            return
        }
        if (!bundled && !downloadsAllowed()) {
            rt.ready = false
            rt.phase = DesktopPhase.FAILED
            rt.error = dataBlockedMessage()
            return
        }
        rt.phase = DesktopPhase.INSTALLING
        rt.ready = false
        rt.error = null
        rt.clearLog()
        if (bundled) rt.appendLog("Installing the bundled desktop packages (offline, no network needed)…\n", main)
        else rt.appendLog("Installing desktop components with ${d.family}…\n", main)
        syncRunning(id)
        scope.launch {
            var session: Session? = null
            try {
                withContext(Dispatchers.IO) {
                    prepareRootfs(id, d)
                    if (bundled) unpackDesktopPayload(id, rt)
                }
                var ok = false
                if (bundled) {
                    val s = setupSession(rt, id, d, Launch.desktopBundledCommand())
                    session = s
                    withContext(Dispatchers.IO) { s.await() }
                    if (rt.setupSession === s) rt.setupSession = null
                    ok = store.desktopMarker(id).isFile
                    if (!ok) {
                        rt.appendLog("\nThe bundled packages did not work on this rootfs.\n", main)
                        if (!downloadsAllowed()) {
                            rt.phase = DesktopPhase.FAILED
                            rt.error = dataBlockedMessage()
                            syncRunning(id)
                            return@launch
                        }
                        rt.appendLog("Falling back to the ${d.family} package manager (needs internet, Wi-Fi only)…\n", main)
                    }
                }
                if (!ok) {
                    val cmd = onlineCmd ?: throw IOException("No desktop packages are known for ${d.family}")
                    if (!downloadsAllowed()) throw IOException(dataBlockedMessage())
                    val s = setupSession(rt, id, d, cmd)
                    session = s
                    awaitOnlineSetup(rt, id, s)
                    if (rt.setupSession === s) rt.setupSession = null
                    ok = store.desktopMarker(id).isFile
                }
                if (ok) {
                    rt.ready = true
                    rt.phase = DesktopPhase.IDLE
                    startDesktop(id)
                } else {
                    if (rt.phase == DesktopPhase.INSTALLING) {
                        rt.phase = DesktopPhase.FAILED
                        rt.error = "The desktop components were not installed. See the log below."
                    }
                    syncRunning(id)
                }
            } catch (e: Exception) {
                runCatching { session?.close() }
                if (rt.setupSession === session) rt.setupSession = null
                if (rt.phase == DesktopPhase.INSTALLING) {
                    rt.phase = DesktopPhase.FAILED
                    rt.error = friendly(e)
                }
                syncRunning(id)
            }
        }
    }

    /**
     * Waits for an online package-manager install while enforcing the Wi-Fi-only rule:
     * if the phone drops Wi-Fi or switches to mobile data, the install shell is closed at once.
     */
    private suspend fun awaitOnlineSetup(rt: DesktopRuntime, id: String, s: Session) {
        var blocked = false
        val watcher = scope.launch {
            while (isActive && rt.setupSession === s) {
                if (!downloadsAllowed()) {
                    blocked = true
                    runCatching { s.close() }
                    break
                }
                delay(300)
            }
        }
        try {
            withContext(Dispatchers.IO) { s.await() }
        } finally {
            watcher.cancel()
        }
        if (blocked) throw IOException(dataBlockedMessage())
    }

    private fun setupSession(rt: DesktopRuntime, id: String, d: Device, cmd: String): Session {
        val s = Session(
            Launch.commandArgs(store.proot.path, store.rootfs(id).path, binds(id), d.shell, cmd),
            runtimeEnv(id), 120, 40, onOutput = { rt.appendLog(it, main) },
        )
        rt.setupSession = s
        return s
    }

    /** Unpacks the bundled .debs into the container rootfs (once). */
    private fun unpackDesktopPayload(id: String, rt: DesktopRuntime) {
        val root = store.rootfs(id)
        val dir = File(root, Launch.BUNDLED_DESKTOP_DIR.removePrefix("/"))
        if (File(dir, "manifest.txt").isFile) return
        rt.appendLog("Unpacking desktop packages into the container…\n", main)
        // The pack's entries start with `openlinux-desktop/`, so unpack it under the
        // container's /opt to get /opt/openlinux-desktop/*.deb as the install script expects.
        val opt = File(root, "opt")
        opt.mkdirs()
        app.assets.open("desktop-apt.pack").use { input ->
            Rootfs.extract(input, "desktop-apt.pack", opt, overlay = true, cancelled = { false })
        }
        // Clean up the misplaced directory left by versions before 1.3.3.
        File(root, "openlinux-desktop").deleteRecursively()
    }

    /** Starts Xvfb + x11vnc + a window manager and connects the built-in VNC viewer. */
    fun startDesktop(id: String) {
        val rt = desktop(id)
        if (rt.phase == DesktopPhase.INSTALLING || rt.phase == DesktopPhase.STARTING || rt.phase == DesktopPhase.RUNNING) return
        if (!store.desktopMarker(id).isFile) {
            rt.ready = false; rt.phase = DesktopPhase.IDLE; return
        }
        val d = device(id) ?: return
        if (!d.panel) {
            rt.ready = false; rt.phase = DesktopPhase.IDLE; return
        }
        // One desktop at a time: the VNC bridge listens on a single loopback port.
        for ((otherId, other) in synchronized(desktops) { desktops.toMap() }) {
            if (otherId != id && (other.phase == DesktopPhase.RUNNING || other.phase == DesktopPhase.STARTING)) stopDesktopInternal(otherId)
        }
        rt.phase = DesktopPhase.STARTING
        rt.ready = true
        rt.error = null
        rt.clearLog()
        syncRunning(id)
        scope.launch {
            var s: Session? = null
            try {
                withContext(Dispatchers.IO) { prepareRootfs(id, d) }
                val prefs = store.app()
                val w = prefs.number(Settings.VNC_WIDTH, 1280).coerceIn(640, 2560)
                val h = prefs.number(Settings.VNC_HEIGHT, 800).coerceIn(480, 1600)
                val started = Session(
                    Launch.commandArgs(store.proot.path, store.rootfs(id).path, binds(id), d.shell, Launch.desktopCommand(w, h), display = Launch.DESKTOP_DISPLAY),
                    runtimeEnv(id), 120, 40, onOutput = { rt.appendLog(it, main) },
                )
                s = started
                rt.session = started
                val sessionRef = started
                started.onDeath = {
                    main.post {
                        if (rt.session === sessionRef && rt.phase == DesktopPhase.RUNNING) {
                            val c = rt.client
                            rt.client = null
                            c?.close()
                            rt.session = null
                            rt.phase = DesktopPhase.FAILED
                            rt.error = "The desktop session ended."
                            syncRunning(id)
                        }
                    }
                }
                val client = withContext(Dispatchers.IO) { connectDesktop(started, w, h) }
                if (rt.phase != DesktopPhase.STARTING || rt.session !== started) {
                    client.close(); started.close(); return@launch
                }
                rt.client = client
                client.onClosed = { why ->
                    main.post {
                        if (rt.client === client && rt.phase == DesktopPhase.RUNNING) {
                            rt.client = null
                            rt.phase = DesktopPhase.FAILED
                            rt.error = why ?: "The desktop connection closed."
                            rt.session?.close(); rt.session = null
                            syncRunning(id)
                        }
                    }
                }
                rt.phase = DesktopPhase.RUNNING
                syncRunning(id)
            } catch (e: Exception) {
                runCatching { s?.close() }
                if (rt.phase == DesktopPhase.STARTING) {
                    rt.session = null
                    rt.phase = DesktopPhase.FAILED
                    rt.error = friendly(e)
                }
                syncRunning(id)
            }
        }
    }

    /** Blocking: waits for x11vnc on 127.0.0.1:5901 and returns a connected client, or throws. */
    private fun connectDesktop(session: Session, w: Int, h: Int): RfbClient {
        var last: Exception? = null
        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline) {
            if (!session.alive) throw IOException("The desktop exited before its VNC server was ready")
            try {
                return RfbClient("127.0.0.1", Launch.DESKTOP_PORT, w, h, onClosed = {})
            } catch (e: Exception) {
                last = e
                Thread.sleep(300)
            }
        }
        throw IOException("Timed out waiting for x11vnc (${last?.message ?: "no connection"})")
    }

    fun stopDesktop(id: String) {
        stopDesktopInternal(id)
        syncRunning(id)
    }

    private fun stopDesktopInternal(id: String) {
        val rt = synchronized(desktops) { desktops[id] } ?: return
        rt.setupSession?.close(); rt.setupSession = null
        val c = rt.client
        rt.client = null
        if (c != null) { c.onClosed = null; c.close() }
        rt.session?.close(); rt.session = null
        rt.ready = store.desktopMarker(id).isFile
        rt.phase = DesktopPhase.STOPPED
        rt.error = null
    }

    // ------------------------------------------------------------ preferences & maintenance

    fun updatePrefs(block: (Settings) -> Unit) = store.updateApp(block)

    fun updateGlobal(block: (Settings) -> Unit) = store.updateGlobal(block)

    /** Deletes everything in cache/images. Returns false while a job is still using it. */
    fun clearImageCache(): Boolean {
        if (jobs.any { it.running }) return false
        store.clearCache()
        return true
    }

    /** Refreshes disk usage for every container after an operation that may have changed it. */
    fun refreshSizes() {
        scope.launch(Dispatchers.IO) {
            for (d in containers) {
                val disk = store.du(store.rootfs(d.id))
                val fresh = store.load(d.id) ?: continue
                if (fresh.diskBytes != disk) { fresh.conf[Settings.DISK] = disk.toString(); store.saveConf(fresh) }
            }
            withContext(Dispatchers.Main) { refresh() }
        }
    }

    companion object {
        @Volatile private var instance: Live? = null

        fun init(app: Application) {
            if (instance == null) synchronized(this) { if (instance == null) instance = Live(app) }
        }

        fun get(ctx: Context): Live = instance ?: synchronized(this) {
            instance ?: Live(ctx.applicationContext as Application).also { instance = it }
        }

        /** True when the app is running on ARM64 with its runtime files present. */
        fun runtimeAvailable(ctx: Context): Boolean {
            if (android.os.Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return false
            val dir = ctx.applicationInfo.nativeLibraryDir
            return File(dir, "libproot.so").isFile && File(dir, "libproot-loader.so").isFile && File(dir, "libtalloc.so").isFile && File(dir, "libandroid-shmem.so").isFile && File(dir, "libolpty.so").isFile
        }
    }
}
