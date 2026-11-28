package com.tungsten.fcl.game

import com.maplecraft.JvmLaunchGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LaunchTaskTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun cancelledLaunchKeepsReservationUntilDependencyWriterStops() = runBlocking {
        val dependency = folder.root.toPath().resolve("dependency.jar")
        val writerEntered = CountDownLatch(1)
        val letWriterFinish = CountDownLatch(1)
        val gate = JvmLaunchGate<String>()
        val ticket = checkNotNull(gate.reserve())
        val cancelRequested = CompletableDeferred<Unit>()
        val writerFinished = CompletableDeferred<Boolean>()
        val executor = Executors.newSingleThreadExecutor()
        val writer = executor.submit {
            try {
                Files.write(dependency, byteArrayOf(1))
                writerEntered.countDown()
                check(letWriterFinish.await(8, TimeUnit.SECONDS))
                Files.write(dependency, byteArrayOf(2))
            } finally {
                writerFinished.complete(!cancelRequested.isCompleted)
            }
        }
        // Suspend in the production await path before sending cancellation.
        val firstLaunch = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitLaunchTask(writerFinished, { cancelRequested.complete(Unit) }) { null }
            } finally {
                gate.releasePreparation(ticket)
            }
        }
        try {
            assertTrue(writerEntered.await(5, TimeUnit.SECONDS))
            firstLaunch.cancel()
            withTimeout(5000) { cancelRequested.await() }
            assertNull("the launch must remain alive until its writer has stopped",
                withTimeoutOrNull(200) { firstLaunch.join(); true })
            assertNull("retry must not run against files still being written", gate.reserve())
        } finally {
            letWriterFinish.countDown()
            try {
                withTimeout(5000) { firstLaunch.join() }
                writer.get(3, TimeUnit.SECONDS)
            } finally {
                executor.shutdownNow()
            }
        }
        assertArrayEquals(byteArrayOf(2), Files.readAllBytes(dependency))
        assertFalse(gate.isBusy)
        assertNotNull(gate.reserve())
    }
}
