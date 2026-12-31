package org.openlinux.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import openlinux.Settings
import org.openlinux.app.ui.AboutPage
import org.openlinux.app.ui.AccountPage
import org.openlinux.app.ui.ContainerPage
import org.openlinux.app.ui.ContainersPage
import org.openlinux.app.ui.CreatePage
import org.openlinux.app.ui.DesktopPage
import org.openlinux.app.ui.JobPage
import org.openlinux.app.ui.LocalLive
import org.openlinux.app.ui.OlPage
import org.openlinux.app.ui.OpenLinuxTheme
import org.openlinux.app.ui.SettingsPage
import org.openlinux.app.ui.TerminalPage
import org.openlinux.app.ui.WelcomePage
import org.openlinux.app.ui.s

class Home : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val live = Live.get(this)
        // Android 13+ needs the runtime permission before the "running" notification can be shown.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
        }
        setContent {
            CompositionLocalProvider(LocalLive provides live) {
                OpenLinuxTheme { App() }
            }
        }
    }
}

/** Tiny stack-based router: routes are plain strings such as "container/ab12". */
@Composable
private fun App() {
    val live = LocalLive.current
    var onboarded by remember { mutableStateOf(live.store.global().on(Settings.ONBOARDED)) }
    val stack = remember { mutableStateListOf(if (onboarded) "home" else "welcome") }
    val route = stack.last()

    fun go(next: String) {
        if (next == route) return
        // Retrying a job or opening a container from the job page replaces that page instead of stacking.
        if (next.startsWith("job/") && route.startsWith("job/")) stack[stack.lastIndex] = next
        else if (next.startsWith("container/") && (route.startsWith("job/") || route.startsWith("new"))) stack[stack.lastIndex] = next
        else stack.add(next)
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    BackHandler(enabled = stack.size > 1) { back() }

    when {
        route == "home" -> ContainersPage(open = ::go)

        route == "welcome" -> WelcomePage(
            allowBack = stack.size > 1,
            back = ::back,
            openAccount = { go("account") },
            done = {
                live.updateGlobal { it[Settings.ONBOARDED] = "1" }
                onboarded = true
                stack.clear()
                stack.add("home")
            },
        )

        route == "account" -> AccountPage(back = ::back)

        route == "new" -> CreatePage(back = ::back, onCreated = { job -> go("job/${job.number}") })

        route == "settings" -> SettingsPage(back = ::back, open = ::go)

        route == "about" -> AboutPage(back = ::back)

        route.startsWith("job/") -> {
            val number = route.removePrefix("job/").toIntOrNull()
            val job = live.jobs.firstOrNull { it.number == number }
            if (job == null) NotFound { back() }
            else JobPage(job, back = ::back, open = ::go)
        }

        route.startsWith("container/") -> ContainerPage(route.removePrefix("container/"), back = ::back, open = ::go)

        route.startsWith("terminal/") -> TerminalPage(route.removePrefix("terminal/"), back = ::back)

        route.startsWith("desktop/") -> DesktopPage(route.removePrefix("desktop/"), back = ::back)

        else -> NotFound { back() }
    }
}

@Composable
private fun NotFound(back: () -> Unit) {
    OlPage(title = s("Not found", "页面不存在"), back = back) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(s("This page is no longer available.", "此页面已不存在。"), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            Button(onClick = back) { Text(s("Go back", "返回")) }
        }
    }
}
