package com.maplecraft;

import org.junit.Test;

import static com.maplecraft.ImportProgressDialog.ImportProgressText.*;
import static org.junit.Assert.*;

public class ImportProgressTextTest {
    @Test public void permilleIsClampedAndSafe() {
        assertEquals(0, permille(5, 0));
        assertEquals(500, permille(50, 100));
        assertEquals(1000, permille(150, 100));
        assertEquals(0, permille(-1, 100));
        long big = 40L << 30;
        assertEquals(250, permille(big / 4, big));
    }

    @Test public void detailShowsSizesPercentAndEta() {
        assertEquals("", detail(0, 0, 0));
        assertEquals("已处理 2.0 MB", detail(2L << 20, 0, 0));
        assertEquals("512.0 MB / 1.00 GB · 50%", detail(512L << 20, 1L << 30, 1000));
        // 2 秒处理了一半 → 剩约 2 秒
        assertEquals("1.0 MB / 2.0 MB · 50% · 约 2 秒", detail(1L << 20, 2L << 20, 2000));
        // 60 秒处理了 1/4 → 剩约 3 分 0 秒
        assertEquals("1.0 MB / 4.0 MB · 25% · 约 3 分 0 秒", detail(1L << 20, 4L << 20, 60_000));
        assertEquals("4.0 MB / 4.0 MB · 100%", detail(4L << 20, 4L << 20, 60_000));
    }

    @Test public void sizeUnits() {
        assertEquals("100 B", size(100));
        assertEquals("2 KB", size(2048));
        assertEquals("1.5 MB", size(3L << 19));
        assertEquals("1.50 GB", size(3L << 29));
    }
}
