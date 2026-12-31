package org.openlinux.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import openlinux.Settings
import openlinux.Term
import org.openlinux.app.R
import org.openlinux.app.Session

/**
 * Draws a [Term]'s screen with a monospace font, handles scrolling and turns every
 * soft/hardware key into terminal bytes. Adapted from Droidmony's ShellPage.kt (AGPL-3.0).
 */
@android.annotation.SuppressLint("ViewConstructor")
class TermView(c: Context) : View(c) {
    var session: Session? = null
    var ctrl = false
    var alt = false
    var used: () -> Unit = {}
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 13 * d }
    private val b = Paint()
    private var cw = p.measureText("M")
    private var ch = p.fontSpacing
    private var up = -p.ascent()
    private var back = 0
    private val pad = 10 * d

    init { isFocusable = true; isFocusableInTouchMode = true }

    fun size(sp: Float) {
        p.textSize = sp * d
        cw = p.measureText("M"); ch = p.fontSpacing; up = -p.ascent()
        fit(); invalidate()
    }

    private fun fit() {
        if (width > 0) session?.resize(((width - 2 * pad) / cw).toInt(), ((height - pad) / ch).toInt())
    }

    fun use(s: Session) {
        if (session !== s) { session = s; back = 0; fit() }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = fit()

    override fun onDraw(c: Canvas) {
        c.drawColor(BACK)
        val s = session ?: return
        synchronized(s.term) {
            val t = s.term
            back = back.coerceIn(0, t.history.size)
            for (r in 0 until t.rows) {
                val i = r - back
                val row = if (i >= 0) t.row(i) else t.history[t.history.size + i]
                val y = pad / 2 + r * ch
                var x = 0
                while (x < row.ch.size && x < t.cols) {
                    val g = row.ch[x]
                    val k = row.look[x].toInt()
                    val wide = if (Term.width(g) == 2) 2 else 1
                    var f = if (row.fg[x] < 0) FORE else Term.rgb(row.fg[x]) or (255 shl 24)
                    var h = if (row.bg[x] < 0) BACK else Term.rgb(row.bg[x]) or (255 shl 24)
                    if (k and Term.SWAP != 0) { val z = f; f = h; h = z }
                    val here = back == 0 && t.shown && r == t.y && x == t.x
                    if (here) { h = MARK; f = BACK }
                    if (h != BACK) { b.color = h; c.drawRect(pad + x * cw, y, pad + (x + wide) * cw + .5f, y + ch, b) }
                    if (g > 32) {
                        p.color = f
                        p.alpha = if (k and Term.DIM != 0) 150 else 255
                        p.isFakeBoldText = k and Term.BOLD != 0
                        p.textSkewX = if (k and Term.ITALIC != 0) -.2f else 0f
                        p.isUnderlineText = k and Term.UNDER != 0
                        c.drawText(String(Character.toChars(g)), pad + x * cw, y + up, p)
                    }
                    x += wide
                }
            }
        }
    }

    fun send(s: String) { back = 0; session?.write(s) }

    /** Letters from any keyboard, with the row's Ctrl and Alt. */
    fun typed(s: String) {
        if (s.isEmpty()) return
        var o = s.replace("\n", "\r")
        if (ctrl && o.length == 1) {
            val c = o[0].uppercaseChar()
            if (c in '@'..'_') o = (c.code and 31).toChar().toString() else if (c == ' ') o = "\u0000"
        }
        if (alt) o = "\u001b$o"
        if (ctrl || alt) { ctrl = false; alt = false; used() }
        send(o)
    }

    fun arrow(k: Char) = send((if (session?.term?.appKeys == true) "\u001bO" else "\u001b[") + k)

    fun keyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(o: EditorInfo): InputConnection {
        o.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        o.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, true) {
            override fun commitText(t: CharSequence, n: Int): Boolean {
                typed(t.toString()); editable?.clear(); return true
            }
            override fun finishComposingText(): Boolean {
                editable?.let { typed(it.toString()); it.clear() }; return true
            }
            override fun deleteSurroundingText(a: Int, z: Int): Boolean {
                if (editable.isNullOrEmpty()) repeat(maxOf(1, a)) { send("\u007f") } else super.deleteSurroundingText(a, z)
                return true
            }
            override fun sendKeyEvent(e: KeyEvent): Boolean {
                if (e.action == KeyEvent.ACTION_DOWN) onKeyDown(e.keyCode, e)
                return true
            }
        }
    }

    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        when (k) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> send("\r")
            KeyEvent.KEYCODE_DEL -> send("\u007f")
            KeyEvent.KEYCODE_FORWARD_DEL -> send("\u001b[3~")
            KeyEvent.KEYCODE_TAB -> send("\t")
            KeyEvent.KEYCODE_ESCAPE -> send("\u001b")
            KeyEvent.KEYCODE_DPAD_UP -> arrow('A')
            KeyEvent.KEYCODE_DPAD_DOWN -> arrow('B')
            KeyEvent.KEYCODE_DPAD_RIGHT -> arrow('C')
            KeyEvent.KEYCODE_DPAD_LEFT -> arrow('D')
            KeyEvent.KEYCODE_MOVE_HOME -> arrow('H')
            KeyEvent.KEYCODE_MOVE_END -> arrow('F')
            KeyEvent.KEYCODE_PAGE_UP -> send("\u001b[5~")
            KeyEvent.KEYCODE_PAGE_DOWN -> send("\u001b[6~")
            else -> {
                val u = e.getUnicodeChar(e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_LEFT_ON).inv())
                if (u == 0 || u and KeyCharacterMap.COMBINING_ACCENT != 0) return super.onKeyDown(k, e)
                if (e.isCtrlPressed) ctrl = true
                if (e.isAltPressed) alt = true
                typed(String(Character.toChars(u)))
            }
        }
        return true
    }

    private var hy = 0f
    private var hr = 0f
    private var moved = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { hy = e.y; hr = 0f; moved = false; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                hr += (e.y - hy) / ch; hy = e.y
                val n = hr.toInt()
                if (n != 0) { hr -= n; moved = true; back = maxOf(0, back + n); invalidate() }
            }
            MotionEvent.ACTION_UP -> if (!moved) { performClick(); keyboard() }
        }
        return true
    }

    companion object {
        const val BACK = 0xff141218.toInt()
        const val FORE = 0xffe6e0e9.toInt()
        const val MARK = 0xffd0bcff.toInt()
    }
}

@Composable
fun TerminalPage(id: String, back: () -> Unit) {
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
    val scheme = MaterialTheme.colorScheme
    val handler = remember { Handler(Looper.getMainLooper()) }
    var session by remember { mutableStateOf<Session?>(null) }
    var alive by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<TermView?>(null) }
    var fontSize by remember { mutableIntStateOf(live.store.app().number(Settings.TERM_SIZE, 13).coerceIn(9, 22)) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }

    fun attach(s: Session) {
        s.onChange = { view?.postInvalidate() }
        s.onDeath = {
            handler.post { alive = false }
            live.syncRunning(id)
        }
        alive = s.alive
    }

    fun start() {
        error = null
        try {
            val s = live.ensureTerminal(id)
            session = s
            attach(s)
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
            session = null
        }
    }

    LaunchedEffect(id) {
        val existing = live.terminalSession(id)
        if (existing != null) { session = existing; attach(existing) } else start()
    }
    DisposableEffect(id) {
        onDispose {
            // The shell stays alive in Live for the next visit; stop pushing screen updates to this page's view.
            session?.onChange = null
        }
    }

    fun restart() {
        live.stopTerminal(id)
        session?.onChange = null
        session = null
        ctrl = false; alt = false
        start()
    }

    OlPage(
        title = d.name,
        subtitle = s("Terminal · %s", "终端 · %s", d.display),
        back = back,
        actions = {
            IconButton(onClick = {
                fontSize = when (fontSize) { 13 -> 15; 15 -> 17; 17 -> 11; else -> 13 }
                view?.size(fontSize.toFloat())
                live.updatePrefs { it[Settings.TERM_SIZE] = fontSize.toString() }
            }) { Text("Aa", style = MaterialTheme.typography.titleMedium) }
            IconButton(onClick = {
                val s = session ?: return@IconButton
                val text = synchronized(s.term) { s.term.text() }
                ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("OpenLinux terminal", text))
            }) { IconFrom(R.drawable.ic_content_copy, s("Copy all", "复制全部")) }
            IconButton(onClick = { restart() }) { IconFrom(R.drawable.ic_restart_alt, s("New shell", "新开终端")) }
        },
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).imePadding()) {
            Surface(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                shape = RoundedCornerShape(22.dp),
                color = Color(TermView.BACK),
            ) {
                when {
                    error != null -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        IconFrom(R.drawable.ic_error, modifier = Modifier.width(44.dp).height(44.dp), contentDescription = null)
                        Spacer(Modifier.height(12.dp))
                        Text(s("Could not start the shell", "无法启动终端"), style = MaterialTheme.typography.titleMedium, color = Color(TermView.FORE))
                        Spacer(Modifier.height(6.dp))
                        Text(error ?: "", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB4AB), textAlign = TextAlign.Center)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { start() }) { Text(s("Try again", "重试")) }
                    }
                    session == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(color = Color(TermView.MARK))
                        Spacer(Modifier.height(12.dp))
                        Text(s("Starting %s…", "正在启动 %s…", d.shell), color = Color(TermView.FORE), style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> AndroidView(
                        factory = { c ->
                            TermView(c).also { v ->
                                view = v
                                v.size(fontSize.toFloat())
                                v.used = { ctrl = false; alt = false }
                            }
                        },
                        update = { v ->
                            v.ctrl = ctrl; v.alt = alt
                            session?.let { v.use(it) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            session?.let { s ->
                if (!alive) {
                    Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), shape = RoundedCornerShape(16.dp), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
                        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s("The shell has ended.", "终端已结束。"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            androidx.compose.material3.TextButton(onClick = { restart() }) { Text(s("New shell", "新开终端")) }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KeyChip("Esc", false) { view?.let { it.send("\u001b") } }
                    KeyChip("Tab", false) { view?.let { it.send("\t") } }
                    KeyChip("Ctrl", ctrl) { ctrl = !ctrl; view?.let { it.ctrl = ctrl; it.keyboard() } }
                    KeyChip("Alt", alt) { alt = !alt; view?.let { it.alt = alt; it.keyboard() } }
                    KeyChip("↑", false) { view?.let { it.arrow('A') } }
                    KeyChip("↓", false) { view?.let { it.arrow('B') } }
                    KeyChip("←", false) { view?.let { it.arrow('D') } }
                    KeyChip("→", false) { view?.let { it.arrow('C') } }
                    KeyChip("^C", false) { view?.let { it.send("\u0003") } }
                    KeyChip("|", false) { view?.let { it.send("|") } }
                    KeyChip("/", false) { view?.let { it.send("/") } }
                    KeyChip("-", false) { view?.let { it.send("-") } }
                    KeyChip("~", false) { view?.let { it.send("~") } }
                    KeyChip(s("Paste", "粘贴"), false) {
                        view?.let { v ->
                            ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.let { v.send(it.toString().replace("\n", "\r")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(12.dp),
    )
}
