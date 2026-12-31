package org.openlinux.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import openlinux.Account
import openlinux.AccountNames
import openlinux.Catalog
import openlinux.Editions
import openlinux.Fleet
import openlinux.ImageOffer
import openlinux.Meter
import openlinux.Settings
import org.openlinux.app.Job
import org.openlinux.app.R

private sealed class PickedImport {
    data class Data(val uri: Uri, val name: String, val size: Long) : PickedImport()
}

private fun queryFile(ctx: Context, uri: Uri): PickedImport? {
    var name = "rootfs.tar.gz"
    var size = -1L
    runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
    }
    if (size < 0) {
        size = runCatching { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
    }
    return PickedImport.Data(uri, name, if (size > 0) size else 0L)
}

/**
 * A new container, on pages of its own, one question per page — the same flow as the
 * wizard: where the system comes from, which image, edition, account, name, and a last check —
 * with Back / Next at the foot and a progress bar at the top.
 */
@Composable
fun CreatePage(back: () -> Unit, onCreated: (Job) -> Unit) {
    val live = live()
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var mode by rememberSaveable { mutableStateOf("official") }        // official | url | import
    var offerId by rememberSaveable { mutableStateOf(Catalog.UBUNTU_2404) }
    var url by rememberSaveable { mutableStateOf("") }
    var edition by rememberSaveable { mutableStateOf(live.account.edition) }
    var pickedAccountId by rememberSaveable { mutableStateOf(live.account.id) }
    var accountName by rememberSaveable { mutableStateOf(live.account.name) }
    var newAccountOpen by rememberSaveable { mutableStateOf(false) }
    var newAccountName by rememberSaveable { mutableStateOf("") }
    var accountError by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var keepArchive by rememberSaveable { mutableStateOf(live.store.app().on(Settings.KEEP_ARCHIVE)) }
    var picked by remember { mutableStateOf<PickedImport?>(null) }
    var pickError by remember { mutableStateOf<String?>(null) }

    val steps = remember(mode) { listOf("way", mode, "edition", "account", "name", "check") }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val last = steps.lastIndex
    val at = steps[step.coerceIn(0, last)]

    BackHandler(enabled = step > 0) { step-- }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pickError = null
            val p = queryFile(ctx, uri)
            if (p == null || (p is PickedImport.Data && p.size <= 0 && p.name.isBlank())) pickError = s("Could not read that file", "无法读取所选文件")
            else picked = p
        }
    }

    val offer: ImageOffer? = Catalog.find(offerId)
    val accountsNow = live.accounts
    val pickedAccount: Account = accountsNow.firstOrNull { it.id == pickedAccountId } ?: live.account
    LaunchedEffect(pickedAccountId) {
        accountName = live.accounts.firstOrNull { it.id == pickedAccountId }?.name ?: live.account.name
    }
    val taken = live.containers.map { it.name } + live.jobs.filter { it.running }.map { it.title }
    val suggested = when (mode) {
        "official" -> offer?.let { Fleet.uniqueName("${it.distro} ${it.release.substringBefore(' ')}".take(32), taken) } ?: "Linux"
        "url" -> Fleet.uniqueName(Fleet.safeFileName(url).substringBefore(".tar").substringBefore(".tgz").ifBlank { "Linux" }.take(32), taken)
        else -> Fleet.uniqueName(((picked as? PickedImport.Data)?.name ?: "Linux").substringBefore(".tar").substringBefore(".tgz").ifBlank { "Linux" }.take(32), taken)
    }

    val urlOk = runCatching { val u = Uri.parse(url.trim()); (u.scheme == "http" || u.scheme == "https") && !u.host.isNullOrBlank() }.getOrDefault(false)
    val localOk = (picked as? PickedImport.Data) != null
    val sourceReady = when (mode) { "official" -> offer != null; "url" -> urlOk; else -> localOk }
    val validEdition = edition == Editions.PANEL || edition == Editions.STANDARD

    val downloadEstimate: Long = when (mode) {
        "official" -> offer?.downloadBytes ?: 0L
        "url" -> 0L
        else -> (picked as? PickedImport.Data)?.size ?: 0L
    }
    val diskEstimate: Long = when (mode) {
        "official" -> offer?.diskBytes ?: 0L
        "url" -> 1_000_000_000L
        else -> maxOf(150_000_000L, downloadEstimate * 3)
    }
    val needed = Catalog.requiredBytes(downloadEstimate, diskEstimate)
    val free = remember { StatFs(ctx.filesDir.path).availableBytes }
    val enough = free >= needed

    // Mobile-data guard: refresh while this page is open so connecting to Wi-Fi enables the button.
    var downloadsOk by remember { mutableStateOf(live.downloadsAllowed()) }
    LaunchedEffect(mode) {
        while (true) {
            downloadsOk = live.downloadsAllowed()
            kotlinx.coroutines.delay(1000)
        }
    }
    val blocked = mode != "import" && !downloadsOk

    val canNext = when (at) {
        "way" -> true
        "official" -> offer != null
        "url" -> urlOk
        "import" -> localOk
        "edition" -> validEdition
        "account" -> AccountNames.valid(accountName) && (pickedAccountId == live.account.id || live.jobs.none { it.running })
        "name" -> true
        else -> sourceReady && enough && !blocked && AccountNames.valid(accountName) &&
            (pickedAccountId == live.account.id || live.jobs.none { it.running })
    }

    fun forward() {
        keyboard?.hide()
        if (at != "check") {
            if (at == "account") {
                val clean = AccountNames.clean(accountName)
                if (clean.isEmpty()) return
                if (clean != pickedAccount.name) {
                    live.updateAccount(pickedAccount.copy(name = clean))
                    accountName = clean
                }
                accountError = null
                step++
                return
            }
            step++
            return
        }
        // Check the network state at the last moment too, not only on the 1-second poll.
        downloadsOk = live.downloadsAllowed()
        if (!sourceReady || !enough || !downloadsOk) return
        val cleanAccount = AccountNames.clean(accountName)
        if (cleanAccount.isEmpty()) return
        if (cleanAccount != pickedAccount.name) {
            live.updateAccount(pickedAccount.copy(name = cleanAccount))
            accountName = cleanAccount
        }
        if (pickedAccountId != live.account.id) {
            if (!live.switchAccount(pickedAccountId)) {
                accountError = s("A download or creation task is still running. Wait for it to finish or stop it before switching accounts.", "还有下载/创建任务正在进行，请先等待完成或停止后再切换账户。")
                return
            }
        }
        val chosen = name.trim().ifEmpty { suggested }
        live.updatePrefs { it[Settings.KEEP_ARCHIVE] = if (keepArchive) "1" else "0" }
        val job = when (mode) {
            "official" -> live.createFromOffer(offer!!, chosen, edition)
            "url" -> live.createFromUrl(url.trim(), chosen, edition)
            else -> {
                val f = picked as PickedImport.Data
                live.createFromLocal(f.uri, f.name, f.size, chosen, edition)
            }
        }
        onCreated(job)
    }

    val progress by animateFloatAsState((step + 1f) / steps.size, label = "step")

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().imePadding()) {
        // ------------------------------------------------ wizard header: close, progress, step count
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FilledTonalIconButton(onClick = { if (step > 0) step-- else back() }) {
                IconFrom(R.drawable.ic_close, s("Close", "关闭"), Modifier.size(22.dp))
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.weight(1f).height(6.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            Text("${step + 1} / ${steps.size}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }

        // ------------------------------------------------ the current question
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (at) {
                "way" -> Question(
                    R.drawable.ic_layers,
                    s("Where does the system come from?", "系统从哪里来？"),
                    s("A container is a real ARM64 Linux user space. Choose how OpenLinux should get its root filesystem.", "容器就是一套真实的 ARM64 Linux 用户空间。请选择 OpenLinux 获取根文件系统的方式。"),
                ) {
                    OptionCard(
                        R.drawable.ic_download,
                        s("Download from official websites", "从发行版官网下载"),
                        s("Ubuntu, Debian, Alpine and Arch Linux ARM — each archive comes directly from the distribution's own server.", "Ubuntu、Debian、Alpine、Arch Linux ARM，全部直接来自各发行版的官方网站。"),
                        mode == "official",
                    ) { mode = "official" }
                    OptionCard(
                        R.drawable.ic_layers,
                        s("Another address (URL)", "另一个镜像地址（URL）"),
                        s("A direct link to an ARM64 rootfs archive (.tar.gz / .tar.xz).", "填入一个 ARM64 rootfs 压缩包（.tar.gz / .tar.xz）的直链地址。"),
                        mode == "url",
                    ) { mode = "url" }
                    OptionCard(
                        R.drawable.ic_upload_file,
                        s("Import a saved file", "导入已下载的文件"),
                        s("Pick a rootfs archive you already have on the phone.", "选择手机里已有的 rootfs 压缩包。"),
                        mode == "import",
                    ) { mode = "import" }
                }

                "official" -> Question(
                    R.drawable.ic_download,
                    s("Which system?", "选择哪个系统？"),
                    s("Every image is an official ARM64 (aarch64) root filesystem. The source website is printed under each entry.", "所有镜像都是各发行版官方的 ARM64（aarch64）根文件系统，每一项下方都标明了官方下载域名。"),
                ) {
                    for (o in Catalog.offers) {
                        val selected = o.id == offerId
                        Card(
                            onClick = { offerId = o.id },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DistroBadge(o.distro, o.color, 44.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(o.distro, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        Text(o.release, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(bottom = 1.dp))
                                    }
                                    Text(
                                        listOf(o.codename, o.family, "arm64", Meter.size(o.downloadBytes)).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        s("Official source: %s", "官方源：%s", o.sourceHost),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                RadioButton(selected = selected, onClick = null)
                            }
                        }
                    }
                    offer?.let { o ->
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                            Text(o.note(zh()), Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        if (o.family == "apt" && o.distro.startsWith("Ubuntu") && o.id != Catalog.UBUNTU_2404_BASE) {
                            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(s("Why is this not the 3.9 GB download?", "为什么这里不是 3.9 GB？"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        s(
                                            "The 3.9 GB button on ubuntu.com/download/desktop is a desktop installation ISO for PCs: it carries a kernel, an installer and the whole desktop as a squashfs image. Android + PRoot uses the phone's own kernel and cannot boot an ISO. OpenLinux downloads the official server root filesystem from Ubuntu's cloud images at cloud-images.ubuntu.com (root.tar.xz). It unpacks to about 1.07 GB and already contains apt, bash, Python, SSH and the whole base system — the same system a cloud server boots. There is no kernel or installer inside, so the archive is about 200 MB.",
                                            "Ubuntu 官网下载页上的 3.9 GB 是给电脑用的桌面安装 ISO：里面有内核、安装器，以及打包成 squashfs 的整套桌面程序。安卓上的 PRoot 不是虚拟机，用的是手机自己的内核，不能启动 ISO，也不能启动里面的内核。OpenLinux 下载的是 Ubuntu 官方云镜像（cloud-images.ubuntu.com）里的服务器根文件系统 root.tar.xz：解压后约 1.07 GB，已经包含 apt、bash、Python、SSH 和完整的基础系统，和云服务器里运行的是同一套系统；只是没有内核和安装器，所以压缩包约 200 MB。桌面等其他软件可以在容器里用 apt 继续安装。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Text(
                            o.sourcePage,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        OutlinedButton(
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.sourcePage)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        ) {
                            IconFrom(R.drawable.ic_open_in_full, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s("Open the official folder to verify", "打开官网文件目录核对"))
                        }
                    }
                }

                "url" -> Question(
                    R.drawable.ic_layers,
                    s("Archive address", "镜像压缩包地址"),
                    s("A direct link to an ARM64 rootfs archive (.tar.gz / .tar.xz). The package manager and shell are detected after unpacking.", "填入一个 ARM64 rootfs 压缩包（.tar.gz / .tar.xz）的直链地址，解压后会自动识别包管理器和 shell。"),
                ) {
                    OutlinedTextField(
                        value = url, onValueChange = { url = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = false, maxLines = 4,
                        label = { Text(s("Direct link", "直链地址")) },
                        placeholder = { Text("https://…/ubuntu-24.04-server-cloudimg-arm64-root.tar.xz") },
                        isError = url.isNotEmpty() && !urlOk,
                        supportingText = {
                            Text(if (url.isNotEmpty() && !urlOk) s("Use a full http:// or https:// link", "请输入完整的 http:// 或 https:// 地址") else s("Example: an official cloud image or ubuntu-base archive", "例如：发行版官方的云镜像或 ubuntu-base 压缩包"))
                        },
                        shape = RoundedCornerShape(18.dp),
                    )
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconFrom(R.drawable.ic_info, modifier = Modifier.size(20.dp))
                            Text(s("For security, use images from distributions you trust. OpenLinux does not verify signatures of custom links.", "为安全起见，请使用可信发行版提供的镜像；OpenLinux 不会校验自定义链接的签名。"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                "import" -> Question(
                    R.drawable.ic_upload_file,
                    s("Pick a rootfs archive", "选择 rootfs 压缩包"),
                    s("Choose a .tar.gz / .tar.xz file you already have on the phone. It is copied into the app's private cache for unpacking.", "选择手机里已有的 .tar.gz / .tar.xz 文件，它会复制到应用私有缓存后解压。"),
                ) {
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        IconFrom(R.drawable.ic_upload_file, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Choose .tar.gz / .tar.xz file", "选择 .tar.gz / .tar.xz 文件"))
                    }
                    (picked as? PickedImport.Data)?.let { f ->
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                IconFrom(R.drawable.ic_folder, modifier = Modifier.size(24.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(if (f.size > 0) Meter.size(f.size) + " · " + s("will be copied into the app", "将复制到应用缓存后解压") else s("will be copied into the app", "将复制到应用缓存后解压"), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    pickError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconFrom(R.drawable.ic_info, modifier = Modifier.size(20.dp))
                            Text(s("Your file stays private. It is copied into cache/images only for unpacking and removed afterwards unless “Keep downloaded archives” is on.", "文件只会在解压时复制到 cache/images，不会上传到任何地方；除非开启“保留已下载的压缩包”，否则完成后自动删除。"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                "edition" -> Question(
                    R.drawable.ic_layers,
                    s("Which edition?", "选择哪个版本？"),
                    s("Both editions are the same real ARM64 Linux. Pick what this container is for; it can also be changed per account later.", "两个版本都是同一套真实的 ARM64 Linux，只是是否带桌面面板不同；下一步选择要安装到的账户。"),
                ) {
                    OptionCard(
                        R.drawable.ic_laptop_mac,
                        Editions.label(Editions.PANEL, zh()),
                        Editions.summary(Editions.PANEL, zh()),
                        edition == Editions.PANEL,
                    ) { edition = Editions.PANEL }
                    OptionCard(
                        R.drawable.ic_terminal,
                        Editions.label(Editions.STANDARD, zh()),
                        Editions.summary(Editions.STANDARD, zh()),
                        edition == Editions.STANDARD,
                    ) { edition = Editions.STANDARD }
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(Editions.label(edition, zh()), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(Editions.detail(edition, zh()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                s("Account default: %s", "当前账户默认：%s", Editions.label(live.account.edition, zh())),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                "account" -> Question(
                    R.drawable.ic_layers,
                    s("Which Linux account?", "安装到哪个账户？"),
                    s("The container, its image cache, preferences and shared folder belong to this account. Set the account name here, or pick / create another account right during installation.", "容器、镜像缓存、偏好设置和共享文件夹都归属于这个账户。可以在安装时直接设置账户名称，也可以选择或新建账户。"),
                ) {
                    OutlinedTextField(
                        value = accountName,
                        onValueChange = { accountName = it.take(40); accountError = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(s("Account name", "账户名称")) },
                        isError = accountName.isNotEmpty() && !AccountNames.valid(accountName),
                        supportingText = {
                            Text(
                                if (!AccountNames.valid(accountName)) s("Enter a name (1–%d characters).", "请输入账户名称（1–%d 个字符）。", AccountNames.MAX)
                                else if (pickedAccountId != live.account.id) s("This container will be created in that account and the app switches to it.", "容器将创建在该账户下，创建时会切换到该账户。")
                                else s("Saved with this account and shown on the home page.", "随该账户保存，并显示在首页。"),
                            )
                        },
                        shape = RoundedCornerShape(18.dp),
                    )
                    Text(s("Existing accounts", "已有账户"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (a in accountsNow) {
                        val selected = a.id == pickedAccountId
                        Card(
                            onClick = {
                                if (a.id != live.account.id && live.jobs.any { it.running }) {
                                    accountError = s("A download or creation task is still running, so accounts cannot be switched right now.", "还有下载/创建任务正在进行，暂时不能切换账户。")
                                } else {
                                    pickedAccountId = a.id
                                    accountError = null
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(a.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        s("%s · %d container(s) · cache %s", "%s · %d 个容器 · 缓存 %s", Editions.label(a.edition, zh()), live.store.containerCountOf(a.id), Meter.size(live.store.cacheBytesOf(a.id))),
                                        style = MaterialTheme.typography.bodySmall, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (a.id == live.account.id) Text(s("Current account", "当前账户"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                RadioButton(selected = selected, onClick = null)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { newAccountOpen = !newAccountOpen; accountError = null },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        IconFrom(R.drawable.ic_add, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("New account", "新建账户"))
                    }
                    if (newAccountOpen) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newAccountName,
                                onValueChange = { newAccountName = it.take(40); accountError = null },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text(s("New account name", "新账户名称")) },
                                shape = RoundedCornerShape(16.dp),
                            )
                            FilledTonalButton(
                                enabled = AccountNames.valid(newAccountName) && live.jobs.none { it.running },
                                onClick = {
                                    val acc = live.newAccount(newAccountName, edition)
                                    if (acc == null) {
                                        accountError = s("A download or creation task is still running. Wait for it to finish or stop it first.", "还有下载/创建任务正在进行，请先等待完成或停止。")
                                    } else {
                                        pickedAccountId = acc.id
                                        accountName = acc.name
                                        newAccountName = ""
                                        newAccountOpen = false
                                        accountError = null
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                            ) { Text(s("Create", "创建")) }
                        }
                    }
                    accountError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            s("Each account is stored separately under files/accounts/<account>/ (containers, preferences, image cache and /sdcard), and every container records its account. Panel and Standard editions can both be installed into any account.", "每个账户独立保存在 files/accounts/<账户>/ 下（容器、偏好设置、镜像缓存和 /sdcard），每个容器都会记录所属账户。面板版和普通版都可以安装到任意账户。"),
                            Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                "name" -> Question(
                    R.drawable.ic_build,
                    s("What is it called?", "叫什么名字？"),
                    s("You can change it later in the container's details.", "之后可以在容器详情里修改。"),
                ) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(40) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text(suggested, style = MaterialTheme.typography.titleLarge) },
                        textStyle = MaterialTheme.typography.titleLarge,
                        supportingText = { Text(s("Leave empty to use “%s”", "留空则使用“%s”", suggested)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { forward() }),
                        shape = RoundedCornerShape(18.dp),
                    )
                }

                else -> Question(
                    R.drawable.ic_check_circle,
                    s("Create it like this?", "就这样创建？"),
                    if (mode == "official" && !blocked) s("The download starts on the next screen and you can follow every step there.", "下一步开始下载，并在任务页里显示每一步的进度。")
                    else s("Check the details once more before the container is created.", "创建前再确认一下这些信息。"),
                ) {
                    SoftCard {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            SummaryRow(R.drawable.ic_build, s("Name", "名称"), name.trim().ifEmpty { suggested }, null)
                            val sysTitle: String
                            val sysSub: String
                            when (mode) {
                                "official" -> {
                                    sysTitle = "${offer?.distro ?: ""} ${offer?.release ?: ""}".trim()
                                    sysSub = s("Official source: %s", "官方源：%s", offer?.sourceHost ?: "")
                                }
                                "url" -> { sysTitle = url.trim(); sysSub = s("Custom link", "自定义链接") }
                                else -> { sysTitle = (picked as? PickedImport.Data)?.name ?: ""; sysSub = s("Imported file", "导入的文件") }
                            }
                            SummaryRow(R.drawable.ic_layers, s("System", "系统"), sysTitle, sysSub)
                            SummaryRow(
                                R.drawable.ic_layers,
                                s("Account", "账户"),
                                AccountNames.clean(accountName).ifEmpty { pickedAccount.name },
                                s("Container, image cache and settings belong to this account", "容器、镜像缓存和设置归属于该账户"),
                            )
                            SummaryRow(
                                if (edition == Editions.PANEL) R.drawable.ic_laptop_mac else R.drawable.ic_terminal,
                                s("Edition", "版本"),
                                Editions.label(edition, zh()),
                                Editions.summary(edition, zh()),
                            )
                            SummaryRow(
                                R.drawable.ic_download,
                                if (mode == "import") s("File", "文件") else s("Download", "下载"),
                                if (downloadEstimate > 0) Meter.size(downloadEstimate) else "—",
                                if (mode == "official") s("ARM64 archive kept in the image cache and reused", "ARM64 压缩包会保留在镜像缓存中复用") else null,
                            )
                        }
                    }
                    SoftCard {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(s("Keep downloaded archive", "保留下载的压缩包"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(s("Creating another container from the same image, or retrying, will not download it again.", "用同一镜像再建容器或重试时无需重新下载。"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = keepArchive, onCheckedChange = { keepArchive = it })
                        }
                    }
                    if (blocked) {
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                                IconFrom(R.drawable.ic_warning, modifier = Modifier.size(22.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(s("Connect to Wi-Fi to download", "连接 Wi-Fi 后即可下载"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        s("Images and online packages are only downloaded over Wi-Fi; mobile data is never used. Connect to Wi-Fi and this page continues automatically. Panel and Standard editions can both be installed as soon as Wi-Fi is available.", "镜像和在线安装包仅允许在 Wi-Fi 下下载，禁止使用移动数据；面板版和普通版在连接 Wi-Fi 后都可以正常安装。连接 Wi-Fi 后本页会自动恢复。"),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    StorageCard(downloadEstimate, needed, free, enough, mode)
                }
            }
        }

        // ------------------------------------------------ foot: Back and Next / Create
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step > 0) {
                    FilledTonalButton(onClick = { if (step > 0) step-- else back() }, modifier = Modifier.height(54.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(s("Back", "上一步"), fontWeight = FontWeight.SemiBold)
                    }
                }
                Button(
                    onClick = { forward() },
                    enabled = canNext,
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    if (at == "check") IconFrom(if (blocked) R.drawable.ic_warning else R.drawable.ic_download, modifier = Modifier.size(20.dp))
                    if (at == "check") Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            at != "check" -> s("Next", "下一步")
                            blocked -> s("Connect to Wi-Fi to download", "请连接 Wi-Fi 后下载")
                            !enough -> s("Not enough free space", "可用空间不足")
                            else -> s("Create container", "创建容器")
                        },
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Question(icon: Int, title: String, below: String, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    IconFrom(icon, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
private fun OptionCard(icon: Int, title: String, below: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) scheme.primaryContainer else scheme.surfaceContainerLow,
            contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(if (selected) scheme.primary else scheme.secondaryContainer), contentAlignment = Alignment.Center) {
                IconFrom(icon, modifier = Modifier.size(22.dp), tint = if (selected) scheme.onPrimary else scheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(below, style = MaterialTheme.typography.bodySmall, color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.85f) else scheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}

@Composable
private fun SummaryRow(icon: Int, label: String, value: String, sub: String?) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconFrom(icon, modifier = Modifier.size(22.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StorageCard(download: Long, needed: Long, free: Long, enough: Boolean, mode: String) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(22.dp), color = if (enough) scheme.surfaceContainerHigh else scheme.errorContainer, contentColor = if (enough) scheme.onSurface else scheme.onErrorContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconFrom(R.drawable.ic_storage, modifier = Modifier.size(20.dp))
                Text(if (enough) s("Storage check", "存储空间检查") else s("Not enough free space", "可用空间不足"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(s("%s free", "可用 %s", Meter.size(free)), style = MaterialTheme.typography.bodySmall)
            }
            LinearProgressIndicator(
                progress = { if (free <= 0) 0f else (needed.toFloat() / free).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(7.dp),
                color = if (enough) scheme.primary else scheme.error,
                trackColor = scheme.surface.copy(alpha = 0.3f),
            )
            Text(
                if (mode == "import") s("The file is copied into the app, then needs about %s free for unpacking.", "文件会复制到应用内，解压时约需 %s 可用空间。", Meter.size(needed))
                else if (download > 0) s("Archive %s · needs about %s free while it is unpacked.", "压缩包 %s · 解压与运行约需 %s 可用空间。", Meter.size(download), Meter.size(needed))
                else s("Needs about %s free for the rootfs.", "解压与运行约需 %s 可用空间。", Meter.size(needed)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
