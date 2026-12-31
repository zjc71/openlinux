package org.openlinux.app.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import openlinux.Build
import openlinux.Catalog
import openlinux.Editions
import openlinux.Meter
import openlinux.Settings
import org.openlinux.app.R

@Composable
fun ContainerPage(id: String, back: () -> Unit, open: (String) -> Unit) {
    val live = live()
    val ctx = LocalContext.current
    val d = live.device(id)
    if (d == null) {
        OlPage(title = s("Container missing", "容器不存在"), back = back) { p ->
            Column(Modifier.fillMaxSize().padding(p).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(s("This container no longer exists.", "该容器已不存在。"), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                Button(onClick = back) { Text(s("Go back", "返回")) }
            }
        }
        return
    }
    val scheme = MaterialTheme.colorScheme
    val offer = Catalog.find(d.image)
    val running = live.running[id] == true
    var confirmDelete by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameText by remember(d.id) { mutableStateOf(d.name) }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text(s("Rename container", "重命名容器")) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(40) },
                    singleLine = true,
                    label = { Text(s("Container name", "容器名称")) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank(),
                    onClick = {
                        live.renameContainer(id, renameText)
                        renameOpen = false
                    },
                ) { Text(s("Save", "保存"), fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text(s("Cancel", "取消")) } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(s("Delete “%s”?", "删除“%s”？", d.name)) },
            text = {
                Text(s("The root filesystem, installed packages and all files inside this container are removed from the phone. This cannot be undone.", "该容器的 rootfs、已安装的软件以及容器内所有文件都会从手机中删除，且无法恢复。"))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    live.deleteContainer(id)
                    back()
                }) { Text(s("Delete", "删除"), color = scheme.error, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(s("Cancel", "取消")) } },
        )
    }

    OlPage(title = d.name, subtitle = d.display, back = back) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ------------------------------------------------ summary & actions
            Surface(Modifier.fillMaxWidth(), RoundedCornerShape(28.dp), color = if (running) scheme.primaryContainer else scheme.surfaceContainerHigh, contentColor = if (running) scheme.onPrimaryContainer else scheme.onSurface) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        DistroBadge(d.distro, offer?.color ?: 0xFF4C6EF5, 54.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(d.display, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(s("Container ID %s · arm64", "容器 ID %s · arm64", d.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(if (running) s("Running", "运行中") else s("Stopped", "已停止"), running)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { open("terminal/$id") }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                            IconFrom(R.drawable.ic_terminal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s("Terminal", "终端"))
                        }
                        if (d.panel) {
                            FilledTonalButton(onClick = { open("desktop/$id") }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                                IconFrom(R.drawable.ic_laptop_mac, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(s("Desktop", "桌面"))
                            }
                        }
                    }
                    if (!d.panel) {
                        Text(
                            s("Standard edition: terminal only, without the desktop panel.", "普通版：仅终端，不含桌面面板。"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (running) {
                        OutlinedButton(onClick = { live.stopContainer(id) }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)) {
                            IconFrom(R.drawable.ic_power_settings_new, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s("Stop all processes", "停止全部进程"))
                        }
                    }
                }
            }

            // ------------------------------------------------ details
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(s("Details", "详细信息"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { renameText = d.name; renameOpen = true }) { Text(s("Rename", "重命名")) }
                    }
                    InfoLine(s("Name", "名称"), d.name)
                    InfoLine(s("Distribution", "发行版"), d.display + (offer?.codename?.takeIf { it.isNotBlank() && it != d.release && it != "aarch64" }?.let { " · $it" } ?: ""))
                    InfoLine(s("Account", "所属账户"), run {
                        val id = d.account.ifBlank { "default" }
                        val owner = live.accounts.firstOrNull { it.id == id }?.name ?: id
                        "$owner ($id)"
                    })
                    InfoLine(s("Edition", "版本"), Editions.label(d.edition, zh()) + " · " + Editions.summary(d.edition, zh()))
                    InfoLine(s("Package manager", "包管理器"), when (d.family) { "apk" -> "apk (Alpine)"; "pacman" -> "pacman (Arch)"; else -> "apt (Debian/Ubuntu)" })
                    InfoLine("Shell", d.shell)
                    InfoLine(s("Architecture", "架构"), "arm64-v8a (AArch64)")
                    InfoLine(s("Runtime", "运行时"), "PRoot ${Build.PROOT_VERSION} · ptrace · ${s("no root, no VM", "无需 root，不是虚拟机")}")
                    InfoLine(
                        s("Kernel", "内核"),
                        System.getProperty("os.version").orEmpty() + s(" · the phone's Android kernel, shared by every container (PRoot has no kernel of its own)", " · 手机 Android 内核，所有容器共用（PRoot 不提供独立内核）"),
                    )
                    InfoLine(s("On disk", "占用空间"), if (d.diskBytes > 0) Meter.size(d.diskBytes) + " · " + s("base system", "基础系统") + s(" (desktop packages not included)", "（不含后续安装的桌面组件）") else s("Calculating…", "计算中…"))
                    InfoLine(s("Created", "创建时间"), Meter.clock(d.created))
                    val source = d.conf[Settings.SOURCE]
                    if (source.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(s("Image source", "镜像来源"), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            SelectionContainer { Text(source, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }

            // ------------------------------------------------ shared folder
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerLow) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconFrom(R.drawable.ic_folder, modifier = Modifier.size(20.dp))
                        Text(s("Shared folder", "共享文件夹"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(s("Inside the container this folder is mounted at /sdcard. No storage permission is needed because it belongs to the app.", "容器内该文件夹挂载为 /sdcard。它属于应用自己的外部目录，因此不需要存储权限。"), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    SelectionContainer { Text(live.store.sharedDir.absolutePath, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
                }
            }

            // ------------------------------------------------ danger zone
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = scheme.errorContainer.copy(alpha = 0.45f)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s("Danger zone", "危险操作"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.error)
                    Text(s("Deleting a container removes its Linux files permanently. Downloaded archives in the app cache are not touched.", "删除容器会永久移除其中的 Linux 文件；应用缓存中的镜像归档不受影响。"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                    ) {
                        IconFrom(R.drawable.ic_delete, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Delete container", "删除容器"))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}
