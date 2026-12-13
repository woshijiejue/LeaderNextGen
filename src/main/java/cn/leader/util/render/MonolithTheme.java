package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.module.impl.visual.HUD;
import cn.leader.ui.font.FontManager;
import cn.leader.ui.font.base.SkiaFont;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;

public final class MonolithTheme {
    public static final String NAME = "Monolith";
    public static final float RADIUS = 7F;
    public static final float CONTROL_RADIUS = 4F;

    public static final int SURFACE = 0xF21A1C29;
    public static final int SURFACE_ALT = 0xFF292C3B;
    public static final int HOVER = 0xFF303343;
    public static final int TRACK = 0xFF383B4C;
    public static final int BORDER = 0x426F738A;
    public static final int BORDER_STRONG = 0xFF65697F;
    public static final int RULE = 0x36797E91;

    public static final int TEXT = 0xFFF2F0F8;
    public static final int MUTED = 0xFFC5C6D4;
    public static final int SUBTLE = 0xFFA1A5BB;

    public static final int ACCENT = 0xFFAFBEE8;
    public static final int LILAC = 0xFFC6B7E3;
    public static final int ROSE = 0xFFD9B7C8;
    public static final int ACCENT_SOFT = 0x25BDB5E5;
    public static final int ACCENT_DARK = 0xFF1F2233;
    public static final int SUCCESS = 0xFF34D399;
    public static final int WARNING = 0xFFF59E0B;
    public static final int DANGER = 0xFFEF4444;

    public static boolean active() {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var settings = manager == null ? null : manager.getModule(ClientSetting.class);
        return settings != null && settings.style.is(NAME);
    }

    public static boolean hudStyle() {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var hud = manager == null ? null : manager.getModule(HUD.class);
        return active() || (hud != null && hud.isEnabled() && hud.isMonolith());
    }

    public static SkiaFont regular(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.REGULAR, size);
    }

    public static SkiaFont medium(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.MEDIUM, size);
    }

    public static SkiaFont semibold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.SEMIBOLD, size);
    }

    public static SkiaFont bold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.BOLD, size);
    }

    public static SkiaFont mono(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.JETBRAINS_MONO, FontManager.Weight.REGULAR, size);
    }

    public static SkiaFont monoBold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.JETBRAINS_MONO, FontManager.Weight.BOLD, size);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha) {
        panel(canvas, x, y, width, height, alpha, false);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha, boolean lifted) {
        if (width <= 0.5F || height <= 0.5F || alpha <= 0.01F) return;
        float radius = Math.min(RADIUS, Math.min(width, height) * 0.5F);
        SkiaRender.roundRect(canvas, x, y + 1.3F, width, height, radius, SkiaRender.alpha(0x26080912, alpha));
        SkiaRender.roundRect(canvas, x, y, width, height, radius,
                SkiaRender.alpha(lifted ? 0xF2262737 : SURFACE, alpha));
        if (width <= 0.8F || height <= 0.8F) return;
        SkiaRender.roundRectOutline(canvas, x + 0.4F, y + 0.4F, width - 0.8F, height - 0.8F,
                radius - 0.3F, 0.75F, SkiaRender.alpha(BORDER, alpha));
    }

    public static void backdrop(Canvas canvas, float width, float height, float alpha) {
        if (width <= 0F || height <= 0F) return;
        SkiaRender.verticalGradient(canvas, 0F, 0F, width, height, 0F,
                SkiaRender.alpha(0xF0191D2B, alpha), SkiaRender.alpha(0xF0151620, alpha));
        canvas.save();
        try {
            canvas.scale(width, height);
            glow(canvas, 0.10F, 0.08F, 0.80F, 0x75546392, alpha);
            glow(canvas, 0.96F, 0.84F, 0.78F, 0x626D526E, alpha);
        } finally {
            canvas.restore();
        }
    }

    private static void glow(Canvas canvas, float x, float y, float radius, int color, float alpha) {
        SkiaRender.radialGradient(canvas, x, y, radius, SkiaRender.alpha(color, alpha), color & 0x00FFFFFF);
    }

    public static void spectrum(Canvas canvas, float x, float y, float width, float height, float alpha) {
        if (width <= 0F || height <= 0F || alpha <= 0.01F) return;
        SkiaRender.horizontalGradient(canvas, x, y, width, height, Math.min(width, height) * 0.5F,
                SkiaRender.alpha(ACCENT, alpha), SkiaRender.alpha(LILAC, alpha));
    }

    public static void mark(Canvas canvas, float x, float y, float size, float alpha) {
        try (Path shape = new Path();
             Paint paint = new Paint().setAntiAlias(true).setColor(SkiaRender.alpha(LILAC, alpha))) {
            shape.moveTo(x + 0.16F * size, y + 0.26F * size)
                    .lineTo(x + 0.44F * size, y + 0.08F * size)
                    .lineTo(x + 0.44F * size, y + 0.66F * size)
                    .lineTo(x + 0.87F * size, y + 0.66F * size)
                    .lineTo(x + 0.87F * size, y + 0.91F * size)
                    .lineTo(x + 0.16F * size, y + 0.91F * size)
                    .closePath();
            canvas.drawPath(shape, paint);
        }
    }

    public static String fit(SkiaFont font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0F) return "";
        if (font.getStringWidth(text) <= maxWidth) return text;
        if (font.getStringWidth("…") > maxWidth) return "";
        String trimmed = text;
        while (!trimmed.isEmpty() && font.getStringWidth(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.offsetByCodePoints(trimmed.length(), -1));
        }
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    private MonolithTheme() {
    }
}
