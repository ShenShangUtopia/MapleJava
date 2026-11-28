package com.tungsten.fcl.control.view;

/**
 * 全局「按键大小」的位置换算：以按键中心为锚点放大缩小。
 * 布局文件存的是原始尺寸下的千分比位置（x = pos/1000 * (屏宽 - 原始宽)），
 * 若直接按放大后的宽度套公式，按键会朝左上偏，相邻按键互相压住。
 */
final class ControlScale {

    private ControlScale() {
    }

    /** 千分比位置 → 屏幕像素（左上角），保持原始尺寸时的中心不动，并夹在屏幕内 */
    static int toDisplay(int permille, int screen, int raw, int scaled) {
        float rawPos = (screen - raw) * (permille / 1000f);
        float pos = rawPos + raw / 2f - scaled / 2f;
        return Math.round(Math.max(0, Math.min(screen - scaled, pos)));
    }

    /** 屏幕像素（左上角）→ 千分比位置，{@link #toDisplay} 的逆运算 */
    static int toPermille(float display, int screen, int raw, int scaled) {
        int denom = screen - raw;
        if (denom <= 0) return 0;
        float rawPos = display + scaled / 2f - raw / 2f;
        return Math.max(0, Math.min(1000, Math.round(1000 * rawPos / denom)));
    }
}
