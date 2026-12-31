package org.openlinux.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import openlinux.Build

@Composable
fun AboutPage(back: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    OlPage(
        title = s("About", "关于"),
        subtitle = "OpenLinux ${Build.VERSION}",
        back = back,
    ) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(shape = RoundedCornerShape(28.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        DistroBadge("Linux", 0xFFE95420, 52.dp)
                        Column(Modifier.weight(1f)) {
                            Text("OpenLinux", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(s("ARM64 Linux containers on Android — no root, no VM", "在 Android 上运行 ARM64 Linux 容器 —— 无需 root，不是虚拟机"), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        s("A real Linux userland (Ubuntu, Debian, Alpine, Arch Linux ARM) runs natively on the phone's CPU inside your app's private storage. PRoot translates the system calls that would otherwise need root, so there is nothing to flash and nothing to unlock.", "真正的 Linux 用户空间（Ubuntu、Debian、Alpine、Arch Linux ARM）直接运行在手机 CPU 上，存放在应用私有目录中。PRoot 转换了那些通常需要 root 的系统调用，所以不用刷机，也不用解锁。"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            SectionTitle(s("Version", "版本"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow(s("App version", "应用版本"), Build.VERSION)
                    InfoRow(s("PRoot", "PRoot"), Build.PROOT_VERSION)
                    InfoRow(s("Guest architecture", "客户机架构"), Build.ARCH)
                    InfoRow(s("Kernel", "内核"), System.getProperty("os.version").orEmpty() + s(" · phone Android kernel (shared, not separate)", " · 手机 Android 内核（共用，非独立内核）"))
                    InfoRow(s("Minimum Android", "最低 Android 版本"), "Android ${Build.MIN_ANDROID} (12)")
                }
            }

            SectionTitle(s("How it works", "工作原理"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Bullet(s("Images", "镜像"), s("Official ARM64 root filesystem tarballs are downloaded from the distribution's own servers (or a URL / file you choose), unpacked into files/containers/<id>/rootfs and kept on the phone. Each container is independent.", "从发行版官方服务器下载 ARM64 rootfs 压缩包（或使用你提供的 URL / 文件），解压到 files/containers/<id>/rootfs 并保存在手机上。每个容器相互独立。"))
                    Bullet(s("Runtime", "运行时"), s("The bundled PRoot (a static arm64 build from the Termux project) emulates chroot, bind mounts and root with ptrace. The Linux programs themselves execute directly on the phone's CPU — there is no emulation layer and no virtual machine.", "内置的 PRoot（来自 Termux 项目的 arm64 版本）通过 ptrace 模拟 chroot、绑定挂载和 root 权限。Linux 程序本身直接运行在手机 CPU 上，没有指令模拟层，也不是虚拟机。"))
                    Bullet(s("Terminal", "终端"), s("Each terminal is a real PTY (forkpty) running PRoot with a login shell. You can run apt/apk/pacman, compile code, and edit files inside the container.", "每个终端都是真正的 PTY（forkpty）上运行的 PRoot 登录 shell。可以在容器内使用 apt/apk/pacman、编译代码、编辑文件。"))
                    Bullet(s("Desktop", "桌面"), s("A desktop is Xvfb + x11vnc + Openbox + xterm installed inside the container. x11vnc only listens on 127.0.0.1 and the app connects with its own small built-in VNC viewer — no external VNC app is needed.", "桌面是在容器内安装的 Xvfb + x11vnc + Openbox + xterm。x11vnc 只监听 127.0.0.1，应用使用内置的轻量 VNC 客户端连接，无需第三方 VNC 应用。"))
                    Bullet(s("Limits", "限制"), s("PRoot is not a kernel: every container runs on the phone's own Android kernel (uname -r shows it; installing a newer Ubuntu does not change it), so there are no kernel modules, no Docker and no real user namespaces. The runtime is arm64-only, so an x86/x86_64 emulator cannot run it. Apps that require specific kernel features may not work.", "PRoot 不是内核：所有容器都运行在手机自己的 Android 内核上（容器里 uname -r 显示的就是它，安装更新版本的 Ubuntu 也不会改变它），因此不支持内核模块、Docker 和真正的用户命名空间。运行时仅支持 arm64，x86/x86_64 模拟器无法运行。依赖特定内核特性的程序可能无法工作。"))
                }
            }

            SectionTitle(s("Credits & licenses", "致谢与许可"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Credit("PRoot ${Build.PROOT_VERSION}", s("Termux build · GPL-2.0-or-later", "Termux 构建 · GPL-2.0-or-later"))
                    Credit("libtalloc", "LGPL-3.0-or-later")
                    Credit("libandroid-shmem", "Apache-2.0 / BSD-2-Clause")
                    Credit("Apache Commons Compress", "Apache-2.0")
                    Credit("XZ for Java", "Public Domain / 0BSD")
                    Credit("Jetpack Compose · Kotlin", "Apache-2.0")
                    Credit("Ubuntu, Debian, Alpine, Arch Linux ARM", s("Root filesystems are downloaded from their official release servers and remain under their own licenses.", "rootfs 来自各发行版官方发布服务器，遵循各自的许可协议。"))
                    Spacer(Modifier.height(4.dp))
                    Text(s("OpenLinux itself is released under the GNU AGPL v3.0.", "OpenLinux 本身以 GNU AGPL v3.0 协议发布。"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }

            SelectionContainer {
                Text(
                    "OpenLinux ${Build.VERSION} · " + s("free and open source", "自由与开源软件"),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Bullet(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Credit(name: String, license: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
    }
}
