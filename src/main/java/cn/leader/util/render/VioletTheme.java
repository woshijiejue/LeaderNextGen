package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.module.impl.visual.HUD;
import cn.leader.ui.font.FontManager;
import cn.leader.ui.font.base.SkiaFont;
import org.jetbrains.skija.Canvas;

public final class VioletTheme {
    public static final String NAME = "Violet";
    public static final int BACKGROUND = 0xDF111419;
    public static final int SURFACE = 0x8215191D;
    public static final int HOVER = 0xFF2A2D31;
    public static final int TEXT = 0xFFF4F4F5;
    public static final int MUTED = 0xFFC4C6CB;
    public static final int BORDER = 0x557B8186;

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
        return active() || hud != null && hud.isEnabled() && hud.isViolet();
    }

    public static int accent(int index) {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var hud = manager == null ? null : manager.getModule(HUD.class);
        return hud == null ? 0xFF9A63FF : hud.getColor(index);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha) {
        PanelRenderer.drawEffects(canvas, x, y, width, height, 5F, alpha, accent(0), true);
        SkiaRender.roundRect(canvas, x, y, width, height, 5F, SkiaRender.alpha(0x68101816, alpha));
        SkiaRender.roundRectOutline(canvas, x + 0.5F, y + 0.5F, width - 1F, height - 1F,
                4.5F, 0.85F, SkiaRender.alpha(0x66DBE7E0, alpha));
        SkiaRender.roundRectOutline(canvas, x + 2F, y + 2F, width - 4F, height - 4F,
                3F, 0.55F, SkiaRender.alpha(0x44B0BDB5, alpha));
    }

    public static String fit(SkiaFont font, String text, float width) {
        if (text.isEmpty()) return text;
        if (font.getStringWidth(text) <= width) return text;
        String ellipsis = "\u2026";
        if (font.getStringWidth(ellipsis) > width) return "";
        int end = text.length();
        do {
            end = text.offsetByCodePoints(end, -1);
        } while (font.getStringWidth(text.substring(0, end) + ellipsis) > width);
        return text.substring(0, end) + ellipsis;
    }

    public static SkiaFont font(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.POPPINS, FontManager.Weight.MEDIUM, size);
    }

    public static SkiaFont semibold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.POPPINS, FontManager.Weight.SEMIBOLD, size);
    }

    public static int shade(int color, float amount) {
        int red = Math.round(((color >>> 16) & 0xFF) * amount);
        int green = Math.round(((color >>> 8) & 0xFF) * amount);
        int blue = Math.round((color & 0xFF) * amount);
        return (color & 0xFF000000) | (red << 16) | (green << 8) | blue;
    }

    private VioletTheme() {
    }
}
