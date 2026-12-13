package cn.leader.ui.hud;

import cn.leader.util.render.SkiaRender;
import cn.leader.ui.skia.Backdrop;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.FilterBlurMode;
import org.jetbrains.skija.MaskFilter;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.PaintStrokeCap;
import org.jetbrains.skija.Path;

public final class RaindropGlass {
    public static final int TEXT = 0xFFF5F9FF;
    public static final int SUBTITLE = 0xE2D3E0F3;
    public static final int CYAN = 0xFF4DE9F2;
    public static final int MINT = 0xFF80EDAF;
    public static final int GOLD = 0xFFFFD477;
    public static final int ROSE = 0xFFFF898E;

    public static float radius(float width, float height) {
        return Math.min(6F, Math.min(width, height) * 0.31F);
    }

    public record Effects(float shadowRadius, float shadowAlpha, float glowRadius, float glowAlpha) {
        public static final Effects NONE = new Effects(0F, 0F, 0F, 0F);
    }

    public static boolean backing(Canvas canvas, Path shape, float alpha, int tint, Effects effects, Backdrop backdrop) {
        if (alpha <= 0.01F || shape.isEmpty()) return false;
        if (effects.shadowAlpha() > 0F || effects.glowAlpha() > 0F) {
            canvas.save();
            try {
                canvas.clipPath(shape, ClipMode.DIFFERENCE, true);
                if (effects.shadowAlpha() > 0F) {
                    canvas.translate(0F, 0.7F);
                    SkiaRender.blurredPath(canvas, shape, effects.shadowRadius() * 0.65F,
                            SkiaRender.alpha(0xFF080E1D, effects.shadowAlpha() * 0.46F * alpha));
                    canvas.translate(0F, -0.7F);
                }
                if (effects.glowAlpha() > 0F) {
                    SkiaRender.blurredPath(canvas, shape, effects.glowRadius() * 0.58F,
                            SkiaRender.alpha(tint, effects.glowAlpha() * 0.48F * alpha));
                }
            } finally {
                canvas.restore();
            }
        }
        if (backdrop == null || !backdrop.isReady()) return false;
        canvas.save();
        try {
            canvas.clipPath(shape, ClipMode.INTERSECT, true);
            backdrop.drawClipped(canvas, 0.96F * alpha);
        } finally {
            canvas.restore();
        }
        return true;
    }

    static void finish(Canvas canvas, float x, float y, float width, float height, float radius, float alpha, boolean frosted) {
        // Preserve the underlying sky/terrain hue. The darker fallback also works without a backdrop.
        SkiaRender.verticalGradient(canvas, x, y, width, height, radius,
                SkiaRender.alpha(frosted ? 0x1D1A3046 : 0x38354B67, alpha),
                SkiaRender.alpha(frosted ? 0x27162843 : 0x48202F48, alpha));
        if (width > 8 && height > 6) {
            SkiaRender.horizontalGradient(canvas, x + radius, y + 0.25F, width - 2F * radius, 0.45F, 0.2F,
                    SkiaRender.alpha(0x1DDCEBFF, alpha), 0x00DCEBFF);
        }
    }

    public static void handle(Canvas canvas, float right, float bottom, boolean dragging) {
        float r = 5.5F;
        try (Path corner = new Path();
             Paint pen = new Paint().setAntiAlias(true).setStroke(true).setStrokeWidth(1.25F)
                     .setStrokeCap(PaintStrokeCap.ROUND).setColor(dragging ? CYAN : 0x78B9CFE8)) {
            corner.moveTo(right - r - 1.2F, bottom).lineTo(right - r, bottom)
                    .quadTo(right, bottom, right, bottom - r).lineTo(right, bottom - r - 1.2F);
            canvas.drawPath(corner, pen);
        }
    }

    public static void ring(Canvas canvas, float x, float y, float radius, int color, Effects effects) {
        ring(canvas, x, y, radius, color, effects, 1F);
    }

    public static void ring(Canvas canvas, float x, float y, float radius, int color, Effects effects, float remaining) {
        float degrees = 360F * Math.clamp(remaining, 0F, 1F);
        if (degrees < 360F) SkiaRender.circleOutline(canvas, x, y, radius, 1.15F, 0x42B5C9E2);
        if (degrees <= 0F) return;
        try (Paint pen = new Paint().setAntiAlias(true).setStroke(true).setStrokeCap(PaintStrokeCap.ROUND)) {
            if (effects.glowAlpha() > 0F) {
                float sigma = Math.clamp(effects.glowRadius() * 0.105F, 0.55F, 2.6F);
                try (MaskFilter blur = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)) {
                    pen.setMaskFilter(blur).setStrokeWidth(2.1F).setColor(SkiaRender.alpha(color, effects.glowAlpha()));
                    canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90F, degrees, false, pen);
                    pen.setMaskFilter(null);
                }
            }
            pen.setStrokeWidth(1.35F).setColor(color);
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90F, degrees, false, pen);
        }
    }

    private RaindropGlass() {}
}
