/*
 * A terminal of the xterm kind. Adapted from Droidmony's shared Term.kt (AGPL-3.0),
 * trimmed to what shells, apt/apk/pacman and full-screen ncurses tools need.
 */
package openlinux

/** A terminal of the xterm kind, as far as shells and full-screen programs need it: feed it bytes, draw its rows. Not safe for threads: one lock around everything. */
class Term(cols: Int, rows: Int, private val answer: (String) -> Unit = {}) {
    /** A cell: the character (0: right half of a wide one), and its look: colours 0 to 255 or 0x1000000 + rgb, -1 for the usual one. */
    class Row(n: Int) {
        val ch = IntArray(n) { 32 }; val fg = IntArray(n) { -1 }; val bg = IntArray(n) { -1 }; val look = ByteArray(n)
        fun clear(from: Int, to: Int, b: Int) { for (i in from.coerceAtLeast(0) until to.coerceAtMost(ch.size)) { ch[i] = 32; fg[i] = -1; bg[i] = b; look[i] = 0 } }
        fun sized(n: Int): Row { val r = Row(n); for (i in 0 until minOf(n, ch.size)) { r.ch[i] = ch[i]; r.fg[i] = fg[i]; r.bg[i] = bg[i]; r.look[i] = look[i] }; return r }
        fun text() = buildString { for (c in ch) if (c >= 0x10000) { append((0xd800 + (c - 0x10000 shr 10)).toChar()); append((0xdc00 + (c - 0x10000 and 0x3ff)).toChar()) } else if (c != 0) append(c.toChar()) }.trimEnd()
    }

    var cols = cols; private set
    var rows = rows; private set
    private var screen = MutableList(rows) { Row(cols) }; private var other: MutableList<Row>? = null
    val history = ArrayDeque<Row>()
    var x = 0; private set
    var y = 0; private set
    var shown = true; private set
    /** Arrow keys send ESC O instead of ESC [. */
    var appKeys = false; private set
    /** Counts up with every change. */
    var version = 0L; private set
    private var top = 0; private var bottom = rows - 1; private var wrap = false; private var autowrap = true
    private var fg = -1; private var bg = -1; private var look = 0; private var kept = intArrayOf(0, 0, -1, -1, 0)
    private var state = 0; private val args = StringBuilder(); private var left = 0; private var code = 0; private var least = 0; private var osc = 0

    fun row(i: Int): Row = screen[i]
    fun text() = (history + screen).joinToString("\n") { it.text() }.trimEnd()

    fun resize(c: Int, r: Int) {
        if (c == cols && r == rows || c < 2 || r < 2) return
        fun fit(s: MutableList<Row>, main: Boolean): MutableList<Row> {
            val l = s.map { it.sized(c) }.toMutableList()
            while (l.size > r) { if (main && y >= r) { history.addLast(l.removeAt(0)); y-- } else l.removeAt(l.size - 1) }
            while (l.size < r) l.add(Row(c)); return l
        }
        screen = fit(screen, other == null); other = other?.let { fit(it, false) }
        cols = c; rows = r; top = 0; bottom = r - 1; x = x.coerceIn(0, c - 1); y = y.coerceIn(0, r - 1); wrap = false; version++
    }

    fun feed(b: ByteArray, n: Int = b.size) { for (i in 0 until n) byte(b[i].toInt() and 255); version++ }
    fun feed(s: String) = feed(s.encodeToByteArray())

    private fun byte(b: Int) {
        if (left > 0) { if (b and 0xc0 == 0x80) { code = code shl 6 or (b and 63); if (--left == 0) char(if (code < least || code in 0xd800..0xdfff || code > 0x10ffff) 0xfffd else code); return }; left = 0; char(0xfffd) }
        when {
            b < 0x80 -> char(b)
            b in 0xc2..0xdf -> { left = 1; code = b and 31; least = 0x80 }
            b in 0xe0..0xef -> { left = 2; code = b and 15; least = 0x800 }
            b in 0xf0..0xf4 -> { left = 3; code = b and 7; least = 0x10000 }
            else -> char(0xfffd)
        }
    }

    private fun char(c: Int) {
        if (state == 3) { if (c == 7 || c == 0x9c) state = 0 else if (c == 27) osc = 1 else if (osc == 1) { state = 0; osc = 0 }; return }
        if (c < 32 || c == 127) { control(c); return }
        when (state) {
            0 -> put(c)
            1 -> escape(c)
            2 -> if (c in 0x40..0x7e) { state = 0; csi(c.toChar()) } else if (args.length < 200) args.append(c.toChar())
            4 -> state = 0 // the character after ESC ( and its like: a set of characters
        }
    }

    private fun control(c: Int) { when (c) {
        27 -> state = 1
        8 -> { if (x > 0) x--; wrap = false }
        9 -> { x = minOf(cols - 1, (x / 8 + 1) * 8); wrap = false }
        10, 11, 12 -> down()
        13 -> { x = 0; wrap = false }
        24, 26 -> state = 0
    } }

    private fun escape(c: Int) {
        state = 0
        when (c.toChar()) {
            '[' -> { state = 2; args.clear() }
            ']', 'P', '_', '^', 'X' -> { state = 3; osc = 0 }
            '(', ')', '*', '+', '#', '%' -> state = 4
            '7' -> keep(); '8' -> back()
            'D' -> down(); 'E' -> { x = 0; down() }
            'M' -> if (y == top) scroll(-1, top) else if (y > 0) y--
            'c' -> { other = null; for (r in screen) r.clear(0, cols, -1); x = 0; y = 0; top = 0; bottom = rows - 1; fg = -1; bg = -1; look = 0; shown = true; autowrap = true; appKeys = false; wrap = false }
        }
    }

    private fun keep() { kept = intArrayOf(x, y, fg, bg, look) }
    private fun back() { x = kept[0].coerceIn(0, cols - 1); y = kept[1].coerceIn(0, rows - 1); fg = kept[2]; bg = kept[3]; look = kept[4]; wrap = false }
    private fun down() { wrap = false; if (y == bottom) scroll(1, top) else if (y < rows - 1) y++ }

    /** Moves the rows from `from` to the lower edge by n, up for n > 0. */
    private fun scroll(n: Int, from: Int) { repeat(minOf(kotlin.math.abs(n), bottom - from + 1)) {
        if (n > 0) { val r = screen.removeAt(from); if (from == 0 && top == 0 && other == null) { history.addLast(r); if (history.size > HISTORY) history.removeFirst() }; screen.add(bottom, Row(cols).also { it.clear(0, cols, bg) }) }
        else { screen.removeAt(bottom); screen.add(from, Row(cols).also { it.clear(0, cols, bg) }) }
    } }

    private fun put(c: Int) {
        val w = width(c); if (w == 0) return
        if (wrap || x + w > cols) { if (autowrap) { x = 0; down() } else x = cols - w; wrap = false }
        val r = screen[y]
        if (r.ch[x] == 0 && x > 0) r.ch[x - 1] = 32 // half of a wide one is no character
        if (x + w < cols && r.ch[x + w] == 0) r.ch[x + w] = 32
        for (i in 0 until w) { r.ch[x + i] = if (i == 0) c else 0; r.fg[x + i] = fg; r.bg[x + i] = bg; r.look[x + i] = look.toByte() }
        x += w; if (x >= cols) { x = cols - 1; wrap = true }
    }

    private fun csi(c: Char) {
        val q = args.startsWith("?"); if (args.isNotEmpty() && args[0] in "><=") { if (c == 'c' && args[0] == '>') answer("\u001b[>0;1;0c"); return }
        val a = args.toString().trimStart('?').split(';', ':').map { it.filter { d -> d.isDigit() }.take(6).toIntOrNull() ?: -1 }
        fun n(i: Int, or: Int = 1) = a.getOrElse(i) { -1 }.let { if (it < 0 || it == 0 && or == 1) or else it }
        val r = screen[y]
        when (c) {
            'A' -> { y = maxOf(if (y >= top) top else 0, y - n(0)) }; 'B', 'e' -> y = minOf(if (y <= bottom) bottom else rows - 1, y + n(0))
            'C', 'a' -> x = minOf(cols - 1, x + n(0)); 'D' -> x = maxOf(0, x - n(0))
            'E' -> { x = 0; y = minOf(rows - 1, y + n(0)) }; 'F' -> { x = 0; y = maxOf(0, y - n(0)) }
            'G', '`' -> x = minOf(cols, n(0)) - 1; 'd' -> y = minOf(rows, n(0)) - 1
            'H', 'f' -> { y = minOf(rows, n(0)) - 1; x = minOf(cols, n(1)) - 1 }
            'J' -> when (n(0, 0)) { 0 -> { r.clear(x, cols, bg); for (i in y + 1 until rows) screen[i].clear(0, cols, bg) }; 1 -> { r.clear(0, x + 1, bg); for (i in 0 until y) screen[i].clear(0, cols, bg) }; 2 -> for (s in screen) s.clear(0, cols, bg); 3 -> history.clear() }
            'K' -> when (n(0, 0)) { 0 -> r.clear(x, cols, bg); 1 -> r.clear(0, x + 1, bg); 2 -> r.clear(0, cols, bg) }
            'L' -> if (y in top..bottom) scroll(-n(0), y); 'M' -> if (y in top..bottom) repeat(minOf(n(0), rows)) { screen.removeAt(y); screen.add(bottom, Row(cols).also { it.clear(0, cols, bg) }) }
            'S' -> scroll(n(0), top); 'T' -> scroll(-n(0), top)
            'P', '@', 'X' -> { val k = minOf(n(0), cols - x); if (c == 'X') r.clear(x, x + k, bg) else { val o = r.sized(cols); val add = c == '@'; for (i in x until cols) { val f = if (add) i - k else i + k; if (f in x until cols) { r.ch[i] = o.ch[f]; r.fg[i] = o.fg[f]; r.bg[i] = o.bg[f]; r.look[i] = o.look[f] } else r.clear(i, i + 1, bg) } } }
            'r' -> if (!q) { val t = n(0) - 1; val b = minOf(rows, n(1, rows)) - 1; if (t < b) { top = t; bottom = b; x = 0; y = 0 } }
            'm' -> colours(a)
            's' -> keep(); 'u' -> back()
            'n' -> if (n(0, 0) == 6) answer("\u001b[${y + 1};${x + 1}R") else if (n(0, 0) == 5) answer("\u001b[0n")
            'c' -> answer("\u001b[?6c")
            'h', 'l' -> if (q) for (m in a) mode(m, c == 'h')
        }
        if (c != 'm') wrap = false
    }

    private fun mode(m: Int, on: Boolean) { when (m) {
        1 -> appKeys = on; 7 -> autowrap = on; 25 -> shown = on
        47, 1047, 1049 -> if (on && other == null) { if (m == 1049) { keep(); x = 0; y = 0; wrap = false }; other = screen; screen = MutableList(rows) { Row(cols) }; top = 0; bottom = rows - 1 } else if (!on) other?.let { screen = it; other = null; top = 0; bottom = rows - 1; if (m == 1049) back() }
    } }

    private fun colours(a: List<Int>) {
        var i = 0
        while (i < a.size) {
            val v = maxOf(0, a[i])
            when (v) {
                0 -> { fg = -1; bg = -1; look = 0 }
                1 -> look = look or BOLD; 2 -> look = look or DIM; 3 -> look = look or ITALIC; 4 -> look = look or UNDER; 7 -> look = look or SWAP
                22 -> look = look and (BOLD or DIM).inv(); 23 -> look = look and ITALIC.inv(); 24 -> look = look and UNDER.inv(); 27 -> look = look and SWAP.inv()
                in 30..37 -> fg = v - 30; 39 -> fg = -1; in 40..47 -> bg = v - 40; 49 -> bg = -1; in 90..97 -> fg = v - 82; in 100..107 -> bg = v - 92
                38, 48 -> { val k = a.getOrElse(i + 1) { 0 }; val col = if (k == 5 && i + 2 < a.size) { i += 2; a[i].coerceIn(0, 255) } else if (k == 2 && i + 4 < a.size) { val z = 0x1000000 or (a[i + 2].coerceIn(0, 255) shl 16) or (a[i + 3].coerceIn(0, 255) shl 8) or a[i + 4].coerceIn(0, 255); i += 4; z } else return; if (v == 38) fg = col else bg = col }
            }
            i++
        }
    }

    companion object {
        const val HISTORY = 3000; const val BOLD = 1; const val DIM = 2; const val ITALIC = 4; const val UNDER = 8; const val SWAP = 16
        private val table = intArrayOf(0x1d1b20, 0xe5484d, 0x46a758, 0xc99a00, 0x3e8bff, 0xb06bdb, 0x12a594, 0xd0d0d8, 0x7a7885, 0xff7b7f, 0x7bd88f, 0xffd65c, 0x7ab8ff, 0xd9a4ff, 0x5fd7cf, 0xffffff)
        /** The colour behind a number, as rgb. */
        fun rgb(c: Int): Int {
            if (c >= 0x1000000) return c and 0xffffff
            if (c < 16) return table[c]
            if (c >= 232) return (8 + 10 * (c - 232)) * 0x10101
            fun step(k: Int) = if (k == 0) 0 else 55 + 40 * k
            val v = c - 16; return (step(v / 36) shl 16) or (step(v / 6 % 6) shl 8) or step(v % 6)
        }
        /** Cells a character takes: 0 for marks that sit on the one before, 2 for East Asian ones and pictures. */
        fun width(c: Int): Int = when { c in 0x300..0x36f || c in 0x200b..0x200f || c in 0xfe00..0xfe0f || c in 0x20d0..0x20ff || c == 0x3099 || c == 0x309a -> 0
            c in 0x1100..0x115f || c in 0x2e80..0x303e || c in 0x3041..0xa4cf || c in 0xac00..0xd7a3 || c in 0xf900..0xfaff || c in 0xfe30..0xfe6f || c in 0xff00..0xff60 || c in 0xffe0..0xffe6 || c in 0x1f300..0x1f64f || c in 0x1f900..0x1f9ff || c in 0x20000..0x3fffd -> 2
            else -> 1 }
    }
}
