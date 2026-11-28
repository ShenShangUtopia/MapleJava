package com.tungsten.fcl.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class LaunchPreflight {
    private var active: Job? = null

    @Synchronized
    fun start(scope: CoroutineScope, check: suspend () -> Unit): Boolean {
        if (active != null) return false
        val job = scope.launch(start = CoroutineStart.LAZY) { check() }
        active = job
        job.invokeOnCompletion { synchronized(this) { if (active === job) active = null } }
        return job.start()
    }
}
