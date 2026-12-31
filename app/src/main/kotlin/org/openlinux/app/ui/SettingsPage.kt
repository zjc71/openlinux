package org.openlinux.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import openlinux.Editions
import openlinux.Meter
import openlinux.Settings
import org.openlinux.app.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPage(back: () -> Unit, open: (String) -> Unit) {
    val live = live()
    val scheme = MaterialTheme.colorScheme
    val account = live.account
    var prefs by remember { mutableStateOf(live.store.app()) }
    var cache by remember { mutableLongStateOf(live.store.cacheBytes()) }
    var storageTick by remember { mutableIntStateOf(0) }
    var netState by remember { mutableStateOf(live.networkState()) }
    val busyJobs = live.jobs.count { it.running }
    val containerBytes = live.containers.sumOf { it.diskBytes }

    fun update(block: (Settings) -> Unit) {
        live.updatePrefs(block)
        prefs = live.store.app()
    }

    LaunchedEffect(storageTick) {
        cache = live.store.cacheBytes()
    }
    LaunchedEffect(Unit) {
        while (true) {
            netState = live.networkState()
            kotlinx.coroutines.delay(1000)
        }
    }

    OlPage(
        title = s("Settings", "设置"),
        subtitle = s("Preferences, storage and running containers", "偏好、存储与运行中的容器"),
        back = back,
    ) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionTitle(s("Account & edition", "账户与版本"))
            Surface(
                onClick = { open("account") },
                shape = RoundedCornerShape(24.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconFrom(R.drawable.ic_layers, modifier = Modifier.width(22.dp).height(22.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(account.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            s("%s · %d container(s) · account data kept separately", "%s · %d 个容器 · 数据按账户独立保存", Editions.label(account.edition, zh()), live.containers.size),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                    Text(s("Manage", "管理"), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
            }

            SectionTitle(s("Downloads & data", "下载与流量"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconFrom(R.drawable.ic_warning, modifier = Modifier.size(20.dp), tint = scheme.primary)
                        Text(s("Wi-Fi only downloads (always enforced)", "仅 Wi-Fi 下载（强制开启）"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        s("Images, custom URLs and online desktop installs can only be downloaded over Wi-Fi (or Ethernet); mobile data is never used. On mobile data the task pauses or stops immediately, there is no switch to allow mobile downloads. A phone hotspot counts as Wi-Fi, but Android may mark it metered — watch your data there. Bundled offline desktop packages need no network at all.", "镜像、自定义 URL 镜像和联网安装桌面组件，仅允许在 Wi-Fi（或以太网）下下载，禁止使用移动数据；使用移动数据时任务会立即暂停或中断，且没有“允许移动数据”的开关。手机热点按 Wi-Fi 处理，但系统可能标记为按流量计费，请留意热点流量。应用内预置的离线桌面组件包不联网，不受此限制。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                    val (label, ok) = when (netState) {
                        org.openlinux.app.Live.NetState.WIFI -> (if (live.wifiMetered()) s("Wi-Fi (metered hotspot) · downloads allowed", "Wi-Fi（系统标记为按流量计费的热点）· 允许下载") else s("Wi-Fi · downloads allowed", "Wi-Fi · 允许下载")) to true
                        org.openlinux.app.Live.NetState.MOBILE -> s("Mobile data · downloads blocked", "移动数据 · 已禁止下载") to false
                        org.openlinux.app.Live.NetState.OTHER -> s("Other / metered network · downloads blocked", "其他/计费网络 · 已禁止下载") to false
                        else -> s("No network · downloads blocked", "无网络 · 禁止下载") to false
                    }
                    Text(
                        s("Current connection: %s", "当前网络：%s", label),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ok) scheme.primary else scheme.error,
                    )
                }
            }

            SectionTitle(s("Containers", "容器"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s("Keep downloaded archives", "保留已下载的镜像压缩包"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                s("On by default. Keeps the downloaded .tar.gz / .tar.xz in the image cache, so a failed install can be retried and another container from the same image is created without downloading again. Archives are large (4–830 MB) and use storage.", "默认开启。把下载过的 .tar.gz / .tar.xz 保留在镜像缓存中，失败后可断点重试，用同一镜像再建容器也无需重新下载。压缩包较大（4–830 MB），会占用存储空间。"),
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = prefs.on(Settings.KEEP_ARCHIVE), onCheckedChange = { v -> update { it[Settings.KEEP_ARCHIVE] = if (v) "1" else "0" } })
                    }
                }
            }

            SectionTitle(s("Desktop", "桌面"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s("Screen resolution", "屏幕分辨率"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        s("The virtual display created by Xvfb. Takes effect the next time a desktop starts.", "Xvfb 创建的虚拟显示分辨率，下次启动桌面时生效。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                    val curW = prefs.number(Settings.VNC_WIDTH, 1280)
                    val curH = prefs.number(Settings.VNC_HEIGHT, 800)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((w, h) in listOf(1024 to 768, 1280 to 800, 1600 to 900, 1920 to 1080)) {
                            FilterChip(
                                selected = curW == w && curH == h,
                                onClick = { update { it[Settings.VNC_WIDTH] = w.toString(); it[Settings.VNC_HEIGHT] = h.toString() } },
                                label = { Text("$w × $h") },
                            )
                        }
                    }
                }
            }

            SectionTitle(s("Terminal", "终端"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s("Font size", "字号"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val curSize = prefs.number(Settings.TERM_SIZE, 13)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (sz in listOf(11, 13, 15, 17, 20)) {
                            FilterChip(
                                selected = curSize == sz,
                                onClick = { update { it[Settings.TERM_SIZE] = sz.toString() } },
                                label = { Text("$sz pt") },
                            )
                        }
                    }
                }
            }

            SectionTitle(s("Storage", "存储"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s("Containers (%d)", "容器（%d 个）", live.containers.size), style = MaterialTheme.typography.bodyMedium)
                        Text(Meter.size(containerBytes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s("Image cache", "镜像缓存"), style = MaterialTheme.typography.bodyMedium)
                        Text(Meter.size(cache), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    if (busyJobs > 0) {
                        Text(s("Image cache is in use by %d running job(s).", "镜像缓存正被 %d 个进行中的任务使用。", busyJobs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    OutlinedButton(
                        onClick = {
                            if (live.clearImageCache()) {
                                cache = 0L
                            } else {
                                storageTick++
                            }
                        },
                        enabled = busyJobs == 0 && cache > 0,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        IconFrom(R.drawable.ic_delete, modifier = Modifier.width(18.dp).height(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Clear image cache", "清空镜像缓存"))
                    }
                    Text(
                        s("Cached archives can always be downloaded again. Containers are not affected.", "缓存里的压缩包随时可以重新下载，不会影响已创建的容器。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle(s("Running", "运行中"))
            SoftCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val n = live.running.size
                    Text(
                        if (n == 0) s("No container is running.", "当前没有容器在运行。")
                        else s("%d container(s) running. They keep running in the background with a notification.", "%d 个容器正在运行。它们会通过前台通知在后台保持运行。", n),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = { live.stopAll() },
                        enabled = n > 0,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                    ) {
                        IconFrom(R.drawable.ic_power_settings_new, modifier = Modifier.width(18.dp).height(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Stop all containers", "停止全部容器"))
                    }
                }
            }

            SectionTitle(s("More", "更多"))
            Surface(
                onClick = { open("welcome") },
                shape = RoundedCornerShape(24.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconFrom(R.drawable.ic_info, modifier = Modifier.width(22.dp).height(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s("Guide & important notes", "启动引导与重要说明"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(s("Images, storage, desktop and Android limits", "镜像来源、存储位置、桌面与安卓限制"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Surface(
                onClick = { open("about") },
                shape = RoundedCornerShape(24.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconFrom(R.drawable.ic_info, modifier = Modifier.width(22.dp).height(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s("About OpenLinux", "关于 OpenLinux"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(s("How it works, credits and licenses", "工作原理、致谢与许可协议"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
