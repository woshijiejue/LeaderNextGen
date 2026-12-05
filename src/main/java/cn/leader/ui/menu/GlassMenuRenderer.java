package cn.leader.ui.menu;

import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.BailuTheme;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;

public final class GlassMenuRenderer {
    public static final String[] LABELS = {"单人游戏", "多人游戏", "材质包", "设置", "退出"};
    private static final float PANEL_WIDTH = 280;
    private static final float PANEL_HEIGHT = 284;
    private static final int BUTTON_TOP = 80;
    private static final int BUTTON_STEP = 46;

    public record Layout(float x, float y, float scale) {
        public int buttonX(int index) {
            return Math.round(x + (index == 4 ? 146 : 24) * scale);
        }

        public int buttonY(int index) {
            return Math.round(y + rowY(index) * scale);
        }

        public int buttonWidth(int index) {
            return Math.max(1, Math.round((index < 3 ? 232 : 110) * scale));
        }

        public int buttonHeight() {
            return Math.max(1, Math.round(38 * scale));
        }
    }

    public static Layout layout(int width, int height) {
        float scale = Math.max(0.1F, Math.min(1, Math.min((width - 32) / PANEL_WIDTH, (height - 32) / PANEL_HEIGHT)));
        float x = width >= 650 ? width * 0.12F : (width - PANEL_WIDTH * scale) / 2;
        return new Layout(x, (height - PANEL_HEIGHT * scale) / 2, scale);
    }

    public static void render(Canvas canvas, int width, int height, Layout layout, SkiaFont title, SkiaFont label,
                              float offsetX, float offsetY, float alpha, float[] hover) {
        SkiaRender.rect(canvas, 0, 0, width, height, 0xFF29344D);
        BailuTheme.drawBackground(canvas, width, height, 1, offsetX, offsetY);
        SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0, 0x00151E32, 0x44151E32);
        float x = layout.x();
        float y = layout.y();
        float w = PANEL_WIDTH * layout.scale();
        float h = PANEL_HEIGHT * layout.scale();
        float radius = 22 * layout.scale();
        SkiaRender.blurredRoundRect(canvas, x, y + 12 * layout.scale(), w, h, radius, 28 * layout.scale(),
                SkiaRender.alpha(0x500A1429, alpha));
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, x, y, w, h, radius);
            BailuTheme.drawGlassBackground(canvas, width, height, offsetX, offsetY);
            SkiaRender.roundRect(canvas, x, y, w, h, radius, 0x55172238);
            SkiaRender.verticalGradient(canvas, x, y, w, h, radius, 0x3DFFFFFF, 0x09FFFFFF);
            SkiaRender.horizontalGradient(canvas, x, y, w, h, radius, 0x14D9EFFF, 0x08E2CCFF);
        } finally {
            canvas.restore();
        }
        SkiaRender.gradientOutline(canvas, x + 0.5F, y + 0.5F, w - 1, h - 1, radius, 1,
                0xB9FFFFFF, 0x22D8E4FF);
        SkiaRender.roundRectOutline(canvas, x + 2, y + 2, w - 4, h - 4, Math.max(1, radius - 2), 0.5F, 0x1AFFFFFF);
        canvas.save();
        try {
            canvas.translate(x, y);
            canvas.scale(layout.scale(), layout.scale());
            BailuTheme.drawCrest(canvas, 25, 24, 23, alpha);
            title.drawStringCenteredY(canvas, "Leader NextGen", 59, 36, SkiaRender.alpha(0xFFF9FBFF, alpha), true);
            SkiaRender.horizontalGradient(canvas, 24, 63, 232, 0.7F, 0, 0x55FFFFFF, 0x05FFFFFF);
            for (int i = 0; i < LABELS.length; i++) drawButton(canvas, label, i, hover[i], alpha);
        } finally {
            canvas.restore();
        }
    }


    private static void drawButton(Canvas canvas, SkiaFont font, int index, float hover, float alpha) {
        float x = index == 4 ? 146 : 24;
        float y = rowY(index);
        float w = index < 3 ? 232 : 110;
        float h = 38;
        SkiaRender.verticalGradient(canvas, x, y, w, h, 10,
                SkiaRender.alpha(index == 0 ? 0x609BD1EC : index == 2 ? 0x4454AD9B : 0x25FFFFFF, alpha),
                SkiaRender.alpha(index == 0 ? 0x3EABA9E0 : index == 2 ? 0x253C776B : 0x0CFFFFFF, alpha));
        SkiaRender.roundRect(canvas, x, y, w, h, 10, SkiaRender.alpha(0x28FFFFFF, alpha * hover));
        SkiaRender.gradientOutline(canvas, x + 0.4F, y + 0.4F, w - 0.8F, h - 0.8F, 10, 0.8F,
                SkiaRender.alpha(index == 0 ? 0x99E5F5FF : 0x55FFFFFF, alpha),
                SkiaRender.alpha(0x20FFFFFF, alpha));
        if (hover > 0.01F) {
            SkiaRender.roundRectOutline(canvas, x, y, w, h, 10, 1,
                    SkiaRender.alpha(0x90E6F5FF, hover * alpha));
        }
        float textX = index < 3 ? x + 39 : x + (w - font.getStringWidth(LABELS[index])) / 2;
        font.drawStringCenteredY(canvas, LABELS[index], textX, y + h / 2,
                SkiaRender.alpha(0xFFF5F8FF, alpha), true);
        if (index < 3) {
            drawIcon(canvas, index, x + 16, y + 13, SkiaRender.alpha(0xFFE1EFFB, alpha));
            SkiaRender.line(canvas, x + w - 23, y + 16, x + w - 20, y + 19, 1.1F, SkiaRender.alpha(0xBBDDEEFF, alpha));
            SkiaRender.line(canvas, x + w - 20, y + 19, x + w - 23, y + 22, 1.1F, SkiaRender.alpha(0xBBDDEEFF, alpha));
        }
    }

    private static int rowY(int index) {
        return BUTTON_TOP + Math.min(index, 3) * BUTTON_STEP;
    }

    private static void drawIcon(Canvas canvas, int index, float x, float y, int color) {
        if (index == 0) {
            SkiaRender.line(canvas, x + 2, y, x + 10, y + 6, 1.2F, color);
            SkiaRender.line(canvas, x + 10, y + 6, x + 2, y + 12, 1.2F, color);
            SkiaRender.line(canvas, x + 2, y + 12, x + 2, y, 1.2F, color);
        } else if (index == 1) {
            SkiaRender.circle(canvas, x + 4, y + 3, 2.2F, color);
            SkiaRender.circle(canvas, x + 11, y + 4, 1.7F, color);
            SkiaRender.roundRectOutline(canvas, x, y + 7, 8, 5, 2, 1, color);
            SkiaRender.line(canvas, x + 10, y + 8, x + 13, y + 10, 1.2F, color);
        } else {
            SkiaRender.roundRectOutline(canvas, x, y, 12, 12, 2, 1.1F, color);
            SkiaRender.line(canvas, x + 1, y + 8, x + 5, y + 5, 1, color);
            SkiaRender.line(canvas, x + 5, y + 5, x + 11, y + 10, 1, color);
        }
    }

    private GlassMenuRenderer() {
    }
}

