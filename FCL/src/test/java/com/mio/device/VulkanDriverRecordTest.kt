package com.mio.device
import org.junit.Assert.*
import org.junit.Test
import com.mio.data.Renderer
class VulkanDriverRecordTest {
    @Test fun actualDriverIsIndependentOfRequestedCacheKey() {
        val record = VulkanCheckRecord(useCustomDriver=true, driverPath="/custom", actualUseCustomDriver=false, driverPolicyVersion=1,
            supportedRanges=listOf(VulkanCheckRecord.Range("26.2",null)))
        assertTrue(record.useCustomDriver)
        assertFalse(record.actualUseCustomDriver)
        assertTrue(record.isSupported("26.3"))
    }
    @Test fun oldRecordsRequireNewPolicy() { assertEquals(0,VulkanCheckRecord().driverPolicyVersion) }
    @Test fun rendererExplainsUpperBoundary() {
        val renderer=Renderer("Krypton","Krypton","","","",null,null,"test",maxMCver="26.3-snapshot-3",displayMaxMCver="26.2")
        assertNull(renderer.compatibilityReason("26.2"))
        assertTrue(renderer.compatibilityReason("26.3")!!.contains("26.2"))
    }
    @Test fun rendererExplainsLowerBoundary() {
        val renderer=Renderer("plugin","plugin","","","",null,null,"test",minMCver="1.20")
        assertNotNull(renderer.compatibilityReason("1.12.2"))
        assertNull(renderer.compatibilityReason("1.21.4"))
    }
}
