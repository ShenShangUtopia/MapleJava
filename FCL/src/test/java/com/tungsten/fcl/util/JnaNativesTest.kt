package com.tungsten.fcl.util

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class JnaNativesTest {
    @get:Rule val directory = TemporaryFolder()
    private val bytes = ByteArray(4096) { 42 }

    private class Reply(url: URL, val status: Int, val location: String? = null) : HttpURLConnection(url) {
        var disconnected = false
        var streamClosed = false
        var failRead = false
        override fun connect() {}
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode(): Int {
            assertFalse(instanceFollowRedirects)
            assertEquals(8000, connectTimeout)
            assertEquals(20000, readTimeout)
            if (status < 0) throw IOException("no response")
            return status
        }
        override fun getHeaderField(key: String?) = if (key == "Location") location else null
        override fun getInputStream(): InputStream = object : InputStream() {
            private val data = byteArrayOf(7, 8).inputStream()
            override fun read(): Int = if (failRead) throw IOException("read failed") else data.read()
            override fun close() { streamClosed = true }
        }
        override fun getErrorStream(): InputStream = inputStream
    }

    @Test fun mirrorDownloadFollowsRelativeAndHttpsRedirectsWithTimeoutsOnEveryHop() {
        val first = URL("https://mirror.invalid/maven/first")
        val replies = listOf(Reply(first, 302, "next"), Reply(URL(first, "next"), 308, "https://cdn.invalid/file"),
                Reply(URL("https://cdn.invalid/file"), 200))
        var opened = 0
        val target = directory.newFile()
        JnaNatives.download(first, target) { url ->
            if (opened > 0) assertTrue(replies[opened - 1].disconnected)
            replies[opened++].also { assertEquals(it.url.toString(), url.toString()) }
        }
        assertEquals(3, opened)
        assertTrue(replies.last().disconnected)
        assertTrue(replies.last().streamClosed)
        assertArrayEquals(byteArrayOf(7, 8), target.readBytes())
    }

    @Test fun mirrorDownloadReleasesRejectedAndInterruptedResponses() {
        val url = URL("https://mirror.invalid/file")
        val target = directory.newFile()
        for (reply in listOf(Reply(url, -1), Reply(url, 404), Reply(url, 200).apply { failRead = true })) {
            assertThrows(IOException::class.java) { JnaNatives.download(url, target) { reply } }
            assertTrue(reply.disconnected)
            if (reply.status >= 0) assertTrue(reply.streamClosed)
        }
    }

    @Test fun mirrorDownloadRejectsMissingInsecureAndUnboundedRedirects() {
        val url = URL("https://mirror.invalid/file")
        val target = directory.newFile()
        for (location in listOf(null, "http://mirror.invalid/plain", "file:/ignored")) {
            val redirect = Reply(url, 302, location)
            var opened = 0
            assertThrows(IOException::class.java) {
                JnaNatives.download(url, target) { opened++; redirect }
            }
            assertEquals(1, opened)
            assertTrue(redirect.disconnected)
        }
        val loop = mutableListOf<Reply>()
        assertThrows(IOException::class.java) {
            JnaNatives.download(url, target) { Reply(it, 307, "/file").also(loop::add) }
        }
        assertEquals(21, loop.size)
        assertTrue(loop.all { it.disconnected })
    }

    @Test fun restoresAbsentDirectoryAndTruncatedBundledNative() {
        val apk = directory.newFile("launcher.apk")
        val asset = "app_runtime/jna/5.19.1/natives/arm64-v8a/libjnidispatch.so"
        ZipOutputStream(apk.outputStream()).use {
            it.putNextEntry(ZipEntry("assets/$asset"))
            it.write(bytes)
        }
        val expected = JnaNatives.bundledSize(apk.path, asset)
        assertEquals(bytes.size.toLong(), expected)
        val target = File(directory.root, "installed/5.19.1/libjnidispatch.so")
        assertTrue(JnaNatives.prepareLocalNative(target, expected) { bytes.inputStream() })
        assertArrayEquals(bytes, target.readBytes())
        target.writeBytes(byteArrayOf(1))
        assertTrue(JnaNatives.prepareLocalNative(target, expected) { bytes.inputStream() })
        assertArrayEquals(bytes, target.readBytes())
        assertTrue(JnaNatives.prepareLocalNative(target, expected) { error("healthy asset copied again") })
    }

    @Test fun incompleteCopyKeepsPreviousFileAndCleansUp() {
        val target = directory.newFile("libjnidispatch.so")
        target.writeBytes(byteArrayOf(7))
        try {
            JnaNatives.prepareLocalNative(target, 4096L) { byteArrayOf(2, 3).inputStream() }
            fail("partial replacement accepted")
        } catch (_: IOException) {
        }
        assertArrayEquals(byteArrayOf(7), target.readBytes())
        assertEquals(listOf(target), directory.root.listFiles()!!.toList())
    }

    @Test fun unbundledVersionKeepsExistingNativeOrRequestsDownload() {
        val target = File(directory.root, "third-party/libjnidispatch.so")
        assertFalse(JnaNatives.prepareLocalNative(target, null) { null })
        target.parentFile!!.mkdirs()
        target.writeBytes(bytes)
        assertTrue(JnaNatives.prepareLocalNative(target, null) { error("existing third-party library reopened") })
    }
}
