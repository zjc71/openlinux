package org.openlinux.app

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class RootfsVerifyTest {
    private fun tar(): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(bytes).use { tar ->
            val data = "NAME=\"Ubuntu\"\n".toByteArray()
            val e = TarArchiveEntry("etc/os-release").apply { size = data.size.toLong(); mode = 420 }
            tar.putArchiveEntry(e)
            tar.write(data)
            tar.closeArchiveEntry()
            val bin = ByteArray(2048) { it.toByte() }
            val e2 = TarArchiveEntry("usr/bin/tool").apply { size = bin.size.toLong(); mode = 493 }
            tar.putArchiveEntry(e2)
            tar.write(bin)
            tar.closeArchiveEntry()
        }
        return bytes.toByteArray()
    }

    private fun file(name: String, bytes: ByteArray): File {
        val f = File.createTempFile("openlinux-test-", "-$name")
        FileOutputStream(f).use { it.write(bytes) }
        return f
    }

    private fun gzip(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GzipCompressorOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    private fun xz(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        XZCompressorOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    @Test fun acceptsCompleteGzipXzAndPlainTarArchives() {
        val raw = tar()
        val gz = file("root.tar.gz", gzip(raw))
        val x = file("root.tar.xz", xz(raw))
        val plain = file("root.tar", raw)
        try {
            assertTrue(Rootfs.verifyArchive(gz, gz.name))
            assertTrue(Rootfs.verifyArchive(x, x.name))
            assertTrue(Rootfs.verifyArchive(plain, plain.name))
        } finally {
            gz.delete(); x.delete(); plain.delete()
        }
    }

    @Test fun rejectsTruncatedAndNonArchiveDownloads() {
        val raw = tar()
        val gz = gzip(raw)
        val cut = file("cut.tar.gz", gz.copyOf(gz.size / 2))
        val html = file("error.tar.xz", "<html><body>404 Not Found</body></html>".toByteArray())
        val empty = file("empty.tar.gz", ByteArray(0))
        val bad = file("bad.tar.gz", gz.copyOf().also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() })
        try {
            assertFalse(Rootfs.verifyArchive(cut, cut.name))
            assertFalse(Rootfs.verifyArchive(html, html.name))
            assertFalse(Rootfs.verifyArchive(empty, empty.name))
            assertFalse(Rootfs.verifyArchive(bad, bad.name))
            assertFalse(Rootfs.verifyArchive(File(cut.path + ".missing"), "x.tar.gz"))
        } finally {
            cut.delete(); html.delete(); empty.delete(); bad.delete()
        }
    }
}
