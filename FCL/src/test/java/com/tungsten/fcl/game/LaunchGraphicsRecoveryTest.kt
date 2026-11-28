package com.tungsten.fcl.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LaunchGraphicsRecoveryTest {
    private val failure = "vkCreateDevice failed: VK_ERROR_INITIALIZATION_FAILED"

    @Test fun fallsBackToSystemThenOpenGlOnce() {
        assertEquals(LaunchGraphicsRecovery.SYSTEM, LaunchGraphicsRecovery.next(failure, 0, null))
        assertEquals(LaunchGraphicsRecovery.OPENGL, LaunchGraphicsRecovery.next(failure, 1, LaunchGraphicsRecovery.SYSTEM))
        assertNull(LaunchGraphicsRecovery.next(failure, 2, LaunchGraphicsRecovery.OPENGL))
    }

    @Test fun alreadyUsingSystemSkipsDuplicateAttempt() {
        assertEquals(LaunchGraphicsRecovery.OPENGL,
            LaunchGraphicsRecovery.next("Env: VULKAN_DRIVER_SYSTEM=1\n$failure", 0, null))
    }

    @Test fun neverRestartsGameplayOrUnrelatedCrashes() {
        assertNull(LaunchGraphicsRecovery.next("Starting integrated minecraft server\n$failure", 0, null))
        assertNull(LaunchGraphicsRecovery.next("Connecting to example.invalid\n$failure", 0, null))
        assertNull(LaunchGraphicsRecovery.next("OutOfMemoryError", 0, null))
        assertNull(LaunchGraphicsRecovery.next("$failure\nUsing graphics backend Vulkan", 0, null))
    }
}
