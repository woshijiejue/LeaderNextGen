package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;

final class VioletIcons {
    static void category(Canvas canvas, Category category, float x, float y, int color) {
        canvas.save();
        canvas.translate(x, y);
        try {
            switch (category) {
                case Combat -> {
                    close(canvas, 0, 0, color);
                    line(canvas, -5, 3, -3, 5, color);
                    line(canvas, 3, 5, 5, 3, color);
                }
                case Movement -> {
                    line(canvas, 0, -5, 5, 0, color);
                    line(canvas, 5, 0, 0, 5, color);
                    line(canvas, 0, 5, -5, 0, color);
                    line(canvas, -5, 0, 0, -5, color);
                    line(canvas, -5, 0, 5, 0, color);
                    line(canvas, 0, -5, 0, 5, color);
                }
                case Player -> {
                    SkiaRender.circle(canvas, 0, -3, 2.2F, color);
                    SkiaRender.roundRect(canvas, -3.2F, 0, 6.4F, 5, 2.5F, color);
                }
                case Visual -> {
                    SkiaRender.roundRectOutline(canvas, -5.5F, -3.5F, 11, 7, 3, 1, color);
                    SkiaRender.circle(canvas, 0, 0, 1.6F, color);
                }
                case Misc -> {
                    for (int offset = -3; offset <= 3; offset += 3) {
                        line(canvas, -5, offset, 5, offset, color);
                    }
                    SkiaRender.circle(canvas, -2.5F, -3, 1.1F, color);
                    SkiaRender.circle(canvas, 2, 0, 1.1F, color);
                    SkiaRender.circle(canvas, -1, 3, 1.1F, color);
                }
                case Client -> {
                    SkiaRender.roundRectOutline(canvas, -4, -4, 8, 8, 4, 1, color);
                    line(canvas, -6, 0, -3, 0, color);
                    line(canvas, 3, 0, 6, 0, color);
                    line(canvas, 0, -6, 0, -3, color);
                    line(canvas, 0, 3, 0, 6, color);
                    SkiaRender.circle(canvas, 0, 0, 1.2F, color);
                }
            }
        } finally {
            canvas.restore();
        }
    }

    static void search(Canvas canvas, float x, float y, int color) {
        SkiaRender.roundRectOutline(canvas, x - 5.5F, y - 5.5F, 9, 9, 4.5F, 1.15F, color);
        line(canvas, x + 2.2F, y + 2.2F, x + 5.5F, y + 5.5F, color);
    }

    static void close(Canvas canvas, float x, float y, int color) {
        line(canvas, x - 4, y - 4, x + 4, y + 4, color);
        line(canvas, x - 4, y + 4, x + 4, y - 4, color);
    }

    private static void line(Canvas canvas, float x, float y, float endX, float endY, int color) {
        SkiaRender.line(canvas, x, y, endX, endY, 1.05F, color);
    }

    private VioletIcons() {}
}
