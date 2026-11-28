package com.maplecraft

import org.junit.Assert.assertEquals
import org.junit.Test

class FoldPanelTest {
    @Test fun separatingHingeUsesLargerPanel() {
        assertEquals(-410, panelInset(820, 410, 410))
        assertEquals(385, panelInset(820, 370, 385))
        assertEquals(-240, panelInset(600, 360, 378))
    }

    @Test fun croppedOrOffscreenHinge() {
        assertEquals(15, panelInset(320, -10, 15))
        assertEquals(-8, panelInset(320, 312, 334))
        assertEquals(0, panelInset(320, 430, 435))
        assertEquals(0, panelInset(0, 0, 0))
    }
}
