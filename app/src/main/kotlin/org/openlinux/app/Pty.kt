package org.openlinux.app

/** JNI entry points from native/pty.cc: a child process attached to a pseudo-terminal of our own. */
object Pty {
    init { System.loadLibrary("olpty") }

    /** Returns the PTY master fd, or a negative errno. The child's pid is written to pid[0]. */
    external fun open(command: Array<String>, environment: Array<String>, cols: Int, rows: Int, pid: IntArray): Int
    external fun size(fd: Int, cols: Int, rows: Int)
    external fun reap(pid: Int)
    external fun hang(pid: Int)
}
