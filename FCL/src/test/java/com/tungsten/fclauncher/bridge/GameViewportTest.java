package com.tungsten.fclauncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class GameViewportTest {
    @Test public void fitsWindowAfterFoldRotationOrSplit() {
        for (int[] size : new int[][]{{900, 900}, {680, 950}, {950, 680}, {2400, 1080}, {1, 1}}) {
            GameViewport view = new GameViewport(size[0], size[1], 1920, 1080);
            assertTrue(view.width > 0 && view.height > 0);
            assertTrue(view.left >= 0 && view.left + view.width <= size[0]);
            assertTrue(view.top >= 0 && view.top + view.height <= size[1]);
            assertTrue(view.width == size[0] || view.height == size[1]);
            assertEquals((size[0] - view.width) / 2, view.left);
            assertEquals((size[1] - view.height) / 2, view.top);
            assertEquals(0f, view.pointerX(view.left), .001f);
            assertEquals(1920f, view.pointerX(view.left + view.width), .001f);
            assertEquals(1080f, view.pointerY(view.top + view.height, 0), .001f);
        }
    }

    @Test public void keyboardTranslationMovesAbsoluteTargetOnly() {
        GameViewport view = new GameViewport(1000, 1000, 1920, 1080);
        float screenY = view.top + view.height / 2f;
        assertEquals(540f, view.pointerY(screenY, 0), .001f);
        assertEquals(540f, view.pointerY(screenY - 250, -250), .001f);
        assertEquals(540f, view.deltaY(view.height / 2f), .001f);
        assertEquals(960f, view.deltaX(view.width / 2f), .001f);
    }
}
