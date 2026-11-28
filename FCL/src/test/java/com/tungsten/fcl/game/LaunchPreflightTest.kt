package com.tungsten.fcl.game

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class LaunchPreflightTest {
    @Test fun aDestroyedActivityCannotReserveTheNextCheck() = runBlocking {
        val preflight = LaunchPreflight()
        val destroyed = Job().apply { cancel() }
        val oldScope = CoroutineScope(coroutineContext + destroyed)
        assertFalse(preflight.start(oldScope) { fail("destroyed activity cannot run a check") })
        assertTrue(preflight.start(this) {})
    }

    @Test fun repeatedRequestsCannotStartWhileWaitingForConfirmation() = runBlocking {
        val preflight = LaunchPreflight()
        val owner = Job(coroutineContext[Job])
        val scope = CoroutineScope(coroutineContext + owner)
        val dialogOpened = CompletableDeferred<Unit>()
        val dismiss = CompletableDeferred<Unit>()
        var opened = 0
        try {
            assertTrue(preflight.start(scope) {
                opened++
                dialogOpened.complete(Unit)
                dismiss.await()
            })
            withTimeout(3000) { dialogOpened.await() }
            val first = owner.children.single()
            assertFalse(preflight.start(scope) { opened++ })
            assertEquals(1, opened)
            dismiss.complete(Unit)
            withTimeout(3000) { first.join() }
            assertTrue(preflight.start(scope) { opened++ })
        } finally {
            dismiss.complete(Unit)
            owner.cancel()
            owner.join()
        }
    }

    @Test fun destroyingAnActivityHoldsTheSlotUntilItsPreflightCloses() = runBlocking {
        val preflight = LaunchPreflight()
        val oldActivity = Job(coroutineContext[Job])
        val oldScope = CoroutineScope(coroutineContext + oldActivity)
        val entered = CompletableDeferred<Unit>()
        val closing = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        try {
            assertTrue(preflight.start(oldScope) {
                entered.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        closing.complete(Unit)
                        finish.await()
                    }
                }
            })
            withTimeout(3000) { entered.await() }
            oldActivity.cancel()
            withTimeout(3000) { closing.await() }
            assertFalse(preflight.start(this) {})
            finish.complete(Unit)
            withTimeout(3000) { oldActivity.join() }
            assertTrue(preflight.start(this) {})
        } finally {
            finish.complete(Unit)
            oldActivity.cancel()
            oldActivity.join()
        }
    }

    @Test fun aFailedCheckAllowsTheNextRequest() = runBlocking {
        val preflight = LaunchPreflight()
        val owner = SupervisorJob(coroutineContext[Job])
        val failure = CompletableDeferred<Throwable>()
        val scope = CoroutineScope(coroutineContext + owner + CoroutineExceptionHandler { _, error ->
            failure.complete(error)
        })
        try {
            val expected = IllegalStateException("test probe failure")
            assertTrue(preflight.start(scope) { throw expected })
            val started = owner.children.single()
            assertSame(expected, withTimeout(3000) { failure.await() })
            withTimeout(3000) { started.join() }
            assertTrue(preflight.start(scope) {})
        } finally {
            owner.cancel()
            owner.join()
        }
    }
}
