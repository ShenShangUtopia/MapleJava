package com.tungsten.fclcore.util.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class NetworkUtilsDoGetTest {
    @Test(timeout = 30_000)
    fun doGetFallsBackToLaterCandidate() {
        withLocalCandidates(listOf("/missing", "/manifest")) { missing, manifest ->
            assertEquals(MANIFEST, NetworkUtils.doGet(listOf(missing, manifest)))
        }
    }

    @Test(timeout = 30_000)
    fun doGetThrowsWithSuppressedWhenAllFail() {
        withLocalCandidates(listOf("/missing", "/missing")) { missing, _ ->
            try {
                NetworkUtils.doGet(listOf(missing, missing))
                fail("Expected an IOException after all candidates failed")
            } catch (expected: IOException) {
                assertEquals(2, expected.suppressed.size)
            }
        }
    }

    @Test
    fun doGetThrowsWhenNoCandidate() {
        try {
            NetworkUtils.doGet(emptyList())
            fail("Expected an IOException for an empty candidate list")
        } catch (expected: IOException) {
            assertEquals("No candidate URL", expected.message)
        }
    }

    private fun withLocalCandidates(expectedPaths: List<String>, check: (URL, URL) -> Unit) {
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10_000
            val requestPaths = FutureTask {
                List(expectedPaths.size) {
                    server.accept().use { client ->
                        client.soTimeout = 10_000
                        val request = client.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val path = request.readLine().split(' ')[1]
                        while (!request.readLine().isNullOrEmpty()) {
                            // Read to the end of the HTTP headers.
                        }
                        val available = path == "/manifest"
                        val status = if (available) "200 OK" else "404 Not Found"
                        val contents = if (available) MANIFEST else ""
                        client.getOutputStream().write(
                            ("HTTP/1.1 $status\r\nContent-Length: ${contents.length}\r\n" +
                                "Content-Type: application/json\r\nConnection: close\r\n\r\n$contents")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        path
                    }
                }
            }
            thread(isDaemon = true, name = "candidate-http-test") { requestPaths.run() }
            val base = "http://127.0.0.1:${server.localPort}"
            val loopback = object : URLStreamHandler() {
                // Keep the test's private TCP listener reachable under a device-wide HTTP proxy.
                override fun openConnection(url: URL): URLConnection =
                    URL(url.toExternalForm()).openConnection(Proxy.NO_PROXY)
            }
            check(URL(null, "$base/missing", loopback), URL(null, "$base/manifest", loopback))
            assertEquals(expectedPaths, requestPaths.get(10, TimeUnit.SECONDS))
        }
    }

    private companion object {
        const val MANIFEST = """{"latest":{"release":"1.21.1"}}"""
    }
}
