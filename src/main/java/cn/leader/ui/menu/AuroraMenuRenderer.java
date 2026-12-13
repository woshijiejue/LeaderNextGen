package cn.leader.ui.menu;

import cn.leader.Client;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.skia.SkiaManager;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;

public final class AuroraMenuRenderer {
    private static final float PANEL_WIDTH = 380F;
    private static final float PANEL_HEIGHT = 412F;
    private static final float ROW_TOP = 104F;
    private static final float ROW_STEP = 52F;
    private static final float ROW_HEIGHT = 46F;
    private static final float ROW_WIDTH = 324F;
    private static final float HALF_WIDTH = 156F;
    private static final float CHIP_TOP = 352F;
    private static final float PAD = 28F;

    public record Layout(float x, float y, float scale) {
        public int buttonX(int index) {
            return Math.round(x + (index >= 3 ? (index == 4 ? 196F : PAD) : PAD) * scale);
        }

        public int buttonY(int index) {
            return Math.round(y + (index >= 3 ? ROW_TOP + 3F * ROW_STEP : ROW_TOP + index * ROW_STEP) * scale);
        }

        public int buttonWidth(int index) {
            return Math.max(1, Math.round((index >= 3 ? HALF_WIDTH : ROW_WIDTH) * scale));
        }

        public int buttonHeight() {
            return Math.max(1, Math.round(ROW_HEIGHT * scale));
        }

        public int chipX(int index) {
            return Math.round(x + (index == 0 ? PAD : 216F) * scale);
        }

        public int chipY() {
            return Math.round(y + CHIP_TOP * scale);
        }

        public int chipWidth(int index) {
            return Math.max(1, Math.round((index == 0 ? 180F : 136F) * scale));
        }

        public int chipHeight() {
            return Math.max(1, Math.round(30F * scale));
        }
    }

    public static Layout layout(int width, int height) {
        float scale = Math.max(0.1F, Math.min(1F,
                Math.min((width - 40F) / PANEL_WIDTH, (height - 40F) / PANEL_HEIGHT)));
        float x = width >= 780 ? width * 0.11F : (width - PANEL_WIDTH * scale) * 0.5F;
        return new Layout(x, (height - PANEL_HEIGHT * scale) * 0.5F, scale);
    }

    public static float rise(float progress) {
        return (1F - easeOutCubic(progress)) * 18F;
    }

    public static void render(Canvas canvas, int width, int height, Layout layout, float offsetX, float offsetY,
                              float progress, float[] hover, float mouseX, float mouseY,
                              String styleText, String accountText) {
        float time = AuroraTheme.time();
        AuroraTheme.drawScene(canvas, width, height, offsetX, offsetY, time);

        SkiaManager manager = Client.instance == null ? null : Client.instance.getSkiaManager();
        boolean frosted = false;
        if (manager != null && manager.skia.isAvailable()) {
            manager.backdrop().capture(manager.skia, 2, 30F);
            frosted = manager.backdrop().isReady();
        }

        float appear = clamp(progress * 1.12F);
        float rise = rise(progress);
        float x = layout.x();
        float y = layout.y() + rise;
        float w = PANEL_WIDTH * layout.scale();
        float h = PANEL_HEIGHT * layout.scale();
        float radius = 30F * layout.scale();

        if (appear > 0.01F) {
            SkiaRender.blurredRoundRect(canvas, x, y + 8F * layout.scale(), w, h, radius, 32F * layout.scale(),
                    SkiaRender.alpha(0x40020810, appear));
            canvas.save();
            try {
                SkiaRender.clipRoundRect(canvas, x, y, w, h, radius);
                if (frosted) manager.backdrop().drawClipped(canvas, appear);
                else SkiaRender.rect(canvas, x, y, w, h, SkiaRender.alpha(0xC40A1220, appear));
                SkiaRender.rect(canvas, x, y, w, h, SkiaRender.alpha(0x38091325, appear));
                SkiaRender.horizontalGradient(canvas, x, y, w, h, 0,
                        SkiaRender.alpha(0x127FE7FF, appear), SkiaRender.alpha(0x0EA98BFF, appear));
                SkiaRender.verticalGradient(canvas, x, y, w, h, 0,
                        SkiaRender.alpha(0x0AFFFFFF, appear), 0x00FFFFFF);
            } finally {
                canvas.restore();
            }
            SkiaRender.horizontalGradient(canvas, x + radius * 0.55F, y + 0.6F, w - radius * 1.1F, 0.8F, 0,
                    0x00FFFFFF, SkiaRender.alpha(0x5EFFFFFF, appear));
            SkiaRender.horizontalGradient(canvas, x + radius * 0.55F, y + 0.6F, w - radius * 1.1F, 0.8F, 0,
                    SkiaRender.alpha(0x5EFFFFFF, appear), 0x00FFFFFF);
            SkiaRender.roundRectOutline(canvas, x + 0.35F, y + 0.35F, w - 0.7F, h - 0.7F, radius, 0.7F,
                    SkiaRender.alpha(0x20FFFFFF, appear));
        }

        canvas.save();
        try {
            canvas.translate(x, y);
            canvas.scale(layout.scale(), layout.scale());
            drawHeader(canvas, clamp(progress * 1.5F));
            for (int i = 0; i < GlassMenuRenderer.LABELS.length; i++) {
                float reveal = clamp((progress - i * 0.055F) / 0.72F);
                drawButton(canvas, i, reveal, hover[i]);
            }
            drawChips(canvas, clamp(progress * 1.5F), styleText, accountText, layout, mouseX, mouseY - rise);
            drawFooter(canvas, clamp(progress * 1.5F));
        } finally {
            canvas.restore();
        }
    }

    private static void drawHeader(Canvas canvas, float alpha) {
        drawCrest(canvas, 46F, 45F, 13F, alpha);
        drawTracked(canvas, Fonts.semibold(17F), "LEADER NEXGEN", 72F, 40F, 1.2F,
                SkiaRender.alpha(AuroraTheme.TEXT, alpha), false);
        drawTracked(canvas, Fonts.medium(6.6F), "AURORA GLASS", 72.6F, 57.5F, 1.9F,
                SkiaRender.alpha(0x94A9B8D6, alpha), false);
        SkiaRender.horizontalGradient(canvas, PAD, 86F, 324F, 0.7F, 0,
                SkiaRender.alpha(0x2AFFFFFF, alpha), 0x00FFFFFF);
    }

    private static void drawCrest(Canvas canvas, float cx, float cy, float r, float alpha) {
        SkiaRender.circle(canvas, cx, cy, r, SkiaRender.alpha(0x0FFFFFFF, alpha));
        SkiaRender.circleOutline(canvas, cx, cy, r, 0.7F, SkiaRender.alpha(0x38FFFFFF, alpha));
        SkiaRender.circle(canvas, cx, cy, r * 0.34F, SkiaRender.alpha(0xC2CFF6FF, alpha));
        SkiaRender.circle(canvas, cx - r * 0.12F, cy - r * 0.14F, r * 0.15F,
                SkiaRender.alpha(0xFFFFFFFF, alpha));
    }

    private static void drawButton(Canvas canvas, int index, float reveal, float hover) {
        if (reveal <= 0.01F) return;
        float x = rowX(index);
        float y = rowY(index) + (1F - easeOutCubic(reveal)) * 10F;
        float w = rowWidth(index);
        float h = ROW_HEIGHT;
        boolean primary = index == 0;
        float hot = hover * reveal;

        if (primary) {
            SkiaRender.verticalGradient(canvas, x, y, w, h, 14F,
                    SkiaRender.alpha(0x3AA6DEFF, reveal), SkiaRender.alpha(0x20A98BFF, reveal));
            SkiaRender.roundRect(canvas, x + 1.2F, y + 13F, 2.2F, h - 26F, 1.1F,
                    SkiaRender.alpha(0x9AC8F3FF, reveal));
        } else {
            SkiaRender.roundRect(canvas, x, y, w, h, 14F,
                    SkiaRender.alpha(0x0AFFFFFF, reveal * 0.72F));
        }
        if (hot > 0.01F) {
            SkiaRender.roundRect(canvas, x, y, w, h, 14F,
                    SkiaRender.alpha(primary ? 0x14FFFFFF : 0x0EFFFFFF, hot));
        }
        SkiaRender.roundRectOutline(canvas, x + 0.35F, y + 0.35F, w - 0.7F, h - 0.7F, 14F, 0.7F,
                SkiaRender.alpha(primary ? 0x40D8F1FF : 0x16FFFFFF, reveal + hot * 0.3F));

        float iconX = x + (index >= 3 ? 19F : 21F);
        float cy = y + h * 0.5F;
        drawIcon(canvas, index, iconX, cy, SkiaRender.alpha(0xF0F7FF, reveal));

        SkiaFont font = primary ? Fonts.semibold(12.5F) : Fonts.medium(11.8F);
        float textX = x + (index >= 3 ? 35F : 38F);
        font.drawStringCenteredY(canvas, GlassMenuRenderer.LABELS[index], textX, cy,
                SkiaRender.alpha(primary ? 0xFFFFFFFF : 0xFFDCE6F6, reveal * (0.94F + 0.06F * hot)), false);

        float chevronX = x + w - 15F;
        SkiaRender.line(canvas, chevronX - 3F, cy - 3F, chevronX, cy, 1.1F,
                SkiaRender.alpha(primary ? 0x99E6F6FF : 0x66FFFFFF, reveal));
        SkiaRender.line(canvas, chevronX, cy, chevronX - 3F, cy + 3F, 1.1F,
                SkiaRender.alpha(primary ? 0x99E6F6FF : 0x66FFFFFF, reveal));
    }

    private static void drawIcon(Canvas canvas, int index, float x, float y, int color) {
        switch (index) {
            case 0 -> {
                SkiaRender.line(canvas, x - 3F, y - 6F, x + 6F, y, 1.3F, color);
                SkiaRender.line(canvas, x + 6F, y, x - 3F, y + 6F, 1.3F, color);
                SkiaRender.line(canvas, x - 3F, y + 6F, x - 3F, y - 6F, 1.3F, color);
            }
            case 1 -> {
                SkiaRender.circle(canvas, x - 3F, y - 4F, 2.3F, color);
                SkiaRender.circle(canvas, x + 4F, y - 3F, 1.7F, color);
                SkiaRender.line(canvas, x - 6F, y + 5F, x, y + 5F, 1.1F, color);
                SkiaRender.line(canvas, x + 1.5F, y + 4.5F, x + 6F, y + 4.5F, 1F, color);
            }
            case 2 -> {
                SkiaRender.roundRectOutline(canvas, x - 6F, y - 1F, 10F, 8F, 2F, 1.05F, color);
                SkiaRender.roundRectOutline(canvas, x - 3F, y - 6F, 10F, 8F, 2F, 0.95F,
                        SkiaRender.alpha(color, 0.5F));
                SkiaRender.circle(canvas, x - 2F, y + 2.5F, 0.9F, color);
            }
            case 3 -> {
                SkiaRender.circleOutline(canvas, x, y, 4.2F, 1.1F, color);
                SkiaRender.circle(canvas, x, y, 1.4F, color);
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4.0D;
                    float inner = 6F;
                    SkiaRender.line(canvas,
                            x + (float) Math.cos(angle) * inner, y + (float) Math.sin(angle) * inner,
                            x + (float) Math.cos(angle) * 7.4F, y + (float) Math.sin(angle) * 7.4F, 1F, color);
                }
            }
            default -> {
                SkiaRender.roundRectOutline(canvas, x - 5F, y - 6F, 7F, 12F, 1.5F, 1.05F, color);
                SkiaRender.line(canvas, x + 3F, y, x + 7F, y, 1.1F, color);
                SkiaRender.line(canvas, x + 7F, y, x + 4.5F, y - 2.2F, 0.95F, color);
                SkiaRender.line(canvas, x + 7F, y, x + 4.5F, y + 2.2F, 0.95F, color);
            }
        }
    }

    private static void drawChips(Canvas canvas, float alpha, String styleText, String accountText,
                                  Layout layout, float mouseX, float mouseY) {
        boolean styleHot = inside(mouseX, mouseY, layout.chipX(0), layout.chipY(), layout.chipWidth(0), layout.chipHeight());
        boolean accountHot = inside(mouseX, mouseY, layout.chipX(1), layout.chipY(), layout.chipWidth(1), layout.chipHeight());
        drawChip(canvas, PAD, CHIP_TOP, 180F, styleText, styleHot, alpha, true);
        drawChip(canvas, 216F, CHIP_TOP, 136F, accountText, accountHot, alpha, false);
    }

    private static void drawChip(Canvas canvas, float x, float y, float w, String text,
                                 boolean hot, float alpha, boolean theme) {
        float h = 30F;
        SkiaRender.roundRect(canvas, x, y, w, h, 15F,
                SkiaRender.alpha(hot ? 0x16FFFFFF : 0x08FFFFFF, alpha));
        SkiaRender.roundRectOutline(canvas, x + 0.35F, y + 0.35F, w - 0.7F, h - 0.7F, 15F, 0.7F,
                SkiaRender.alpha(hot ? 0x4AFFFFFF : 0x1AFFFFFF, alpha));
        float circleY = y + h * 0.5F;
        if (theme) {
            SkiaRender.circle(canvas, x + 15F, circleY, 3.6F, SkiaRender.alpha(0xCC7FE7FF, alpha));
            SkiaRender.circle(canvas, x + 15F, circleY, 1.4F, SkiaRender.alpha(0xFFFFFFFF, alpha));
        } else {
            SkiaRender.circleOutline(canvas, x + 15F, circleY - 2F, 2.4F, 0.9F, SkiaRender.alpha(0xCCDFF3FF, alpha));
            SkiaRender.line(canvas, x + 10.8F, circleY + 4F, x + 19.2F, circleY + 4F, 0.9F,
                    SkiaRender.alpha(0xCCDFF3FF, alpha));
        }
        SkiaFont font = Fonts.medium(8.4F);
        font.drawStringCenteredY(canvas, fit(font, text, w - 36F), x + 25F, circleY,
                SkiaRender.alpha(hot ? 0xFFFFFFFF : 0xFFCBDAEE, alpha), false);
    }

    private static void drawFooter(Canvas canvas, float alpha) {
        SkiaFont font = Fonts.number(6.4F);
        String label = "LEADER NEXGEN   ·   v" + Client.version + "   ·   MC " + Client.minecraftVersion;
        drawTracked(canvas, font, label, 190F - trackedWidth(font, label, 0.5F) * 0.5F, 396F, 0.5F,
                SkiaRender.alpha(0x59A9B8D6, alpha), false);
    }

    private static void drawTracked(Canvas canvas, SkiaFont font, String text, float x, float centerY,
                                    float tracking, int color, boolean shadow) {
        float cursor = x;
        for (int i = 0; i < text.length(); i++) {
            String glyph = String.valueOf(text.charAt(i));
            font.drawStringCenteredY(canvas, glyph, cursor, centerY, color, shadow);
            cursor += font.getStringWidth(glyph) + tracking;
        }
    }

    private static float trackedWidth(SkiaFont font, String text, float tracking) {
        float width = 0F;
        for (int i = 0; i < text.length(); i++) {
            width += font.getStringWidth(String.valueOf(text.charAt(i))) + tracking;
        }
        return Math.max(0F, width - tracking);
    }

    private static String fit(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String ellipsis = "...";
        float limit = maxWidth - font.getStringWidth(ellipsis);
        int end = text.length();
        while (end > 0 && font.getStringWidth(text.substring(0, end)) > limit) end--;
        return text.substring(0, end) + ellipsis;
    }

    private static boolean inside(float mouseX, float mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static float rowX(int index) {
        return index == 4 ? 196F : PAD;
    }

    private static float rowY(int index) {
        return ROW_TOP + (index >= 3 ? 3F * ROW_STEP : index * ROW_STEP);
    }

    private static float rowWidth(int index) {
        return index >= 3 ? HALF_WIDTH : ROW_WIDTH;
    }

    private static float clamp(float value) {
        return Math.max(0F, Math.min(1F, value));
    }

    private static float easeOutCubic(float value) {
        float progress = clamp(value);
        float inverse = 1F - progress;
        return 1F - inverse * inverse * inverse;
    }

    private AuroraMenuRenderer() {
    }
}
