package com.tungsten.fcl.game

import com.tungsten.fclcore.task.AsyncTaskExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun AsyncTaskExecutor.executeLaunchTask() {
    currentCoroutineContext().ensureActive()
    val finished = CompletableDeferred<Boolean>()
    start()
    whenFinished { success, failure ->
        if (failure == null) finished.complete(success) else finished.completeExceptionally(failure)
    }
    awaitLaunchTask(finished, ::cancel) { exception }
}

internal suspend fun awaitLaunchTask(finished: Deferred<Boolean>, cancelTask: () -> Unit, failure: () -> Exception?) {
    try {
        if (!finished.await()) {
            throw failure() ?: CancellationException("Launch task cancelled")
        }
    } catch (cancelled: CancellationException) {
        if (!finished.isCompleted) {
            cancelTask()
            // The launch reservation belongs to the task until its file writers have stopped.
            withContext(NonCancellable) { finished.join() }
        }
        throw cancelled
    }
}
