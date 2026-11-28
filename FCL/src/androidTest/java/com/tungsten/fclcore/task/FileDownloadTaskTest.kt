package com.tungsten.fclcore.task

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fclauncher.utils.FCLPath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.Proxy
import java.net.SocketAddress
import java.net.ProxySelector
import java.net.URI
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/**
 * FileDownloadTask 并行续传（多连接分块）行为验证。
 */
@RunWith(AndroidJUnit4::class)
class FileDownloadTaskTest {

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        FCLPath.loadPaths(context)
        if (!ConfigHolder.isInit()) {
            ConfigHolder.init()
        }
    }

    // ---- Content-Range 解析 ----

    @Test
    fun parseContentRangeTotalHandlesWellFormedAndMalformedInput() {
        assertEquals(15263656L, FileDownloadTask.parseContentRangeTotal("bytes 0-0/15263656"))
        assertEquals(15263656L, FileDownloadTask.parseContentRangeTotal("bytes 1024-2047/15263656"))
        assertEquals(-1L, FileDownloadTask.parseContentRangeTotal(null))
        assertEquals(-1L, FileDownloadTask.parseContentRangeTotal("bytes 0-0/*"))
        assertEquals(-1L, FileDownloadTask.parseContentRangeTotal("bytes 0-0"))
        assertEquals(-1L, FileDownloadTask.parseContentRangeTotal("garbage"))
    }

    // ---- 本地可控服务器：带 SHA-1 校验的并行续传回归 ----

    /**
     * 单流限速、分块全速的本地服务器：单流持续低于慢速阈值满一个观测窗口后触发并行续传，
     * 分块连接随即全速拉完剩余区间。下载带 SHA-1 完整性校验——分块写入不经过
     * Context.write，若并行完成时未按最终文件重算摘要，落盘校验必失败。
     */
    @Test(timeout = 60_000)
    fun parallelRemainderPassesIntegrityCheck() {
        val payload = ByteArray(SIZE).also { Random(0).nextBytes(it) }
        val digest = MessageDigest.getInstance("SHA-1").digest(payload)
        val sha1 = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val server = downloadFromLocalServer(
            payload, FileDownloadTask.IntegrityCheck("SHA-1", sha1)
        )
        assertTrue("range probe missing", server.ranges.contains(0L..0L))
        assertTrue("multiple remainder ranges missing: ${server.ranges}",
            server.ranges.filter { it.first > 0 && it.last > it.first }.distinct().size >= 2)
    }

    @Test(timeout = 30_000)
    fun unverifiedSlowResponseCompletesAsSingleStream() {
        val payload = ByteArray(768 * 1024).also { Random(1).nextBytes(it) }
        val server = downloadFromLocalServer(payload, null)
        assertTrue("unverified download must stay on the original stream", server.ranges.isEmpty())
    }

    @Test(timeout = 30_000)
    fun failingIntegrityNeverPublishesCompletedProgress() {
        val payload = ByteArray(4096) { 7 }
        downloadFromLocalServer(
            payload, FileDownloadTask.IntegrityCheck("SHA-1", "0".repeat(40)), expectSuccess = false
        )
    }

    private fun downloadFromLocalServer(
        payload: ByteArray, integrity: FileDownloadTask.IntegrityCheck?, expectSuccess: Boolean = true
    ): SlowSingleStreamFastRangeServer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("maple-test-download-", ".bin", context.cacheDir)
        val server = SlowSingleStreamFastRangeServer(payload, SINGLE_STREAM_SPEED)
        val originalProxy = ProxySelector.getDefault()
        try {
            server.start()
            val endpoint = URI("http://127.0.0.1:${server.port}/file")
            // Full-device runs use a proxy for public metadata. Only this in-process server is local.
            ProxySelector.setDefault(object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> =
                    if (uri.host == endpoint.host && uri.port == endpoint.port) listOf(Proxy.NO_PROXY)
                    else originalProxy?.select(uri) ?: listOf(Proxy.NO_PROXY)

                override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) {
                    originalProxy?.connectFailed(uri, address, failure)
                }
            })
            val task = FileDownloadTask(endpoint.toURL(), file, integrity)
            val samples = ConcurrentLinkedQueue<Double>()
            task.progressProperty().addListener { _, _, newValue -> samples.add(newValue.toDouble()) }
            val executor = task.executor()
            val success = executor.test()
            InstrumentationRegistry.getInstrumentation().runOnMainSync { }
            val sequence = samples.toList()
            if (!expectSuccess) {
                assertFalse("incorrect checksum accepted", success)
                assertTrue("failed verification published 100%: $sequence", sequence.none { it >= 1.0 })
                assertEquals("failed verification published a file", 0L, file.length())
                return server
            }
            assertTrue("download failed: ${executor.exception}", success)
            assertArrayEquals(payload, file.readBytes())
            assertTrue("no progress samples", sequence.isNotEmpty())
            assertTrue("progress decreased: $sequence",
                sequence.zipWithNext().all { (before, after) -> after >= before - 1e-9 })
            assertEquals("final progress must reach 100%: $sequence", 1.0, sequence.last(), 1e-9)
            return server
        } finally {
            ProxySelector.setDefault(originalProxy)
            server.stop()
            file.delete()
        }
    }

    companion object {
        /** 本地服务器测试的文件大小：触发并行后均分为 4 个 2MB 分块 */
        private const val SIZE = 8 * 1024 * 1024
        /** 单流限速（字节/秒），需低于 BMCLAPIRetryPolicy 的 128KB/s 慢速阈值 */
        private const val SINGLE_STREAM_SPEED = 40 * 1024
    }
}

/**
 * 极简测试服务器：不带 Range 头的请求按指定速度限速返回全量 200，
 * 带 Range 头的请求全速返回精确区间 206——模拟"按连接限速但多连接可突破"的网盘直链。
 */
private class SlowSingleStreamFastRangeServer(
    private val payload: ByteArray,
    private val slowBytesPerSecond: Int,
) {
    private var serverSocket: ServerSocket? = null
    private val workers = CopyOnWriteArrayList<Thread>()
    val ranges = ConcurrentLinkedQueue<LongRange>()

    val port: Int
        get() = serverSocket!!.localPort

    fun start() {
        serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!serverSocket!!.isClosed) {
                val socket = try {
                    serverSocket!!.accept()
                } catch (e: IOException) {
                    break
                }
                Thread { serve(socket) }.also { workers.add(it) }.start()
            }
        }.also { workers.add(it) }.start()
    }

    fun stop() {
        serverSocket?.close()
        workers.forEach { it.interrupt() }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                var range: String? = null
                while (true) {
                    val line = reader.readLine() ?: return
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", true))
                        range = line.substringAfter(':').trim()
                }

                val out = s.getOutputStream()
                val match = range?.let { RANGE_PATTERN.find(it) }
                if (match != null) {
                    val from = match.groupValues[1].toLong()
                    val end = minOf(match.groupValues[2].toLongOrNull() ?: (payload.size - 1L), payload.size - 1L)
                    ranges.add(from..end)
                    val len = (end - from + 1).toInt()
                    out.write(
                        ("HTTP/1.1 206 Partial Content\r\n" +
                            "Content-Range: bytes $from-$end/${payload.size}\r\n" +
                            "Content-Length: $len\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    out.write(payload, from.toInt(), len)
                    out.flush()
                } else {
                    out.write(
                        ("HTTP/1.1 200 OK\r\n" +
                            "Content-Length: ${payload.size}\r\n" +
                            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    out.flush()
                    var written = 0
                    val buffer = ByteArray(4096)
                    while (written < payload.size) {
                        val n = minOf(buffer.size, payload.size - written)
                        out.write(payload, written, n)
                        out.flush()
                        written += n
                        Thread.sleep(1000L * n / slowBytesPerSecond)
                    }
                }
            }
        } catch (ignored: IOException) {
            // 单流连接被客户端在并行切换后断开等场景，静默结束
        } catch (ignored: InterruptedException) {
            // stop() 中断仍在限速发送的工作线程；未捕获会让整个测试进程崩溃，后续用例全部不跑
        }
    }

    companion object {
        private val RANGE_PATTERN = Regex("bytes=(\\d+)-(\\d*)")
    }
}
