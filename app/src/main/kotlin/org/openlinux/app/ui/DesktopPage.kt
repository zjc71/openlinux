package org.openlinux.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import openlinux.Editions
import openlinux.Launch
import org.openlinux.app.DesktopPhase
import org.openlinux.app.R
import org.openlinux.app.RfbClient
import kotlin.math.hypot
import kotlin.math.min

/**
 * Shows the remote framebuffer and turns touches into RFB pointer events:
 * tap = left click, long press = right click, drag = left-button drag.
 * Adapted from the input approach of Droidmony's keyboard/touch pages (AGPL-3.0).
 */
class VncView(context: Context) : View(context) {
    var client: RfbClient? = null
        set(value) {
            field?.let { old -> if (old.onFrame != null) old.onFrame = null }
            field = value
            value?.onFrame = { postInvalidate() }
            updateGeometry(width, height)
            invalidate()
        }

    /** Ctrl/Alt toggled on the on-screen chip also apply to a hardware keyboard. */
    var holdCtrl = false
    var holdAlt = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private var scale = 0f
    private var offX = 0f
    private var offY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var longFired = false
    private var longPress: Runnable? = null

    init { isFocusable = true; isFocusableInTouchMode = true }

    private fun updateGeometry(w: Int, h: Int) {
        val c = client ?: return
        if (w <= 0 || h <= 0) return
        val k = min(w.toFloat() / c.width, h.toFloat() / c.height)
        val dw = c.width * k
        val dh = c.height * k
        scale = k
        offX = (w - dw) / 2f
        offY = (h - dh) / 2f
        dst.set(offX, offY, offX + dw, offY + dh)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = updateGeometry(w, h)

    private fun frameCoord(x: Float, y: Float): Pair<Int, Int> {
        val c = client ?: return 0 to 0
        if (scale <= 0f) return 0 to 0
        val fx = ((x - offX) / scale).toInt().coerceIn(0, c.width - 1)
        val fy = ((y - offY) / scale).toInt().coerceIn(0, c.height - 1)
        return fx to fy
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(AColor.BLACK)
        val c = client ?: return
        if (scale <= 0f) updateGeometry(width, height)
        synchronized(c.lock) { canvas.drawBitmap(c.bitmap, null, dst, paint) }
    }

    fun wheel(up: Boolean) { client?.wheel(up) }

    fun rightClick() {
        val c = client ?: return
        val (fx, fy) = frameCoord(lastX.takeIf { it > 0f } ?: (width / 2f), lastY.takeIf { it > 0f } ?: (height / 2f))
        c.click(4, fx, fy)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val c = client ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                requestFocus()
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                dragging = false; longFired = false
                val r = Runnable {
                    if (!dragging && !longFired) {
                        longFired = true
                        val (fx, fy) = frameCoord(lastX, lastY)
                        c.click(4, fx, fy)
                    }
                }
                longPress = r
                postDelayed(r, 450)
            }
            MotionEvent.ACTION_MOVE -> {
                lastX = e.x; lastY = e.y
                if (!dragging && !longFired && hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > slop) {
                    dragging = true
                    longPress?.let { removeCallbacks(it) }
                }
                if (dragging) {
                    val (fx, fy) = frameCoord(lastX, lastY)
                    c.pointer(1, fx, fy)
                }
            }
            MotionEvent.ACTION_UP -> {
                longPress?.let { removeCallbacks(it) }
                val (fx, fy) = frameCoord(lastX, lastY)
                if (dragging) c.pointer(0, fx, fy)
                else if (!longFired) c.click(1, fx, fy)
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                longPress?.let { removeCallbacks(it) }
                if (dragging) {
                    val (fx, fy) = frameCoord(lastX, lastY)
                    c.pointer(0, fx, fy)
                }
                dragging = false
            }
        }
        return true
    }

    private fun keySymFor(code: Int, e: KeyEvent): Int? = when (code) {
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> RfbClient.KEY_RETURN
        KeyEvent.KEYCODE_DEL -> RfbClient.KEY_BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> RfbClient.KEY_DELETE
        KeyEvent.KEYCODE_TAB -> RfbClient.KEY_TAB
        KeyEvent.KEYCODE_ESCAPE -> RfbClient.KEY_ESCAPE
        KeyEvent.KEYCODE_DPAD_UP -> RfbClient.KEY_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> RfbClient.KEY_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> RfbClient.KEY_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> RfbClient.KEY_RIGHT
        KeyEvent.KEYCODE_MOVE_HOME -> RfbClient.KEY_HOME
        KeyEvent.KEYCODE_MOVE_END -> RfbClient.KEY_END
        KeyEvent.KEYCODE_PAGE_UP -> RfbClient.KEY_PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> RfbClient.KEY_PAGE_DOWN
        else -> {
            val u = e.getUnicodeChar(0)
            if (u == 0) null else RfbClient.keysym(u.toChar())
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val c = client ?: return super.onKeyDown(keyCode, event)
        val sym = keySymFor(keyCode, event) ?: return super.onKeyDown(keyCode, event)
        if (event.isCtrlPressed || holdCtrl) c.key(RfbClient.KEY_CTRL_L, true)
        if (event.isAltPressed || holdAlt) c.key(RfbClient.KEY_ALT_L, true)
        c.key(sym, true)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val c = client ?: return super.onKeyUp(keyCode, event)
        val sym = keySymFor(keyCode, event) ?: return super.onKeyUp(keyCode, event)
        c.key(sym, false)
        if (event.isAltPressed || holdAlt) c.key(RfbClient.KEY_ALT_L, false)
        if (event.isCtrlPressed || holdCtrl) c.key(RfbClient.KEY_CTRL_L, false)
        return true
    }
}

private const val ZW = "\u200b"

@Composable
fun DesktopPage(id: String, back: () -> Unit) {
    val live = live()
    val ctx = LocalContext.current
    val d = live.device(id)
    if (d == null) {
        OlPage(title = s("Container missing", "容器不存在"), back = back) { p ->
            Column(Modifier.fillMaxSize().padding(p), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(s("This container no longer exists.", "该容器已不存在。"))
                Spacer(Modifier.height(12.dp))
                Button(onClick = back) { Text(s("Go back", "返回")) }
            }
        }
        return
    }
    if (!d.panel) {
        OlPage(title = d.name, subtitle = s("Desktop · not included", "桌面 · 普通版不包含"), back = back) { p ->
            Column(Modifier.fillMaxSize().padding(p).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconFrom(R.drawable.ic_terminal, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(12.dp))
                Text(s("This container is the Standard edition", "该容器是普通版"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    s("Standard edition containers are terminal only and do not include the desktop panel. Create a new container with the Panel edition if you want the desktop.", "普通版容器仅提供终端，不含桌面面板。如需桌面，请新建容器时选择“面板版”。"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = back, shape = RoundedCornerShape(16.dp)) { Text(s("Go back", "返回")) }
            }
        }
        return
    }
    val rt = remember(id) { live.desktop(id) }
    LaunchedEffect(id) { live.onDesktopPageOpened(id) }
    val scheme = MaterialTheme.colorScheme
    var vncView by remember { mutableStateOf<VncView?>(null) }
    var keyboardOpen by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(ZW) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun resetMods() { ctrl = false; alt = false }
    fun special(sym: Int) {
        val c = rt.client ?: return
        c.tap(sym, ctrl = ctrl, alt = alt)
        resetMods()
    }
    fun typed(text: String) {
        val c = rt.client ?: return
        for (ch in text) {
            c.tap(RfbClient.keysym(ch), ctrl = ctrl, alt = alt)
            resetMods()
        }
    }
    fun inputChanged(new: String) {
        val c = rt.client ?: return
        if (new.isEmpty()) { c.tap(RfbClient.KEY_BACKSPACE, ctrl = ctrl, alt = alt); resetMods(); field = ZW; return }
        val clean = new.removePrefix(ZW)
        val old = field.removePrefix(ZW)
        when {
            clean.startsWith(old) -> typed(clean.substring(old.length))
            old.startsWith(clean) -> repeat(old.length - clean.length) { c.tap(RfbClient.KEY_BACKSPACE) }
            else -> typed(clean) // the field was replaced as a whole
        }
        field = ZW + clean
    }

    LaunchedEffect(keyboardOpen) {
        if (keyboardOpen) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    OlPage(
        title = d.name,
        subtitle = s("Desktop · Xvfb + x11vnc", "桌面 · Xvfb + x11vnc"),
        back = back,
        actions = {
            if (rt.phase == DesktopPhase.RUNNING || rt.phase == DesktopPhase.STARTING) {
                IconButton(onClick = { live.stopDesktop(id) }) { IconFrom(R.drawable.ic_power_settings_new, s("Stop desktop", "停止桌面")) }
            }
        },
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).imePadding()) {
            when (rt.phase) {
                DesktopPhase.IDLE -> SetupDesktop(id, d.display, d.family, live.desktopBundledAvailable(d)) { live.startDesktopSetup(id) }
                DesktopPhase.INSTALLING -> ProgressScreen(
                    title = s("Installing desktop components…", "正在安装桌面组件…"),
                    subtitle = if (live.desktopBundledAvailable(d)) s("Unpacking the desktop packages bundled with OpenLinux — no network needed.", "正在从应用内预置的桌面组件离线安装，不消耗流量。")
                    else s("Xvfb, x11vnc, JWM/Openbox and xterm are being installed with %s.", "正在使用 %s 安装 Xvfb、x11vnc、JWM/Openbox 和 xterm。", d.family),
                    log = rt.log,
                    offline = live.desktopBundledAvailable(d),
                )
                DesktopPhase.STARTING -> ProgressScreen(
                    title = s("Starting the desktop…", "正在启动桌面…"),
                    subtitle = s("Xvfb and x11vnc are starting; the viewer connects as soon as port 5901 is ready.", "正在启动 Xvfb 与 x11vnc，5901 端口就绪后会自动连接。"),
                    log = rt.log,
                )
                DesktopPhase.RUNNING -> {
                    val c = rt.client
                    if (c == null) {
                        ProgressScreen(s("Connecting…", "正在连接…"), "", rt.log)
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            AndroidView(
                                factory = { cx -> VncView(cx).also { vncView = it } },
                                update = { v ->
                                    if (v.client !== rt.client) v.client = rt.client
                                    v.holdCtrl = ctrl; v.holdAlt = alt
                                },
                                onRelease = { v -> v.client = null },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            s("Tap = left click · long press = right click · drag = move with left button", "点按 = 左键 · 长按 = 右键 · 拖动 = 按住左键移动"),
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), textAlign = TextAlign.Center,
                        )
                        if (keyboardOpen) {
                            Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp), shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainerHigh, tonalElevation = 2.dp) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = field, onValueChange = { inputChanged(it) },
                                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                                        singleLine = true,
                                        label = { Text(s("Type here — keys go to the desktop", "在这里输入，按键会发送到桌面")) },
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(ctrl, { ctrl = !ctrl; vncView?.holdCtrl = ctrl }, { Text("Ctrl") }, shape = RoundedCornerShape(12.dp))
                                        FilterChip(alt, { alt = !alt; vncView?.holdAlt = alt }, { Text("Alt") }, shape = RoundedCornerShape(12.dp))
                                        SmallKey("Esc") { special(RfbClient.KEY_ESCAPE) }
                                        SmallKey("Tab") { special(RfbClient.KEY_TAB) }
                                        SmallKey("Enter") { special(RfbClient.KEY_RETURN) }
                                        SmallKey("Bksp") { special(RfbClient.KEY_BACKSPACE) }
                                        SmallKey("←") { special(RfbClient.KEY_LEFT) }
                                        SmallKey("↑") { special(RfbClient.KEY_UP) }
                                        SmallKey("↓") { special(RfbClient.KEY_DOWN) }
                                        SmallKey("→") { special(RfbClient.KEY_RIGHT) }
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = keyboardOpen,
                                onClick = {
                                    keyboardOpen = !keyboardOpen
                                    if (!keyboardOpen) { field = ZW; resetMods(); keyboard?.hide() }
                                },
                                label = { Text(s("Keyboard", "键盘")) },
                                leadingIcon = { IconFrom(R.drawable.ic_keyboard, modifier = Modifier.size(16.dp)) },
                                shape = RoundedCornerShape(12.dp),
                            )
                            FilledTonalButton(onClick = { vncView?.rightClick() }, shape = RoundedCornerShape(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text(s("Right click", "右键")) }
                            FilledTonalButton(onClick = { vncView?.wheel(true) }, shape = RoundedCornerShape(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 6.dp)) { Text(s("Scroll ↑", "滚轮 ↑")) }
                            FilledTonalButton(onClick = { vncView?.wheel(false) }, shape = RoundedCornerShape(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 6.dp)) { Text(s("Scroll ↓", "滚轮 ↓")) }
                        }
                    }
                }
                DesktopPhase.FAILED -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconFrom(R.drawable.ic_error, modifier = Modifier.size(44.dp))
                            Text(s("The desktop could not start", "桌面无法启动"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(rt.error ?: s("Unknown error", "未知错误"), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        }
                    }
                    if (rt.log.isNotBlank()) LogSurface(rt.log, Modifier.fillMaxWidth().heightIn(max = 260.dp))
                    if (rt.ready) {
                        Button(onClick = { live.startDesktop(id) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                            IconFrom(R.drawable.ic_play_arrow, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s("Start desktop again", "重新启动桌面"))
                        }
                    }
                    FilledTonalButton(onClick = { live.startDesktopSetup(id) }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        IconFrom(R.drawable.ic_download, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (rt.ready) s("Reinstall desktop components", "重新安装桌面组件") else s("Install desktop components again", "重新安装桌面组件"))
                    }
                }
                DesktopPhase.STOPPED -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    IconFrom(R.drawable.ic_laptop_mac, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(s("Desktop stopped", "桌面已停止"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(s("The X server and VNC bridge are no longer running.", "X 服务器和 VNC 桥接已经停止。"), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { live.startDesktop(id) }, enabled = rt.ready, shape = RoundedCornerShape(16.dp)) {
                        IconFrom(R.drawable.ic_play_arrow, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s("Start desktop", "启动桌面"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallKey(label: String, action: () -> Unit) {
    FilledTonalButton(onClick = action, shape = RoundedCornerShape(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LogSurface(log: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        SelectionContainer {
            Text(
                log.trimEnd(),
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
                fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProgressScreen(title: String, subtitle: String, log: String, offline: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 4.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        if (log.isNotBlank()) LogSurface(log, Modifier.fillMaxWidth().weight(1f))
        else Spacer(Modifier.weight(1f))
        Text(
            if (offline) s("This may take a minute on the first run. Everything is installed from the packages inside the app — no mobile data is used.", "首次运行可能需要一两分钟。全部从应用内预置的软件包离线安装，不消耗移动数据。")
            else s("This may take a few minutes on the first run; the package manager is downloading packages.", "首次运行可能需要几分钟，包管理器正在下载并安装软件包。"),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SetupDesktop(id: String, display: String, family: String, bundled: Boolean, install: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val packages = Launch.desktopPackages(family) ?: "xvfb x11vnc openbox xterm jwm"
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(shape = RoundedCornerShape(28.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                IconFrom(R.drawable.ic_laptop_mac, modifier = Modifier.size(56.dp))
                Text(s("A lightweight desktop inside your container", "在容器里运行轻量级桌面"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(
                    s("OpenLinux can install a small X11 desktop into %s: a virtual screen, a VNC bridge reachable only from this app, the JWM window manager with a taskbar and Start menu (Openbox as fallback) and xterm. The built-in viewer then shows it right here.", "OpenLinux 可以在 %s 中安装一套轻量 X11 桌面：虚拟屏幕、只对本应用开放的 VNC 桥接、带任务栏和开始菜单的 JWM 窗口管理器（无 JWM 时回退到 Openbox）以及 xterm，然后由内置的 VNC 查看器直接显示。", display),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
            }
        }
        Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s("What will be installed", "将安装的组件"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(packages, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                if (bundled) {
                    Surface(shape = RoundedCornerShape(16.dp), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
                        Text(
                            s("Bundled packages: this container's desktop is installed offline from the packages inside the app. No mobile data or Wi-Fi is used. It takes about 310 MB of container storage.", "预置组件：该容器的桌面将直接从应用内预置的软件包离线安装，不消耗移动数据或 Wi-Fi 流量，约占用 310 MB 容器空间。"),
                            Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    Surface(shape = RoundedCornerShape(16.dp), color = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer) {
                        Text(
                            s("Online install: for this distribution the desktop is installed with %s inside the container and needs internet (about 100–250 MB). It only runs over Wi-Fi; on mobile data it is blocked and pauses for Wi-Fi.", "联网安装：该发行版需要在容器内用 %s 在线安装桌面（约 100–250 MB 流量）。仅允许在 Wi-Fi 下进行；使用移动数据时会拦截并等待 Wi-Fi，绝不会消耗移动流量。", family),
                            Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(
                    s("After installation you can keep adding programs (for example `sudo apt install xfce4`) in the terminal; they appear on this screen too.", "安装完成后还可以在终端里继续安装其他桌面或程序（如 xfce4），它们同样会显示在这个画面中。"),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        }
        Button(onClick = install, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) {
            IconFrom(R.drawable.ic_download, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (bundled) s("Install bundled desktop (offline)", "离线安装预置桌面组件") else s("Install desktop components", "安装桌面组件"), fontWeight = FontWeight.SemiBold)
        }
        Text(
            s("The desktop listens on 127.0.0.1:5901 only; no password is needed because nothing outside the phone can reach it. Only one desktop runs at a time.", "桌面只监听 127.0.0.1:5901，无需密码（手机外部无法访问）。同一时间只运行一个桌面。"),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}
