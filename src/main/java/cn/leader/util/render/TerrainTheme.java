package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.ui.font.FontManager;
import cn.leader.ui.font.base.SkiaFont;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;

public final class TerrainTheme {
    public static final String NAME = "Terrain";
    public static final int SHADE = 0xFF0C1721;
    public static final int SLATE = 0xFF152630;
    public static final int SURFACE = 0xFF1E333E;
    public static final int HOVER = 0xFF2A4550;
    public static final int EDGE = 0xFF3B5860;
    public static final int RULE = 0x5C6B9195;
    public static final int TEXT = 0xFFEAF3F0;
    public static final int MUTED = 0xFFA8BEBF;
    public static final int ACCENT = 0xFF9EE4C8;
    public static final int ACCENT_DARK = 0xFF17362F;

    public static boolean active() {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var settings = manager == null ? null : manager.getModule(ClientSetting.class);
        return settings != null && settings.style.is(NAME);
    }

    public static SkiaFont mono(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.JETBRAINS_MONO, FontManager.Weight.REGULAR, size);
    }

    public static void mark(Canvas canvas, float x, float y, float size) {
        float right = x + size;
        float middle = x + size / 2F;
        float shoulder = y + size * 0.25F;
        float seam = y + size * 0.5F;
        float lower = y + size * 0.75F;
        float bottom = y + size;
        try (Path face = new Path(); Paint paint = new Paint().setAntiAlias(true)) {
            face.moveTo(middle, y).lineTo(right, shoulder).lineTo(middle, seam).lineTo(x, shoulder).closePath();
            canvas.drawPath(face, paint.setColor(ACCENT));
            face.rewind().moveTo(x, shoulder).lineTo(middle, seam).lineTo(middle, bottom).lineTo(x, lower).closePath();
            canvas.drawPath(face, paint.setColor(0xFF5F9E91));
            face.rewind().moveTo(middle, seam).lineTo(right, shoulder).lineTo(right, lower).lineTo(middle, bottom).closePath();
            canvas.drawPath(face, paint.setColor(0xFF387065));
        }
    }

    private TerrainTheme() {
    }
}
