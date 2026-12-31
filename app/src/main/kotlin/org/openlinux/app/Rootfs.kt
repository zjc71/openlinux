package org.openlinux.app

import android.content.Context
import android.net.Uri
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

class CancelledException : IOException("Stopped")

/** Thrown when the Wi-Fi-only download rule stops a transfer (e.g. the phone switched to mobile data). */
class DataBlockedException(message: String) : IOException(message)

/**
 * Downloads and unpacks Linux root filesystems. No native tar/xz binaries are needed:
 * Apache Commons Compress reads the archive, Java NIO recreates files, modes, symlinks
 * and hard links. Every path is checked to stay inside the destination folder.
 */
object Rootfs {
    private const val BUFFER = 64 * 1024

    // ---------------------------------------------------------------- download

    /**
     * Downloads [url] into [target], resuming from `target.part` with an HTTP Range request
     * when the server allows it. Calls [progress] at most a few times a second with
     * (bytesDone, bytesTotal or -1, bytesPerSecond). Throws [CancelledException] when
     * [cancelled] becomes true; the `.part` file is left behind for the next attempt.
     */
    fun download(
        url: String, target: File, cancelled: () -> Boolean, progress: (Long, Long, Long) -> Unit,
        gate: () -> String? = { null },
    ): Long {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var existing = if (part.isFile) part.length() else 0L
        // A finished file with the final name is already usable (callers verify it).
        if (target.isFile && target.length() > 0) return target.length()

        var current = URL(url)
        var connection: HttpURLConnection? = null
        for (hop in 0 until 8) {
            if (cancelled()) throw CancelledException()
            gate()?.let { throw DataBlockedException(it) }
            val c = current.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "OpenLinux/${openlinux.Build.VERSION} (Android; arm64)")
            if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
            val code = try { c.responseCode } catch (e: IOException) { c.disconnect(); throw IOException("${current.host}: ${e.message ?: e.javaClass.simpleName}") }
            if (code in 301..308) {
                val loc = c.getHeaderField("Location") ?: run { c.disconnect(); throw IOException("HTTP $code without Location") }
                c.disconnect()
                gate()?.let { throw DataBlockedException(it) }
                current = URL(current, loc)
                continue
            }
            connection = c
            break
        }
        val c = connection ?: throw IOException("Too many redirects")
        try {
            val code = c.responseCode
            if (code == 416 && existing > 0) {
                // We already have every byte the server would send.
                if (target.exists()) target.delete()
                if (part.renameTo(target)) return target.length()
                throw IOException("Cannot finalise ${target.name}")
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                val detail = runCatching { c.errorStream?.bufferedReader()?.use { it.readText().take(160) } }.getOrNull()
                throw IOException("HTTP $code" + if (!detail.isNullOrBlank()) " — $detail" else "")
            }
            if (code == HttpURLConnection.HTTP_OK) existing = 0L // server ignored Range: start over
            val length = c.contentLengthLong
            val total = if (length >= 0) existing + length else -1L

            var done = existing
            progress(done, total, 0L)
            var markTime = System.nanoTime()
            var markBytes = done
            FileOutputStream(part, existing > 0).use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        if (cancelled()) throw CancelledException()
                        // The Wi-Fi-only rule is enforced while bytes are flowing, not only before connecting:
                        // dropping Wi-Fi or switching to mobile data stops the stream on the next chunk.
                        gate()?.let { throw DataBlockedException(it) }
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) {
                            out.write(buf, 0, n)
                            done += n
                            val now = System.nanoTime()
                            val dt = now - markTime
                            if (dt >= 500_000_000L) {
                                val speed = ((done - markBytes) * 1_000_000_000L) / dt
                                progress(done, total, speed)
                                markTime = now
                                markBytes = done
                            }
                        }
                    }
                    out.flush()
                }
            }
            progress(done, total, 0L)
            if (total > 0 && done != total) throw IOException("Download ended early ($done of $total bytes)")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return done
        } catch (e: IOException) {
            if (cancelled()) throw CancelledException()
            throw e
        } finally {
            c.disconnect()
        }
    }

    /** Copies a content:// archive chosen with the system file picker into [target]. */
    fun copyUri(ctx: Context, uri: Uri, target: File, cancelled: () -> Boolean, progress: (Long, Long, Long) -> Unit): Long {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the chosen file")
        input.use { src ->
            FileOutputStream(part, false).use { out ->
                val buf = ByteArray(BUFFER)
                var done = 0L
                val total = runCatching { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
                var markTime = System.nanoTime()
                var markBytes = 0L
                progress(0, total, 0)
                while (true) {
                    if (cancelled()) throw CancelledException()
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.nanoTime()
                    if (now - markTime >= 500_000_000L) {
                        progress(done, total, ((done - markBytes) * 1_000_000_000L) / (now - markTime))
                        markTime = now
                        markBytes = done
                    }
                }
                out.flush()
                progress(done, if (total > 0) total else done, 0)
            }
        }
        if (target.exists()) target.delete()
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return target.length()
    }

    /**
     * Checks that [file] is a complete, readable tar archive (optionally gzip/xz compressed):
     * every entry is read through and the compressor trailer/checksum is consumed. Used after a
     * download and before reusing a cached archive so a truncated or wrong file (e.g. an HTML
     * error page saved as .tar.xz) is never handed to the unpacker.
     */
    fun verifyArchive(file: File, fileName: String): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return try {
            FileInputStream(file).use { fis ->
                val raw = decompress(fis, fileName)
                val tar = TarArchiveInputStream(raw, "UTF-8")
                try {
                    val buf = ByteArray(BUFFER)
                    var entries = 0
                    while (true) {
                        val e = tar.nextEntry ?: break
                        entries++
                        while (tar.read(buf) >= 0) { /* drain and validate */ }
                    }
                    // Consume the rest of the compressed stream so gzip/xz verifies its checksum/trailer.
                    while (raw.read(buf) >= 0) { /* drain */ }
                    entries > 0
                } finally {
                    runCatching { tar.close() }
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    // ---------------------------------------------------------------- unpacking

    /** Chooses the decompressor by magic bytes; falls back to [fileName]'s extension. */
    fun decompress(input: InputStream, fileName: String): InputStream {
        val bin = BufferedInputStream(input, BUFFER)
        bin.mark(8)
        val magic = ByteArray(6)
        val n = bin.read(magic)
        bin.reset()
        fun at(i: Int) = if (i < n) magic[i].toInt() and 255 else -1
        return when {
            at(0) == 0xFD && at(1) == 0x37 && at(2) == 0x7A && at(3) == 0x58 && at(4) == 0x5A -> XZCompressorInputStream(bin, true)
            at(0) == 0x1F && at(1) == 0x8B -> GzipCompressorInputStream(bin, true)
            fileName.endsWith(".xz", true) -> XZCompressorInputStream(bin, true)
            fileName.endsWith(".gz", true) || fileName.endsWith(".tgz", true) -> GzipCompressorInputStream(bin, true)
            else -> bin
        }
    }

    /**
     * Extracts a `.tar`, `.tar.gz` or `.tar.xz` into [dest]. [overlay] files overwrite what
     * is already there; for a normal rootfs [dest] should be empty. [onEntry] receives the
     * running count of entries.
     */
    fun extract(
        input: InputStream, fileName: String, dest: File, overlay: Boolean = false,
        cancelled: () -> Boolean = { false }, onEntry: (Int) -> Unit = {},
    ) {
        extractTar(decompress(input, fileName), dest, overlay, cancelled, onEntry)
    }

    fun extractTar(
        raw: InputStream, dest: File, overlay: Boolean,
        cancelled: () -> Boolean = { false }, onEntry: (Int) -> Unit = {},
    ) {
        dest.mkdirs()
        val base = dest.canonicalFile
        val basePath = base.toPath()
        var entries = 0
        val buf = ByteArray(BUFFER)
        TarArchiveInputStream(raw, "UTF-8").use { tar ->
            while (true) {
                if (cancelled()) throw CancelledException()
                val e: TarArchiveEntry = tar.nextEntry ?: break
                entries++
                if (entries % 50 == 0) onEntry(entries)
                val rel = entryParts(e.name) ?: continue
                val target = basePath.resolve(rel.joinToString("/")).normalize()
                if (!target.startsWith(basePath)) continue
                try {
                    place(tar, e, target, basePath, overlay, buf, cancelled)
                } catch (ex: CancelledException) {
                    throw ex
                } catch (ex: Exception) {
                    // One odd entry should not throw away an otherwise good rootfs.
                    System.err.println("openlinux: skipping ${e.name}: ${ex.message}")
                }
            }
        }
        onEntry(entries)
    }

    /** Normalises a tar member name; returns null for empty names and names escaping the root. */
    private fun entryParts(name: String): List<String>? {
        val n = name.replace('\\', '/').trimStart('/')
        val parts = n.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts
    }

    private fun place(tar: TarArchiveInputStream, e: TarArchiveEntry, target: Path, base: Path, overlay: Boolean, buf: ByteArray, cancelled: () -> Boolean) {
        val name = target.fileName.toString()
        // Device nodes, FIFOs and sockets cannot be made by an Android app; /dev is bound from the phone.
        if (e.isCharacterDevice || e.isBlockDevice || e.isFIFO) return
        // Guard the parent (resolving any existing symlinks) before creating directories or writing.
        // The entry itself may be a symlink or a link that is about to be replaced, so it is not followed here.
        target.parent?.let { parent ->
            val realParent = parent.toFile().canonicalFile.toPath()
            if (realParent != base && !realParent.startsWith(base)) throw IOException("path escapes rootfs: $name")
            if (!Files.exists(parent)) Files.createDirectories(parent)
            val after = parent.toFile().canonicalFile.toPath()
            if (after != base && !after.startsWith(base)) throw IOException("path escapes rootfs: $name")
        }

        when {
            e.isDirectory -> {
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target))) {
                    removeTree(target)
                }
                Files.createDirectories(target)
                setMode(target, e.mode, true)
            }
            e.isSymbolicLink -> {
                val link = e.linkName ?: return
                if (link.isEmpty()) return
                removeLeaf(target)
                try {
                    Files.createSymbolicLink(target, Paths.get(link))
                } catch (ex: Exception) {
                    throw IOException("symlink ${e.name} -> $link: ${ex.message}")
                }
            }
            e.isLink -> {
                val parts = entryParts(e.linkName ?: return) ?: return
                val source = base.resolve(parts.joinToString("/")).normalize()
                if (!source.startsWith(base) || !Files.isRegularFile(source)) return
                removeLeaf(target)
                try {
                    Files.createLink(target, source)
                } catch (_: Exception) {
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING)
                }
                setMode(target, e.mode, false)
            }
            e.isFile -> {
                // A regular file replaces whatever is in the way (except a non-empty directory, which tar members never reuse).
                if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(target)) removeTree(target)
                else removeLeaf(target)
                Files.newOutputStream(target).use { out ->
                    var left = e.size
                    while (left > 0) {
                        if (cancelled()) throw CancelledException()
                        val want = minOf(buf.size.toLong(), left).toInt()
                        val n = tar.read(buf, 0, want)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        left -= n
                    }
                }
                setMode(target, e.mode, false)
            }
            else -> {
                // Unknown entry types are ignored; the stream advances on the next entry.
            }
        }
    }

    private fun removeLeaf(target: Path) {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target)) {
            if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(target)) removeTree(target)
            else Files.deleteIfExists(target)
        }
    }

    private fun removeTree(path: Path) {
        if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(path); return
        }
        Files.walk(path).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { p -> runCatching { Files.deleteIfExists(p) } }
        }
    }

    /** Applies POSIX permissions; falls back to File.setExecutable when the file system has no POSIX view. */
    fun setMode(path: Path, mode: Int, dir: Boolean) {
        val m = (mode and 0x1FF).let { if (it == 0) (if (dir) 0x1ED else 0x1A4) else it }
        val bits = buildString {
            val chars = "rwxrwxrwx"
            for (i in 0 until 9) append(if ((m shr (8 - i)) and 1 == 1) chars[i] else '-')
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(bits))
        } catch (_: Exception) {
            val f = path.toFile()
            runCatching { f.setExecutable(m and 0x49 != 0, (m and 0x92 == 0)) }
        }
    }

    /** Applies the helper scripts packed by tools/pack.py from the APK's overlay.pack. */
    fun applyOverlay(assets: InputStream, dest: File, cancelled: () -> Boolean = { false }) {
        extract(assets, "overlay.pack", dest, overlay = true, cancelled = cancelled)
    }
}
