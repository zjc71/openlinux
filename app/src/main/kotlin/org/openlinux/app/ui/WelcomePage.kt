package org.openlinux.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import openlinux.AccountNames
import openlinux.Build
import openlinux.Editions
import org.openlinux.app.R

/**
 * First-run guide. It explains the things people usually expect differently: the
 * "image" is an official ARM64 rootfs downloaded from the distro's own server (not an
 * ISO shipped in the APK), everything lives in the app's private sandbox, the desktop
 * is installed inside the container, and Android itself limits background processes.
 */
@Composable
fun WelcomePage(allowBack: Boolean, back: () -> Unit, openAccount: (() -> Unit)? = null, done: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val live = live()
    var accountName by remember { mutableStateOf(live.account.name) }
    var edition by remember { mutableStateOf(live.account.edition) }
    OlPage(
        title = s("Welcome to OpenLinux", "欢迎使用 OpenLinux"),
        subtitle = s("Please read this before creating your first container", "创建第一个容器前请先看这里"),
        back = if (allowBack) back else null,
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(shape = RoundedCornerShape(28.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            DistroBadge("Linux", 0xFFE95420, 50.dp)
                            Column(Modifier.weight(1f)) {
                                Text(s("Real ARM64 Linux, right on your phone", "真正的 ARM64 Linux，就在你的手机里"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(s("OpenLinux ${Build.VERSION} · PRoot ${Build.PROOT_VERSION} · arm64", "OpenLinux ${Build.VERSION} · PRoot ${Build.PROOT_VERSION} · arm64"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(
                            s("Your phone's CPU runs unmodified Ubuntu, Debian, Alpine and Arch Linux ARM programs — no root, no virtual machine. There is no separate Linux kernel: every container shares the phone's own Android kernel (on this phone: ${System.getProperty("os.version").orEmpty()}), so uname -r inside a container shows the Android kernel version. Here is how it fits together.", "手机的 CPU 直接运行原汁原味的 Ubuntu、Debian、Alpine、Arch Linux ARM 程序——无需 root，也不是虚拟机。它没有独立的 Linux 内核：所有容器共用手机自己的 Android 内核（本机：${System.getProperty("os.version").orEmpty()}），所以容器里 uname -r 显示的就是安卓内核版本。下面是它的工作方式。"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                // Account name + edition, available before the first container is created.
                Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IconFrom(R.drawable.ic_layers, contentDescription = null, modifier = Modifier.size(22.dp))
                            Text(s("Account name & edition", "账户名称与版本"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            s("Data is kept per account: each account has its own containers, image cache, preferences and shared folder. Pick the default edition for new containers — Panel adds the desktop with taskbar/Start menu, Standard is terminal only.", "数据按账户关联保存：每个账户有独立的容器、镜像缓存、偏好设置和共享文件夹。这里可以为新容器选择默认版本——面板版带桌面任务栏与开始菜单，普通版仅终端。"),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = accountName,
                            onValueChange = { accountName = it.take(40) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text(s("Account name", "账户名称")) },
                            placeholder = { Text(s("Default account", "默认账户")) },
                            shape = RoundedCornerShape(16.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (e in Editions.all) {
                                FilterChip(
                                    selected = edition == e,
                                    onClick = { edition = e },
                                    label = { Text(Editions.label(e, zh())) },
                                )
                            }
                        }
                        Text(Editions.summary(edition, zh()), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        if (openAccount != null) {
                            OutlinedButton(onClick = openAccount, shape = RoundedCornerShape(16.dp)) {
                                Text(s("Manage accounts & switch account", "管理账户 / 切换账户"))
                            }
                        }
                    }
                }

                GuideCard(
                    R.drawable.ic_download,
                    s("① The image is downloaded, not shipped in the APK", "① 镜像是在线下载的，不是打进 APK 的"),
                    s("There is no ISO installer. \"New container\" walks through the same steps as a guided setup and downloads the distribution's own official AArch64 root filesystem directly from its website — Ubuntu from cloud-images.ubuntu.com (full server image, about 200 MB) or cdimage.ubuntu.com (minimal base, about 30 MB), Debian from cloud.debian.org, Alpine from dl-cdn.alpinelinux.org, Arch Linux ARM from os.archlinuxarm.org. Keeping images out of the APK keeps the APK smaller, and because downloads are strictly Wi-Fi only, a 200 MB image is only fetched over Wi-Fi (never mobile data), once, and then kept for reuse. The 3–4 GB downloads on ubuntu.com/debian.org are installation ISOs with a kernel and installer that Android cannot boot; these root filesystem archives are the official ones that actually contain the system (about 1.1 GB once unpacked).", "这里没有 ISO 安装盘。新建容器会像引导向导一样一步一步来，并从各发行版官网直接下载官方 AArch64 根文件系统：Ubuntu 来自 cloud-images.ubuntu.com（完整服务器镜像，约 200 MB）或 cdimage.ubuntu.com（最小化基础镜像，约 30 MB），Debian 来自 cloud.debian.org，Alpine 来自 dl-cdn.alpinelinux.org，Arch Linux ARM 来自 os.archlinuxarm.org。镜像不打进 APK，安装包更小；由于下载被强制限制为仅 Wi-Fi（禁止移动数据），200 MB 的完整镜像只会在 Wi-Fi 下下载一次，之后保留复用，不会反复下载，也不会消耗移动流量。官网页面上 3–4 GB 的下载是带内核和安装器的安装 ISO，安卓无法启动；这里用的是官方根文件系统压缩包，解压后约 1.1 GB，系统组件都在里面。"),
                )
                GuideCard(
                    R.drawable.ic_folder,
                    s("② Data stays private and is kept per account", "② 数据在私有沙盒中，并按账户关联管理"),
                    s("A container is just a folder inside OpenLinux's private data: files/accounts/<account>/containers/<id>/rootfs — one independent subtree per account for containers, image cache, preferences and the /sdcard shared folder. Nothing is written into your shared storage (DCIM, Download…), other apps cannot read it, switching accounts switches the whole data set, and deleting a container removes that folder only. Inside a container, /sdcard points to that account's external folder (Android/data/org.openlinux.app/files/accounts/<account>/shared) for exchanging files with the phone.", "容器只是 OpenLinux 私有数据目录里的一个文件夹：files/accounts/<账户>/containers/<id>/rootfs。每个账户都有独立的容器、镜像缓存、偏好设置和 /sdcard 共享文件夹，不再全部混在一份本地存储里；不会写入手机共享存储（相册、Download 等），其他应用也读不到，切换账户即切换整套数据，删除容器只会删除对应的文件夹。容器内的 /sdcard 指向该账户的专属外部目录（Android/data/org.openlinux.app/files/accounts/<账户>/shared），用于和手机交换文件。"),
                )
                GuideCard(
                    R.drawable.ic_terminal,
                    s("③ Panel edition: terminal + desktop; Standard edition: terminal only", "③ 面板版带桌面，普通版仅终端"),
                    s("A container starts as a ready root shell — run apt / apk / pacman, compile, edit files. In the Panel edition the desktop (Xvfb + x11vnc + JWM with a taskbar and Start menu + xterm) runs inside the container as well; the Standard edition is terminal only. For Ubuntu 24.04 / 26.04 and Debian 13 its packages are bundled inside the app and installed offline (no data traffic); other distributions install them online once over Wi-Fi only. Downloads are strictly Wi-Fi only, so nothing is fetched over mobile data, and downloaded images are kept for reuse.", "容器创建好后就是一个可用的 root shell——可以运行 apt / apk / pacman、编译代码、编辑文件。面板版还会在容器内部运行桌面（Xvfb + x11vnc + 带任务栏和开始菜单的 JWM + xterm），普通版只有终端；Ubuntu 24.04 / 26.04 与 Debian 13 的桌面组件已随应用预置，可离线安装，不耗流量；其他发行版在首次打开时联网安装一次。应用强制仅允许在 Wi-Fi 下下载，移动数据下会暂停或中断，绝不会用移动流量下载大文件，下载过的镜像也会保留复用。"),
                )
                GuideCard(
                    R.drawable.ic_warning,
                    s("④ Limits you should know about", "④ 需要了解的限制"),
                    s("PRoot is not a kernel and cannot replace one: containers share the phone's Android kernel (run uname -r in a terminal to see it), so the kernel cannot be changed or replaced by installing a newer Ubuntu, no kernel modules, no Docker, no real namespaces. Android 12 and newer also kill background child processes (the \"phantom process killer\"): if you run many processes in the terminal, Android may stop them — allow OpenLinux to run in the background (battery optimisation) and, on phones that expose it, disable the child-process limit in Developer options. Containers keep running only while the \"OpenLinux is running\" notification is shown.", "PRoot 不是内核，也替换不了内核：所有容器共用手机自己的 Android 内核（在终端里运行 uname -r 看到的就是它），安装更新版本的 Ubuntu 也不会改变内核，不支持内核模块、Docker 和真正的命名空间；只有 QEMU 之类的整机虚拟机才能运行独立内核，但本机没有可用的硬件虚拟化，纯软件模拟会非常慢。Android 12 及以上还会清理后台子进程（“幻影进程限制”）：在终端里同时跑很多进程时可能被系统终止——请把 OpenLinux 设为不限制电池优化，并在有该选项的手机上到开发者选项里关闭子进程限制。容器只在显示“OpenLinux 正在运行”通知期间保持运行。"),
                )

                SectionTitle(s("Where images come from", "镜像来源"), Modifier.padding(top = 6.dp))
                SoftCard {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceRow(s("Ubuntu 24.04 / 26.04 / 22.04 (full)", "Ubuntu 24.04 / 26.04 / 22.04（完整版）"), "cloud-images.ubuntu.com")
                        SourceRow(s("Ubuntu 24.04 Base (minimal)", "Ubuntu 24.04 Base（最小版）"), "cdimage.ubuntu.com")
                        SourceRow("Debian 13 / 12", "cloud.debian.org")
                        SourceRow("Alpine Linux 3.25", "dl-cdn.alpinelinux.org")
                        SourceRow("Arch Linux ARM", "os.archlinuxarm.org")
                        Text(
                            s("Custom URL and imported files are supported on the New container page, but their signatures are not verified.", "新建容器页也支持自定义 URL 与导入本地文件，但不会校验其签名。"),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Surface(color = scheme.background, tonalElevation = 2.dp) {
                Button(
                    onClick = {
                        val clean = AccountNames.clean(accountName)
                        if (clean.isNotEmpty() && (clean != live.account.name || edition != live.account.edition)) {
                            live.updateAccount(live.account.copy(name = clean, edition = edition))
                        }
                        done()
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text(s("Got it — let's start", "我明白了，开始使用"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun GuideCard(icon: Int, title: String, body: String) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(scheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    IconFrom(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SourceRow(name: String, host: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Text(host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
