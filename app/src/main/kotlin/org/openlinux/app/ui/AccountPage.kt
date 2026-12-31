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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import openlinux.Account
import openlinux.AccountNames
import openlinux.Editions
import openlinux.Meter
import org.openlinux.app.R

/**
 * Account and edition settings:
 *  - rename the active account,
 *  - pick the account default edition (Panel = desktop + terminal, Standard = terminal only),
 *  - create / switch / delete accounts,
 *  - see that each account owns its containers, image cache, preferences and shared folder.
 */
@Composable
fun AccountPage(back: () -> Unit) {
    val live = live()
    val scheme = MaterialTheme.colorScheme
    val current = live.account
    var nameDraft by remember(current.id) { mutableStateOf(current.name) }
    var notice by remember { mutableStateOf<String?>(null) }
    var newOpen by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newEdition by remember { mutableStateOf(Editions.PANEL) }
    var deleteTarget by remember { mutableStateOf<Account?>(null) }

    val cleaned = AccountNames.clean(nameDraft)
    val nameChanged = cleaned.isNotEmpty() && cleaned != current.name

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(s("Delete account “%s”?", "删除账户“%s”？", target.name)) },
            text = {
                Text(s("All containers, cached images, preferences and shared files of this account are removed from the phone. This cannot be undone.", "该账户下的所有容器、镜像缓存、偏好设置和共享文件都会从手机中删除，无法恢复。"))
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = live.deleteAccount(target.id)
                    deleteTarget = null
                    notice = if (ok) s("Account “%s” deleted.", "已删除账户“%s”。", target.name)
                    else s("The account could not be deleted (a task is running or it is the active account).", "无法删除该账户（有任务正在进行，或它是当前账户）。")
                }) { Text(s("Delete", "删除"), color = scheme.error, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s("Cancel", "取消")) } },
        )
    }

    if (newOpen) {
        AlertDialog(
            onDismissRequest = { newOpen = false },
            title = { Text(s("New account", "新建账户")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it.take(40) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(s("Account name", "账户名称")) },
                        placeholder = { Text(s("e.g. Work, Study, Home", "例如：工作、学习、家用")) },
                        shape = RoundedCornerShape(16.dp),
                    )
                    Text(s("Default edition", "默认版本"), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (e in Editions.all) {
                            FilterChip(
                                selected = newEdition == e,
                                onClick = { newEdition = e },
                                label = { Text(Editions.label(e, zh())) },
                            )
                        }
                    }
                    Text(Editions.detail(newEdition, zh()), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text(
                        s("The new account starts empty with its own containers, image cache and shared folder; the current account stays untouched.", "新账户从空白开始，拥有独立的容器、镜像缓存和共享文件夹，不会影响当前账户。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = AccountNames.valid(newName) && live.jobs.none { it.running },
                    onClick = {
                        val acc = live.newAccount(newName, newEdition)
                        if (acc == null) {
                            notice = s("A download or creation task is still running. Wait for it to finish or stop it first.", "还有下载/创建任务正在进行，请先等待完成或停止后再新建/切换账户。")
                            newOpen = false
                        } else {
                            val switched = live.switchAccount(acc.id)
                            notice = if (switched) s("Created and switched to “%s”.", "已创建并切换到“%s”。", acc.name)
                            else s("Account “%s” was created; switch to it from the list.", "账户“%s”已创建，可在列表中切换。", acc.name)
                            newOpen = false
                            newName = ""
                        }
                    },
                ) { Text(s("Create account", "创建账户"), fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { newOpen = false }) { Text(s("Cancel", "取消")) } },
        )
    }

    OlPage(
        title = s("Account & edition", "账户与版本"),
        subtitle = s("Names, editions and per-account data", "账户名称、版本选择与按账户管理数据"),
        back = back,
    ) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            notice?.let { msg ->
                Surface(shape = RoundedCornerShape(20.dp), color = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer) {
                    Text(msg, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }

            // ------------------------------------------------ active account: name
            SectionTitle(s("Active account", "当前账户"))
            SoftCard {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(current.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(shape = RoundedCornerShape(50), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
                            Text(Editions.label(current.edition, zh()), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        }
                    }
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it.take(40) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(s("Account name", "账户名称")) },
                        supportingText = {
                            Text(
                                if (cleaned.isEmpty()) s("Enter a name (1–%d characters).", "请输入账户名称（1–%d 个字符）。", AccountNames.MAX)
                                else s("Shown on the home page and stored with this account's data.", "显示在首页，并与该账户的数据关联保存。"),
                            )
                        },
                        isError = nameDraft.isNotEmpty() && cleaned.isEmpty(),
                        shape = RoundedCornerShape(16.dp),
                    )
                    Button(
                        onClick = {
                            live.updateAccount(current.copy(name = cleaned))
                            nameDraft = cleaned
                            notice = s("Account name saved.", "账户名称已保存。")
                        },
                        enabled = nameChanged,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(s("Save name", "保存名称"), fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s("Account ID", "账户 ID"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        SelectionContainer { Text(current.id, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s("Containers / image cache", "容器 / 镜像缓存"), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Text(
                            "${live.store.containerCountOf(current.id)} · ${Meter.size(live.store.cacheBytesOf(current.id))}",
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // ------------------------------------------------ edition selection
            SectionTitle(s("Edition", "版本选择"))
            for (e in Editions.all) {
                val selected = current.edition == e
                Card(
                    onClick = {
                        if (!selected) {
                            live.updateAccount(live.account.copy(edition = e))
                            notice = s("Edition set to %s for this account. New containers use it by default; existing containers keep their own edition.", "已将该账户的默认版本设为 %s。新建容器默认使用该版本，已有容器保持各自的版本。", Editions.label(e, zh()))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) scheme.primaryContainer else scheme.surfaceContainerLow,
                        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                    ),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconFrom(if (e == Editions.PANEL) R.drawable.ic_laptop_mac else R.drawable.ic_terminal, modifier = Modifier.size(24.dp).padding(top = 2.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(Editions.label(e, zh()), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(Editions.summary(e, zh()), style = MaterialTheme.typography.bodySmall, color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.9f) else scheme.onSurfaceVariant)
                            Text(Editions.detail(e, zh()), style = MaterialTheme.typography.bodySmall, color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant)
                        }
                        RadioButton(selected = selected, onClick = null)
                    }
                }
            }

            // ------------------------------------------------ all accounts
            SectionTitle(s("All accounts", "全部账户"))
            SoftCard {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (a in live.accounts) {
                        val isCurrent = a.id == current.id
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(a.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (isCurrent) {
                                        Surface(shape = RoundedCornerShape(50), color = scheme.primary, contentColor = scheme.onPrimary) {
                                            Text(s("Active", "当前"), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                Text(
                                    s("%s · %d container(s) · cache %s", "%s · %d 个容器 · 缓存 %s", Editions.label(a.edition, zh()), live.store.containerCountOf(a.id), Meter.size(live.store.cacheBytesOf(a.id))),
                                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                                )
                            }
                            if (!isCurrent) {
                                OutlinedButton(
                                    onClick = {
                                        if (live.switchAccount(a.id)) {
                                            notice = s("Switched to “%s”. Running containers of the previous account were stopped.", "已切换到“%s”，上一个账户正在运行的容器已停止。", a.name)
                                        } else {
                                            notice = s("A download or creation task is still running. Wait for it to finish or stop it before switching accounts.", "还有下载/创建任务正在进行，请先等待完成或停止后再切换账户。")
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                ) { Text(s("Switch", "切换")) }
                                IconButton(onClick = { deleteTarget = a }) {
                                    IconFrom(R.drawable.ic_delete, s("Delete account", "删除账户"))
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { newName = ""; newEdition = current.edition; newOpen = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        IconFrom(R.drawable.ic_add, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("New account", "新建账户"))
                    }
                }
            }

            // ------------------------------------------------ where data lives
            SectionTitle(s("How account data is kept", "数据如何按账户管理"))
            SoftCard {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        s("Every account has its own folder and its own data; nothing is mixed into one global local store. Each container also records the account and edition it was created with.", "每个账户都有独立目录和独立数据，不再混在一份全局本地存储里；每个容器也会记录所属账户和创建时的版本。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                    InfoRow(s("Containers & rootfs", "容器与 rootfs"), s("files/accounts/<account>/containers/<id>/", "files/accounts/<账户>/containers/<id>/"))
                    InfoRow(s("Preferences", "偏好设置"), s("files/accounts/<account>/app.conf", "files/accounts/<账户>/app.conf"))
                    InfoRow(s("Image cache", "镜像缓存"), s("cache/accounts/<account>/images/", "cache/accounts/<账户>/images/"))
                    InfoRow(s("Shared folder (/sdcard)", "共享文件夹（/sdcard）"), s("Android/data/org.openlinux.app/files/accounts/<account>/shared/", "Android/data/org.openlinux.app/files/accounts/<账户>/shared/"))
                    SelectionContainer {
                        Text(live.store.accountsDir.absolutePath + "/" + current.id, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                    Text(
                        s("Switching accounts stops running containers of the previous account. Downloads and creation tasks must finish or be stopped first. Downloads always stay Wi-Fi only in every account.", "切换账户会停止上一个账户正在运行的容器；有下载/创建任务时需先完成或停止。所有账户下的下载都始终只允许 Wi-Fi。"),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer { Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
    }
}
