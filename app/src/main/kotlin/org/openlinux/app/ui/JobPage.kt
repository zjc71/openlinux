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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import openlinux.Meter
import org.openlinux.app.Job
import org.openlinux.app.JobState
import org.openlinux.app.R

@Composable
fun JobPage(job: Job, back: () -> Unit, open: (String) -> Unit) {
    val live = live()
    val scheme = MaterialTheme.colorScheme
    OlPage(
        title = job.title,
        subtitle = s("Container %s", "容器 %s", job.containerId),
        back = back,
    ) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (job.state) {
                JobState.RUNNING -> {
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(30.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    progress = { job.whole.coerceIn(0f, 1f) },
                                    modifier = Modifier.size(84.dp), strokeWidth = 8.dp,
                                    color = scheme.primary, trackColor = scheme.primary.copy(alpha = 0.18f),
                                )
                                Spacer(Modifier.width(22.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("${(job.whole * 100).toInt()}%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                    Text(stepName(job.steps.getOrElse(job.step) { "" }), style = MaterialTheme.typography.titleMedium)
                                    val sub = jobText(job).substringAfter(" · ", "")
                                    if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer.copy(alpha = 0.8f))
                                    job.left?.takeIf { it > 0 && job.step == 1 }?.let { left ->
                                        Text(s("%s left", "约剩 %s", Meter.remaining(left)), style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer.copy(alpha = 0.75f))
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                job.steps.forEachIndexed { i, key ->
                                    val done = i < job.step
                                    val active = i == job.step
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (done) scheme.primary else if (active) scheme.onPrimaryContainer else Color.Transparent,
                                            contentColor = if (done) scheme.onPrimary else scheme.onPrimaryContainer,
                                            border = if (!done && !active) androidx.compose.foundation.BorderStroke(1.5.dp, scheme.onPrimaryContainer.copy(alpha = 0.35f)) else null,
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                                Text(if (done) "✓" else "${i + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                            }
                                        }
                                        Text(
                                            stepName(key),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = scheme.onPrimaryContainer.copy(alpha = if (done || active) 1f else 0.55f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconFrom(R.drawable.ic_info, modifier = Modifier.size(20.dp))
                            Text(s("You can leave this page: the job keeps running and appears at the top of the container list.", "可以离开此页面：任务会继续在后台进行，并显示在容器列表顶部。"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        }
                    }
                    StopJobButton(job, Modifier.fillMaxWidth())
                }
                JobState.DONE -> {
                    val id = job.containerId
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(30.dp), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
                        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconFrom(R.drawable.ic_check_circle, modifier = Modifier.size(64.dp))
                            Text(s("Container ready", "容器创建完成"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(s("%s is installed and ready for its first boot.", "%s 已安装完成，可以首次启动。", job.title), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        }
                    }
                    Button(onClick = { open("terminal/$id") }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) {
                        IconFrom(R.drawable.ic_terminal, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Start terminal", "启动终端"))
                    }
                    if (openlinux.Editions.isPanel(job.edition)) {
                        FilledTonalButton(onClick = { open("desktop/$id") }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) {
                            IconFrom(R.drawable.ic_laptop_mac, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s("Open desktop (Panel edition)", "打开桌面（面板版）"))
                        }
                    }
                    FilledTonalButton(onClick = { open("container/$id") }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(s("Open container details", "查看容器详情"))
                    }
                    FilledTonalButton(onClick = { live.removeJob(job); back() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(s("Done", "完成"))
                    }
                }
                JobState.FAILED, JobState.STOPPED -> {
                    val failed = job.state == JobState.FAILED
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(30.dp), color = if (failed) scheme.errorContainer else scheme.surfaceContainerHigh, contentColor = if (failed) scheme.onErrorContainer else scheme.onSurface) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            IconFrom(if (failed) R.drawable.ic_error else R.drawable.ic_close, modifier = Modifier.size(56.dp))
                            Text(if (failed) s("Could not create the container", "无法创建容器") else s("Stopped", "已停止"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Text(
                                if (failed) (job.error ?: s("Unknown error", "未知错误")) else s("The partial container was removed. A downloaded archive part is kept so the next attempt can resume.", "临时目录已清理；已下载的部分归档会保留，下次尝试可断点续传。"),
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Button(onClick = { live.retry(job)?.let { open("job/${it.number}") } }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(18.dp)) {
                        IconFrom(R.drawable.ic_refresh, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Try again", "重试"))
                    }
                    FilledTonalButton(onClick = { live.removeJob(job); back() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(s("Close", "关闭"))
                    }
                }
            }
        }
    }
}

/** The stop button while a job runs. */
@Composable
fun StopJobButton(job: Job, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick = { job.stopRequested = true }, enabled = job.running && !job.stopRequested, modifier = modifier.height(52.dp), shape = RoundedCornerShape(18.dp)) {
        IconFrom(R.drawable.ic_close, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (job.stopRequested) s("Stopping…", "正在停止…") else s("Stop", "停止"))
    }
}
