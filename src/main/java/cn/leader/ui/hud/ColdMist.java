package cn.leader.ui.hud;

import cn.leader.Client;
import cn.leader.module.impl.visual.HUD;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.WorldPalette;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.RRect;

public final class ColdMist {
    public static final int TEXT = 0xFFE7ECF1;
    public static final int SECONDARY = WorldPalette.SLATE;
    public static final int ACCENT = WorldPalette.SILVER;
    private static int sidebarTop;
    private static int sidebarBottom;
    private static int sidebarLeft;

    public static void setSidebarBounds(int left, int top, int bottom) {
        sidebarLeft = left;
        sidebarTop = top;
        sidebarBottom = bottom;
    }

    public static int sidebarTop() {
        return sidebarTop;
    }

    public static int sidebarBottom() {
        return sidebarBottom;
    }

    public static int sidebarLeft() {
        return sidebarLeft;
    }

    public static boolean hudStyle() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var hud = manager == null ? null : manager.getModule(HUD.class);
        return RaindropTheme.active() || hud != null && hud.isEnabled() && hud.isColdMist();
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha) {
        panel(canvas, x, y, width, height, alpha, 0F);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha, float progress) {
        if (width <= 0F || height <= 0F || alpha <= 0.01F) return;
        if (RaindropTheme.active()) {
            glass(canvas, x, y, width, height, alpha);
            if (progress > 0F) drawProgress(canvas, x, y, width, height, alpha, Math.clamp(progress, 0F, 1F));
            return;
        }
        float radius = Math.min(3F, height / 4F);
        var client = Client.instance;
        var skia = client == null ? null : client.getSkiaManager();
        boolean frosted = skia != null && skia.hasFrostedCards();
        if (frosted) {
            var window = IMinecraft.mc.getWindow();
            float scale = (float) window.getGuiScale();
            skia.backdrop().draw(canvas, x, y, width, height, radius,
                    skia.skia.getWidth() / scale, skia.skia.getHeight() / scale, alpha * 0.72F);
        }
        SkiaRender.verticalGradient(canvas, x, y, width, height, radius,
                SkiaRender.alpha(frosted ? 0x802C3744 : 0xAD2C3744, alpha),
                SkiaRender.alpha(WorldPalette.SHADOW, (frosted ? 0.62F : 0.79F) * alpha));
        SkiaRender.roundRectOutline(canvas, x, y, width, height, radius, 0.55F,
                SkiaRender.alpha(WorldPalette.SLATE, 0.28F * alpha));
        float fraction = Math.clamp(progress, 0F, 1F);
        if (fraction > 0F) drawProgress(canvas, x, y, width, height, alpha, fraction);
    }

    private static void glass(Canvas canvas, float x, float y, float width, float height, float alpha) {
        var hud = Client.instance.getModuleManager().getModule(HUD.class);
        float tint = hud.backgroundAlpha.getValue();
        alpha *= Math.min(1F, tint / 0.55F);
        if (alpha <= 0.01F) return;
        float radius = RaindropGlass.radius(width, height);
        var skia = Client.instance.getSkiaManager();
        boolean frosted;
        try (Path shape = new Path()) {
            shape.addRRect(RRect.makeXYWH(x, y, width, height, radius));
            frosted = RaindropGlass.backing(canvas, shape, alpha, RaindropTheme.ACCENT, skia.raindropHudEffects(),
                    skia.hasFrostedCards() ? skia.backdrop() : null);
        }
        RaindropGlass.finish(canvas, x, y, width, height, radius, alpha, frosted);
        if (tint > 0.55F) {
            SkiaRender.roundRect(canvas, x, y, width, height, radius,
                    SkiaRender.alpha(0xFF101F37, (tint - 0.55F) * alpha));
        }
    }

    private static void drawProgress(Canvas canvas, float x, float y, float width, float height,
                                     float alpha, float progress) {
        float inset = Math.min(4F, width * 0.10F);
        float barY = y + height - Math.min(1.7F, height * 0.18F);
        float start = x + inset;
        float track = width - 2F * inset;
        SkiaRender.line(canvas, start, barY, start + track, barY, 0.6F,
                SkiaRender.alpha(WorldPalette.SLATE, alpha * 0.23F));
        SkiaRender.line(canvas, start, barY, start + track * progress, barY, 0.65F,
                SkiaRender.alpha(ACCENT, alpha * 0.78F));
    }

    private ColdMist() {
    }
}
