package cn.leader.util.render;

import org.jetbrains.skija.Canvas;
public final class DragonTheme {
    public static final int WHITE = BailuTheme.WHITE;
    public static final int GOLD = BailuTheme.ACCENT_LIGHT;

    public static void drawCrest(Canvas canvas, float x, float y, float size, float alpha) {
        BailuTheme.drawCrest(canvas, x, y, size, alpha);
    }

    public static void drawPortrait(Canvas canvas, float x, float y, float width, float height, float alpha) {
        BailuTheme.drawPortrait(canvas, x, y, width, height, alpha);
    }

    public static void close() {
        BailuTheme.close();
    }

    private DragonTheme() {
    }
}
