package cn.leader.util.render;

import cn.leader.module.impl.visual.HUD;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.skia.SkiaManager;
import cn.leader.util.IMinecraft;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.RRect;

public final class PanelRenderer implements IMinecraft {

    public static float radius() {
        if (MonolithTheme.active()) return MonolithTheme.RADIUS;
        HUD hud = instance.getModuleManager().getModule(HUD.class);
        float radius = hud == null ? 6.0F : hud.radius.getValue();
        return AuroraTheme.active() ? Math.max(radius, 11.0F) : radius;
    }

    public static int background(float alpha) {
        return SkiaRender.alpha(0xFF101014, backgroundOpacity() * alpha);
    }

    private static float backgroundOpacity() {
        HUD hud = instance.getModuleManager().getModule(HUD.class);
        return hud == null ? 0.55F : hud.backgroundAlpha.getValue();
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height) {
        panel(canvas, x, y, width, height, radius(), 1.0F, 0, true);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float radius, float alpha) {
        panel(canvas, x, y, width, height, radius, alpha, 0, true);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float radius, float alpha, int glowColor) {
        panel(canvas, x, y, width, height, radius, alpha, glowColor, true);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float radius,
                             float alpha, int glowColor, boolean postProcessing) {
        if (width <= 0 || height <= 0 || alpha <= 0.01F) return;
        if (MonolithTheme.active()) {
            MonolithTheme.panel(canvas, x, y, width, height, alpha, false);
            return;
        }
        if (postProcessing) {
            drawEffects(canvas, x, y, width, height, radius, alpha, glowColor, false);
        }
        if (AuroraTheme.active()) {
            SkiaRender.roundRect(canvas, x, y, width, height, radius, SkiaRender.alpha(0x4A0B1426, alpha));
            SkiaRender.horizontalGradient(canvas, x, y, width, height, radius,
                    SkiaRender.alpha(0x0E7FE7FF, alpha), SkiaRender.alpha(0x0AA98BFF, alpha));
            SkiaRender.roundRectOutline(canvas, x + 0.35F, y + 0.35F, width - 0.7F, height - 0.7F, radius, 0.6F,
                    SkiaRender.alpha(0x1CFFFFFF, alpha));
            SkiaRender.horizontalGradient(canvas, x + radius, y + 0.4F, (width - radius * 2F) * 0.5F, 0.6F, 0,
                    0x00FFFFFF, SkiaRender.alpha(0x4AFFFFFF, alpha));
            SkiaRender.horizontalGradient(canvas, x + width * 0.5F, y + 0.4F, (width - radius * 2F) * 0.5F, 0.6F, 0,
                    SkiaRender.alpha(0x4AFFFFFF, alpha), 0x00FFFFFF);
            return;
        }
        SkiaRender.roundRect(canvas, x, y, width, height, radius, background(alpha));
        SkiaRender.roundRectOutline(canvas, x + 0.25F, y + 0.25F, width - 0.5F, height - 0.5F, radius, 0.5F,
                SkiaRender.alpha(0xFFFFFFFF, 0.06F * alpha));
    }

    public static void drawEffects(Canvas canvas, float x, float y, float width, float height, float radius,
                                   float alpha, int glowColor, boolean requireFrostedCards) {
        drawEffects(canvas, x, y, width, height, radius, alpha, glowColor, requireFrostedCards, 1F);
    }

    public static void drawEffects(Canvas canvas, float x, float y, float width, float height, float radius,
                                   float alpha, int glowColor, boolean requireFrostedCards, float glowStrength) {
        if (width <= 0F || height <= 0F || alpha <= 0.01F) return;
        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        SkiaManager skia = instance.getSkiaManager();
        boolean blur = hasBackdrop(post, skia, requireFrostedCards);
        if (post == null || !(blur || post.shadowActive() || post.glowActive())) return;
        try (Path shape = new Path()) {
            shape.addRRect(RRect.makeXYWH(x, y, width, height, radius));
            drawEffects(canvas, shape, alpha, glowColor, post, skia, blur, glowStrength);
        }
    }

    public static void drawFrostedEffects(Canvas canvas, Path shape, float alpha, int glowColor) {
        if (alpha <= 0.01F || shape.isEmpty()) return;
        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        if (post == null) return;
        SkiaManager skia = instance.getSkiaManager();
        drawEffects(canvas, shape, alpha, glowColor, post, skia, hasBackdrop(post, skia, true), 1F);
    }

    private static boolean hasBackdrop(PostProcessing post, SkiaManager skia, boolean requireFrostedCards) {
        return post != null && post.blurActive() && skia != null
                && (requireFrostedCards ? skia.hasFrostedCards() : skia.backdrop().isReady());
    }

    private static void drawEffects(Canvas canvas, Path shape, float alpha, int glowColor,
                                    PostProcessing post, SkiaManager skia, boolean blur, float glowStrength) {
        boolean glow = glowStrength > 0F && post.glowActive();
        if (post.shadowActive() || glow) {
            canvas.save();
            try {
                canvas.clipPath(shape, ClipMode.DIFFERENCE, true);
                if (post.shadowActive()) {
                    canvas.translate(0F, 1F);
                    SkiaRender.blurredPath(canvas, shape, post.shadowRadius.getValue(),
                            SkiaRender.alpha(0xFF000000, post.shadowAlpha.getValue() * alpha));
                    canvas.translate(0F, -1F);
                }
                if (glow) {
                    int color = glowColor == 0 ? accent(0) : glowColor;
                    SkiaRender.blurredPath(canvas, shape, post.glowRadius.getValue(),
                            SkiaRender.alpha(color | 0xFF000000, post.glowAlpha.getValue() * alpha * glowStrength));
                }
            } finally {
                canvas.restore();
            }
        }

        if (blur) {
            canvas.save();
            try {
                canvas.clipPath(shape, ClipMode.INTERSECT, true);
                skia.backdrop().drawClipped(canvas, alpha);
            } finally {
                canvas.restore();
            }
        }
    }

    public static void terrainPanel(Canvas canvas, float x, float y, float width, float height, float alpha) {
        float opacity = backgroundOpacity() * alpha;
        if (width <= 0.5F || height <= 0.5F || opacity <= 0.01F) return;
        float radius = Math.min(2F, radius());
        SkiaRender.roundRect(canvas, x, y, width, height, radius, SkiaRender.alpha(TerrainTheme.SHADE, opacity));
        SkiaRender.roundRectOutline(canvas, x + 0.25F, y + 0.25F, width - 0.5F, height - 0.5F, radius, 0.5F,
                SkiaRender.alpha(TerrainTheme.RULE, opacity));
    }

    public static int accent(int index) {
        if (MonolithTheme.active()) return MonolithTheme.ACCENT;
        HUD hud = instance.getModuleManager().getModule(HUD.class);
        return hud == null ? 0xFF8A5CFF : hud.getColor(index);
    }

    private PanelRenderer() {
    }
}
