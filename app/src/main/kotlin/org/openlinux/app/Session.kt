package org.openlinux.app

import android.os.ParcelFileDescriptor
import openlinux.Term
import java.io.Closeable
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One Linux program (usually PRoot) running on a PTY. Its bytes go both into a [Term]
 * (for the terminal page) and, optionally, to a raw text sink (for install logs).
 * The reader thread owns feeding the terminal and detecting exit.
 */
class Session(
    command: List<String>,
    environment: Map<String, String>,
    cols: Int,
    rows: Int,
    private val onOutput: ((String) -> Unit)? = null,
) : Closeable {
    val term = Term(cols, rows) { write(it) }
    private val pid = IntArray(1)
    private val file: ParcelFileDescriptor
    private val out: FileOutputStream
    private val done = CountDownLatch(1)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "ol-pty-writer").apply { isDaemon = true } }

    /** Called from the reader thread whenever the screen changes (a new chunk arrived or the program ended). */
    @Volatile var onChange: (() -> Unit)? = null

    /** Called from the reader thread once the process has been reaped. */
    @Volatile var onDeath: (() -> Unit)? = null

    @Volatile var alive = true
        private set

    @Volatile var exitCode: Int? = null
        private set

    init {
        val fd = Pty.open(command.toTypedArray(), environment.map { "${it.key}=${it.value}" }.toTypedArray(), cols, rows, pid)
        if (fd < 0) throw IOException("Cannot open a terminal (error ${-fd})")
        file = ParcelFileDescriptor.adoptFd(fd)
        out = FileOutputStream(file.fileDescriptor)
        Thread({
            val buffer = ByteArray(16384)
            try {
                FileInputStream(file.fileDescriptor).use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        synchronized(term) { term.feed(buffer, n) }
                        onOutput?.let { sink -> runCatching { sink.invoke(String(buffer, 0, n, StandardCharsets.UTF_8)) } }
                        onChange?.invoke()
                    }
                }
            } catch (_: IOException) {
                // The master side closes with EIO when the last slave fd goes away; that is a normal exit.
            } finally {
                alive = false
                try { Pty.reap(pid[0]) } catch (_: Throwable) {}
                try { file.close() } catch (_: IOException) {}
                done.countDown()
                onChange?.invoke()
                onDeath?.invoke()
            }
        }, "ol-pty-${pid[0]}").apply { isDaemon = true }.start()
    }

    fun write(s: String) {
        if (!alive || s.isEmpty()) return
        writer.execute {
            try { out.write(s.toByteArray(StandardCharsets.UTF_8)); out.flush() } catch (_: IOException) {}
        }
    }

    fun resize(c: Int, r: Int) {
        if (c < 2 || r < 2) return
        synchronized(term) {
            if (term.cols == c && term.rows == r) return
            term.resize(c, r)
        }
        if (alive) try { Pty.size(file.fd, c, r) } catch (_: Throwable) {}
        onChange?.invoke()
    }

    /** Waits until the process has ended. Blocking; call from a worker thread. */
    fun await(timeoutMs: Long = Long.MAX_VALUE): Boolean = done.await(timeoutMs, TimeUnit.MILLISECONDS)

    override fun close() {
        if (alive) {
            try { Pty.hang(pid[0]) } catch (_: Throwable) {}
        }
        writer.shutdown()
    }
}
