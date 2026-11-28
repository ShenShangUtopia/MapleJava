package com.maplecraft;

import org.junit.Test;

import static org.junit.Assert.*;

public class RenderScaleRangeTest {
    @Test public void acceptsFivePercentStepsBetweenQuarterAndFull() {
        for (int p = 25; p <= 100; p += 5) assertTrue(p + "%", RenderScale.isSupported(p / 100.0));
        assertTrue(RenderScale.isSupported(.5));
        assertTrue(RenderScale.isSupported(.75));
        assertTrue(RenderScale.isSupported(1));
    }

    @Test public void rejectsOutOfRangeAndOffStepValues() {
        assertFalse(RenderScale.isSupported(.2));
        assertFalse(RenderScale.isSupported(1.05));
        assertFalse(RenderScale.isSupported(.62));
        assertFalse(RenderScale.isSupported(.333));
        assertFalse(RenderScale.isSupported(Double.NaN));
        assertFalse(RenderScale.isSupported(0));
    }
}
