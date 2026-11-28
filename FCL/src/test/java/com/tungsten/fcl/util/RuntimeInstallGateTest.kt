package com.tungsten.fcl.util

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RuntimeInstallGateTest {
    @Test fun reopenedInstallerWaitsAndReusesCompletedInstallation() = runBlocking {
        val gate = RuntimeInstallGate()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        var ready = false
        val first = async(Dispatchers.IO) {
            gate.ensure({ ready }) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ready = true
            }
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse(gate.check { error("must not read files mid-install") })
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                gate.ensure({ ready }) { error("must reuse the finished installation") }
            }
            assertFalse(second.isCompleted)
            release.countDown()
            first.await()
            second.await()
            assertTrue(gate.check { ready })
        } finally {
            release.countDown()
        }
    }

    @Test fun failedInstallationCanRetry() = runBlocking {
        val gate = RuntimeInstallGate()
        try {
            gate.ensure({ false }) { throw IOException("interrupted copy") }
            fail("expected copy failure")
        } catch (_: IOException) {
        }
        var ready = false
        gate.ensure({ ready }) { ready = true }
        assertTrue(gate.check { ready })
    }
}
