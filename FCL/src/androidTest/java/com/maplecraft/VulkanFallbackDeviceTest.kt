package com.maplecraft
import androidx.test.platform.app.InstrumentationRegistry
import com.mio.device.*
import com.mio.plugin.DriverPlugin
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.json.JSONObject
class VulkanFallbackDeviceTest {
    @Test fun honorHostControlledFallback() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("vulkanHonor") == "true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val driver=DriverPlugin.Driver("Turnip",context.applicationInfo.nativeLibraryDir)
        val caps=VulkanCheckManager.check(true,driver)
        assertNotNull(caps)
        assertFalse(caps!!.usedCustomDriver)
        assertTrue(VulkanCheckManager.useSystemDriver)
        val record=VulkanCheckManager.loadRecord()!!
        assertTrue(record.useCustomDriver)
        assertFalse(record.actualUseCustomDriver)
        assertEquals(VulkanEnsureResult.SUPPORTED,VulkanCheckManager.ensureSupported("26.3",true,driver))
        val proof=JSONObject().put("apiVersion",caps.versionString).put("usedCustomDriver",caps.usedCustomDriver)
            .put("useSystemDriver",VulkanCheckManager.useSystemDriver).put("shim",VulkanCheckManager.needsVulkanShim)
            .put("notice",VulkanCheckManager.driverNotice).put("features",JSONObject(caps.features))
            .put("supports263",record.isSupported("26.3"))
        java.io.File("/sdcard/MapleJava/log/vulkan-0649.json").writeText(proof.toString(2))
    }
}
