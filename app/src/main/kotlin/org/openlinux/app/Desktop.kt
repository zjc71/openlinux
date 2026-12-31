package org.openlinux.app

import android.os.Handler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class DesktopPhase { IDLE, INSTALLING, STARTING, RUNNING, FAILED, STOPPED }

/** Everything the desktop page needs to know about one container's X11 session. */
class DesktopRuntime(val id: String) {
    var phase by mutableStateOf(DesktopPhase.IDLE)

    /** True once the Xvfb/x11vnc/openbox packages have been installed (marker inside the rootfs). */
    var ready by mutableStateOf(false)

    /** Tail of the package manager or X11 startup output. */
    var log by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var client by mutableStateOf<RfbClient?>(null)

    var session: Session? = null
    var setupSession: Session? = null

    private val logLock = Any()
    private val buffer = StringBuilder()

    fun clearLog() {
        synchronized(logLock) { buffer.setLength(0) }
        log = ""
    }

    /** Called from PTY reader threads; keeps the last ~24 KB and publishes it on the main thread. */
    fun appendLog(chunk: String, main: Handler) {
        synchronized(logLock) {
            buffer.append(chunk)
            if (buffer.length > 24_000) buffer.delete(0, buffer.length - 20_000)
        }
        main.post { log = synchronized(logLock) { buffer.toString() } }
    }
}
