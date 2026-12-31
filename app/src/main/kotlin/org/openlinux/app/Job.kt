package org.openlinux.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import openlinux.ImageOffer

enum class JobState { RUNNING, DONE, FAILED, STOPPED }

/** Where a container's filesystem comes from; kept so a stopped or failed job can be retried. */
sealed class Source {
    data class Offer(val offerId: String) : Source()
    data class Url(val url: String) : Source()
    data class Local(val uri: String, val fileName: String, val size: Long) : Source()
}

/**
 * One container being prepared: download or copy the archive, unpack it, write metadata.
 * The four steps are the same for every source:
 *   0 prepare, 1 get image, 2 unpack, 3 configure.
 */
class Job(
    val number: Int,
    val title: String,
    val source: Source,
    val offer: ImageOffer?,
    val containerId: String,
    /** "panel" (desktop + terminal) or "standard" (terminal only). */
    val edition: String = openlinux.Editions.PANEL,
    /** Account that owns the container being created. */
    val account: String = "",
) {
    val steps: List<String> = listOf("prepare", "image", "unpack", "configure")

    var state by mutableStateOf(JobState.RUNNING)
    var step by mutableStateOf(0)
    var part by mutableStateOf(0f)        // progress within the current step
    var whole by mutableStateOf(0f)       // progress of the whole job, 0..1
    var detail by mutableStateOf("")
    var speed by mutableStateOf(0L)
    var doneBytes by mutableStateOf(0L)
    var totalBytes by mutableStateOf(0L)
    var left by mutableStateOf<Long?>(null)
    var error by mutableStateOf<String?>(null)

    @Volatile var stopRequested: Boolean = false

    val running: Boolean get() = state == JobState.RUNNING
}
