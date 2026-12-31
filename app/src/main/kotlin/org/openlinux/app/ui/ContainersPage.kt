package org.openlinux.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import openlinux.Catalog
import openlinux.Device
import openlinux.Editions
import openlinux.Meter
import org.openlinux.app.Job
import org.openlinux.app.JobState
import org.openlinux.app.Live
import org.openlinux.app.R
import org.openlinux.app.Source

@Composable
fun ContainersPage(open: (String) -> Unit) {
    val live = live()
    val ctx = LocalContext.current
    val runtimeOk = Live.runtimeAvailable(ctx)
    val count = live.containers.size
    val running = live.containers.count { live.running[it.id] == true }
    val account = live.account
    LaunchedEffect(Unit) { runCatching { live.refreshSizes() } }

    OlPage(
        title = "OpenLinux",
        subtitle = when {
            count == 0 -> s("%s · %s · no containers yet", "%s · %s · 还没有容器", account.name, Editions.label(account.edition, zh()))
            running > 0 -> s("%s · %s · %d of %d running", "%s · %s · %d / %d 个容器运行中", account.name, Editions.label(account.edition, zh()), running, count)
            else -> s("%s · %s · %d containers", "%s · %s · %d 个容器", account.name, Editions.label(account.edition, zh()), count)
        },
        actions = {
            if (running > 0) {
                IconButton(onClick = { live.stopAll() }) { IconFrom(R.drawable.ic_power_settings_new, s("Stop all containers", "停止全部容器")) }
            }
            IconButton(onClick = { open("account") }) { IconFrom(R.drawable.ic_layers, s("Account & edition", "账户与版本")) }
            IconButton(onClick = { open("settings") }) { IconFrom(R.drawable.ic_settings, s("Settings", "设置")) }
        },
        floatingActionButton = {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = { open("new") },
                icon = { IconFrom(R.drawable.ic_add, s("New container", "新建容器")) },
                text = { Text(s("New container", "新建容器"), fontWeight = FontWeight.SemiBold) },
                shape = RoundedCornerShape(20.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { p ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = p.calculateTopPadding() + 4.dp, bottom = p.calculateBottomPadding() + 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") { HeroCard() }

            if (!runtimeOk) {
                item(key = "runtime") {
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            IconFrom(R.drawable.ic_warning, modifier = Modifier.size(24.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(s("ARM64 runtime missing", "缺少 ARM64 运行时"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(s("This APK only carries the arm64-v8a runtime. Install it on an ARM64 Android phone (not an x86 emulator).", "此 APK 只包含 arm64-v8a 运行时，请安装在 ARM64 安卓手机或真机上（x86 模拟器无法运行）。"), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            val runningJobs = live.jobs.filter { it.running }
            val doneJobs = live.jobs.filter { !it.running }
            items(runningJobs, key = { "job-${it.number}" }) { job -> JobCard(job) { open("job/${job.number}") } }
            items(doneJobs, key = { "job-${it.number}" }) { job -> JobCard(job) { open("job/${job.number}") } }

            if (count == 0 && live.jobs.isEmpty()) {
                item(key = "empty") { EmptyState(onCreate = { open("new") }, runtimeOk) }
            } else {
                item(key = "title") { SectionTitle(s("Containers", "容器"), Modifier.padding(top = 8.dp)) }
                items(live.containers, key = { it.id }) { d ->
                    ContainerCard(d, live.running[d.id] == true, open)
                }
                if (live.jobs.any { !it.running && it.state == JobState.DONE }) {
                    item(key = "sizehint") {
                        Text(
                            s("Tip: tap a container card to see its details, free space and delete options.", "提示：点按容器卡片可查看详情、占用空间和删除选项。"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard() {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DistroBadge("Linux", 0xFFE95420, 46.dp)
                Column(Modifier.weight(1f)) {
                    Text(s("Real ARM64 Linux.", "真正的 ARM64 Linux。"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(s("Ubuntu, Debian, Alpine and Arch, running directly on your phone's CPU.", "Ubuntu、Debian、Alpine、Arch，直接运行在手机 CPU 上。"), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniTag(s("No root", "无需 root"))
                MiniTag(s("Shared Android kernel", "共用安卓内核"))
                MiniTag("PRoot 5.1")
                MiniTag(s("Terminal + VNC", "终端 + 桌面"))
            }
        }
    }
}

@Composable
private fun MiniTag(text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f), contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun EmptyState(onCreate: () -> Unit, runtimeOk: Boolean) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconFrom(R.drawable.ic_terminal, modifier = Modifier.size(56.dp), contentDescription = null)
            Text(s("No containers yet", "还没有容器"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                s("Create one from an official ARM64 image. OpenLinux downloads it, unpacks it, and keeps it inside the app — nothing outside is touched.", "从官方 ARM64 镜像创建一个容器。OpenLinux 会下载并解压到应用私有目录，不会改动容器以外的任何内容。"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onCreate, enabled = runtimeOk, shape = RoundedCornerShape(16.dp)) {
                IconFrom(R.drawable.ic_add, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(s("Create your first container", "创建第一个容器"))
            }
        }
    }
}

@Composable
private fun ContainerCard(d: Device, running: Boolean, open: (String) -> Unit) {
    val offer = Catalog.find(d.image)
    val back = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val fore = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Card(
        onClick = { open("container/${d.id}") },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = back, contentColor = fore),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DistroBadge(d.distro, offer?.color ?: 0xFF4C6EF5, 50.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(d.display, Meter.size(d.diskBytes), "arm64", Editions.label(d.edition, zh())).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = fore.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusPill(if (running) s("Running", "运行中") else s("Stopped", "已停止"), running)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { open("terminal/${d.id}") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                    else ButtonDefaults.buttonColors(),
                ) {
                    IconFrom(R.drawable.ic_terminal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s("Terminal", "终端"))
                }
                if (d.panel) {
                    FilledTonalButton(onClick = { open("desktop/${d.id}") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) {
                        IconFrom(R.drawable.ic_laptop_mac, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Desktop", "桌面"))
                    }
                }
            }
        }
    }
}

@Composable
fun jobText(job: Job): String {
    job.error?.let { return s("Failed: %s", "失败：%s", it) }
    return when (job.state) {
        JobState.DONE -> s("Ready to start", "已就绪，可以启动")
        JobState.STOPPED -> s("Stopped", "已停止")
        JobState.FAILED -> s("Failed", "失败")
        JobState.RUNNING -> buildString {
            append(stepName(job.steps.getOrElse(job.step) { "" }))
            val d = when {
                job.step == 1 && job.detail.isNotBlank() && job.speed > 0 -> job.detail + " · " + Meter.speed(job.speed)
                job.step == 2 && job.detail.isNotBlank() -> s("%s entries", "%s 个条目", job.detail)
                job.step == 3 && job.detail.isNotBlank() -> s("Checking rootfs · %s", "检查 rootfs · %s", job.detail)
                job.step == 1 && job.detail.isNotBlank() -> job.detail
                else -> ""
            }
            if (d.isNotBlank()) { append(" · "); append(d) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobCard(job: Job, open: () -> Unit) {
    val live = live()
    val bad = job.state == JobState.FAILED
    val back = when {
        bad -> MaterialTheme.colorScheme.errorContainer
        job.running -> MaterialTheme.colorScheme.secondaryContainer
        job.state == JobState.DONE -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fore = when {
        bad -> MaterialTheme.colorScheme.onErrorContainer
        job.running -> MaterialTheme.colorScheme.onSecondaryContainer
        job.state == JobState.DONE -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(onClick = open, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = back, contentColor = fore)) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(job.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(jobText(job), style = MaterialTheme.typography.bodySmall, color = fore.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                when {
                    job.running -> Text("${(job.whole * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp))
                    else -> IconButton(onClick = { live.removeJob(job) }, modifier = Modifier.size(40.dp)) {
                        IconFrom(R.drawable.ic_close, contentDescription = s("Dismiss", "关闭"), modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (job.running) {
                LinearProgressIndicator(
                    progress = { job.whole.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(6.dp),
                    color = fore, trackColor = fore.copy(alpha = 0.2f),
                )
            }
        }
    }
}
