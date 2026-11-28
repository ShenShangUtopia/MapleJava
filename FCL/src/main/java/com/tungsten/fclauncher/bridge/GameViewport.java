package com.tungsten.fclauncher.bridge;

/** Bounds and inverse input transform of the fixed-resolution game surface. */
public final class GameViewport {
    public final int left, top, width, height;
    private final float gamePixelsPerX, gamePixelsPerY;

    public GameViewport(int windowWidth, int windowHeight, int gameWidth, int gameHeight) {
        if (windowWidth <= 0 || windowHeight <= 0 || gameWidth <= 0 || gameHeight <= 0)
            throw new IllegalArgumentException("Window and game dimensions must be positive");
        double scale = Math.min((double) windowWidth / gameWidth, (double) windowHeight / gameHeight);
        width = Math.max(1, (int) Math.round(gameWidth * scale));
        height = Math.max(1, (int) Math.round(gameHeight * scale));
        left = (windowWidth - width) / 2;
        top = (windowHeight - height) / 2;
        gamePixelsPerX = (float) gameWidth / width;
        gamePixelsPerY = (float) gameHeight / height;
    }

    public float pointerX(float x) { return deltaX(x - left); }
    public float pointerY(float y, float keyboardTranslation) { return deltaY(y - top - keyboardTranslation); }
    public float deltaX(float x) { return x * gamePixelsPerX; }
    public float deltaY(float y) { return y * gamePixelsPerY; }
}
