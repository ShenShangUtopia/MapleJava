package com.tungsten.fcl.game

internal object LaunchGraphicsRecovery {
    const val VERSION = "maple_recovery_version"
    const val DIRECTORY = "maple_recovery_directory"
    const val ATTEMPT = "maple_recovery_attempt"
    const val MODE = "maple_recovery_mode"
    const val SYSTEM = "system"
    const val OPENGL = "opengl"

    fun next(log: String, attempt: Int, mode: String?): String? {
        if (attempt !in 0..1 || mode == OPENGL) return null
        if (Regex("Starting integrated minecraft server|Connecting to |logged in with entity id", RegexOption.IGNORE_CASE)
                .containsMatchIn(log)) return null
        val tail = log.takeLast(24_000)
        if (!Regex("VK_ERROR_(INCOMPATIBLE_DRIVER|INITIALIZATION_FAILED|FEATURE_NOT_PRESENT|EXTENSION_NOT_PRESENT)|No Vulkan physical device|Failed to create (the )?Vulkan device", RegexOption.IGNORE_CASE)
                .containsMatchIn(tail)) return null
        if (tail.contains("Using graphics backend Vulkan")) return null
        val system = mode == SYSTEM || log.lineSequence().any { it.trim() == "Env: VULKAN_DRIVER_SYSTEM=1" }
        return if (system || attempt == 1) OPENGL else SYSTEM
    }
}
