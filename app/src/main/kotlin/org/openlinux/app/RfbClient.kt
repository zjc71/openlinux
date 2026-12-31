package org.openlinux.app

import android.graphics.Bitmap
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * A deliberately small RFB (VNC) 3.8 client for the loopback desktop:
 * security type None, Raw encoding, 32-bit true colour.  It speaks to the x11vnc
 * instance OpenLinux starts on 127.0.0.1:5901, so it only has to support what
 * that server offers.
 */
class RfbClient(
    host: String,
    port: Int,
    val width: Int,
    val height: Int,
    onClosed: ((String?) -> Unit)? = null,
) {
    /** Invoked once when the connection ends unexpectedly (or after close()); replaceable at any time. */
    @Volatile var onClosed: ((String?) -> Unit)? = onClosed

    val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    /** Held while the framebuffer is written or drawn, so a frame is never read half-updated. */
    val lock = Any()

    private val pixels = IntArray(width * height)
    private val socket = Socket()
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    @Volatile private var open = true
    @Volatile private var pointerX = width / 2
    @Volatile private var pointerY = height / 2
    @Volatile private var rowBuffer = ByteArray(width * 4)

    /** All client-to-server messages are written off the main thread (touch/key events arrive there). */
    private val tx = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ol-rfb-tx").apply { isDaemon = true }
    }

    private fun send(block: () -> Unit) {
        if (!open) return
        try {
            tx.execute {
                if (!open) return@execute
                try {
                    synchronized(output) {
                        block()
                        output.flush()
                    }
                } catch (_: IOException) {}
            }
        } catch (_: Exception) {}
    }

    /** Called (from the RFB reader thread) after a framebuffer update has been drawn into [bitmap]. */
    @Volatile var onFrame: (() -> Unit)? = null

    init {
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), 2500)
            socket.soTimeout = 8000 // handshake only; readLoop waits indefinitely afterwards
            input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
            output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 8192))
            handshake()
            socket.soTimeout = 0
            Thread({ readLoop() }, "ol-rfb").apply { isDaemon = true; start() }
        } catch (e: Exception) {
            open = false
            runCatching { socket.close() }
            throw e
        }
    }

    private fun readString(): String {
        val n = input.readInt()
        if (n <= 0 || n > 1 shl 20) throw IOException("Bad string length $n")
        val b = ByteArray(n)
        input.readFully(b)
        return String(b, Charsets.UTF_8)
    }

    private fun handshake() {
        val version = ByteArray(12)
        input.readFully(version)
        val greeting = String(version, Charsets.US_ASCII)
        if (!greeting.startsWith("RFB ")) throw IOException("Not a VNC server")
        // Always speak 3.8; x11vnc and TigerVNC both accept it.
        output.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
        output.flush() // the server waits for our version before sending the security types

        val count = input.readUnsignedByte()
        if (count == 0) throw IOException("VNC refused: ${runCatching { readString() }.getOrDefault("")}")
        val types = ByteArray(count)
        input.readFully(types)
        val list = types.map { it.toInt() and 255 }
        if (1 !in list) {
            throw IOException(if (2 in list) "The VNC server asks for a password" else "Unsupported VNC security types $list")
        }
        output.writeByte(1) // security type None
        output.flush()
        val result = input.readInt()
        if (result != 0) throw IOException("VNC authentication failed: ${runCatching { readString() }.getOrDefault("")}")

        output.writeByte(1) // ClientInit: shared session
        output.flush() // the server waits for ClientInit before sending ServerInit
        val fbW = input.readUnsignedShort()
        val fbH = input.readUnsignedShort()
        val pf = ByteArray(16)
        input.readFully(pf)
        val nameLen = input.readInt()
        if (nameLen > 0 && nameLen < 1 shl 16) input.readFully(ByteArray(nameLen))
        if (fbW == 0 || fbH == 0) throw IOException("VNC server reported an empty framebuffer")

        // SetPixelFormat: 32 bpp, depth 24, little endian, true colour, B/G/R in memory.
        output.write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, 255.toByte(), 0, 255.toByte(), 0, 255.toByte(), 16, 8, 0, 0, 0, 0))
        // SetEncodings: Raw (0) only. A count is 16 bits, then one 32-bit encoding.
        output.write(byteArrayOf(2, 0, 0, 1, 0, 0, 0, 0))
        requestUpdate(incremental = false)
        output.flush()
    }

    private fun requestUpdate(incremental: Boolean) {
        synchronized(output) {
            output.writeByte(3)
            output.writeByte(if (incremental) 1 else 0)
            output.writeShort(0); output.writeShort(0)
            output.writeShort(width); output.writeShort(height)
            output.flush()
        }
    }

    private fun readLoop() {
        var why: String? = null
        try {
            while (open) {
                val type = input.readUnsignedByte()
                when (type) {
                    0 -> framebufferUpdate()
                    1 -> { // SetColourMapEntries
                        input.readUnsignedByte()
                        input.readUnsignedShort()
                        val n = input.readUnsignedShort()
                        val skip = ByteArray(n * 6)
                        input.readFully(skip)
                    }
                    2 -> { /* Bell */ }
                    3 -> { // ServerCutText
                        input.readFully(ByteArray(3))
                        val n = input.readInt()
                        if (n > 0) input.readFully(ByteArray(n))
                    }
                    else -> throw IOException("Unexpected RFB message $type")
                }
            }
        } catch (e: EOFException) {
            why = "The desktop closed the connection"
        } catch (e: Exception) {
            if (open) why = e.message ?: e.javaClass.simpleName
        } finally {
            val wasOpen = open
            open = false
            runCatching { tx.shutdownNow() }
            runCatching { socket.close() }
            if (wasOpen) onClosed?.invoke(why)
        }
    }

    private fun framebufferUpdate() {
        input.readUnsignedByte() // padding
        val rects = input.readUnsignedShort()
        for (i in 0 until rects) {
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            val w = input.readUnsignedShort()
            val h = input.readUnsignedShort()
            val enc = input.readInt()
            if (enc != 0) throw IOException("Unsupported VNC encoding $enc")
            if (w == 0 || h == 0) continue
            val stride = w * 4
            if (rowBuffer.size < stride) rowBuffer = ByteArray(stride)
            val row = rowBuffer
            for (yy in 0 until h) {
                input.readFully(row, 0, stride)
                val py = y + yy
                if (py >= height) continue
                val base = py * width
                for (xx in 0 until w) {
                    val px = x + xx
                    if (px >= width) break
                    val o = xx * 4
                    val b = row[o].toInt() and 255
                    val g = row[o + 1].toInt() and 255
                    val r = row[o + 2].toInt() and 255
                    pixels[base + px] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        synchronized(lock) { bitmap.setPixels(pixels, 0, width, 0, 0, width, height) }
        onFrame?.invoke()
        if (open) requestUpdate(incremental = true)
    }

    // ---------------------------------------------------------------- input

    fun pointer(buttonMask: Int, x: Int, y: Int) {
        if (!open) return
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        pointerX = cx; pointerY = cy
        send {
            output.writeByte(5)
            output.writeByte(buttonMask)
            output.writeShort(cx)
            output.writeShort(cy)
        }
    }

    fun click(mask: Int, x: Int = pointerX, y: Int = pointerY) {
        if (!open) return
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        pointerX = cx; pointerY = cy
        send {
            output.writeByte(5); output.writeByte(mask); output.writeShort(cx); output.writeShort(cy)
            output.writeByte(5); output.writeByte(0); output.writeShort(cx); output.writeShort(cy)
        }
    }

    fun wheel(up: Boolean) {
        if (!open) return
        val mask = if (up) 8 else 16
        val px = pointerX; val py = pointerY
        send {
            output.writeByte(5); output.writeByte(mask); output.writeShort(px); output.writeShort(py)
            output.writeByte(5); output.writeByte(0); output.writeShort(px); output.writeShort(py)
        }
    }

    fun key(keysym: Int, down: Boolean) {
        if (!open) return
        send {
            output.writeByte(4)
            output.writeByte(if (down) 1 else 0)
            output.writeShort(0)
            output.writeInt(keysym)
        }
    }

    /** Presses and releases one keysym, optionally wrapped in Ctrl and/or Alt. */
    fun tap(keysym: Int, ctrl: Boolean = false, alt: Boolean = false) {
        if (ctrl) key(KEY_CTRL_L, true)
        if (alt) key(KEY_ALT_L, true)
        key(keysym, true)
        key(keysym, false)
        if (alt) key(KEY_ALT_L, false)
        if (ctrl) key(KEY_CTRL_L, false)
    }

    fun close() {
        open = false
        runCatching { tx.shutdownNow() }
        runCatching { socket.close() }
    }

    companion object {
        const val KEY_BACKSPACE = 0xff08
        const val KEY_TAB = 0xff09
        const val KEY_RETURN = 0xff0d
        const val KEY_ESCAPE = 0xff1b
        const val KEY_HOME = 0xff50
        const val KEY_LEFT = 0xff51
        const val KEY_UP = 0xff52
        const val KEY_RIGHT = 0xff53
        const val KEY_DOWN = 0xff54
        const val KEY_PAGE_UP = 0xff55
        const val KEY_PAGE_DOWN = 0xff56
        const val KEY_END = 0xff57
        const val KEY_DELETE = 0xffff
        const val KEY_SHIFT_L = 0xffe1
        const val KEY_CTRL_L = 0xffe3
        const val KEY_ALT_L = 0xffe9

        /** X11 keysym for a typed character: Latin-1 is the code point, anything else uses the Unicode range. */
        fun keysym(ch: Char): Int = when {
            ch == '\n' || ch == '\r' -> KEY_RETURN
            ch == '\b' -> KEY_BACKSPACE
            ch == '\t' -> KEY_TAB
            ch.code == 27 -> KEY_ESCAPE
            ch.code in 0x20..0x7e || ch.code in 0xa0..0xff -> ch.code
            else -> 0x01000000 or ch.code
        }
    }
}
