package cn.leader.ui.hud;

import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.music.CloudMusic;
import cn.leader.ui.music.MusicArtwork;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Image;
import org.jetbrains.skija.Rect;
import org.jetbrains.skija.SamplingMode;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;

public final class MusicOverlayRenderer implements IMinecraft {
    private static final Matrix4f viewProjection = new Matrix4f();
    private static final Vector3f projected = new Vector3f();
    private static int lastSecond = -1;
    private static int lastDuration = -1;
    private static String timeLabel;
    private static final FittedText[] labels = new FittedText[6];

    static {
        Arrays.setAll(labels, index -> new FittedText());
    }

    public static float draw(Canvas canvas, boolean spatialLyrics, boolean coldMist, boolean terrain, boolean violet,
                             float left, float top, float width) {
        return draw(canvas, spatialLyrics, coldMist, terrain, violet, false, left, top, width);
    }

    public static float draw(Canvas canvas, boolean spatialLyrics, boolean coldMist, boolean terrain, boolean violet,
                             boolean monolith, float left, float top, float width) {
        String title = CloudMusic.title();
        boolean preview = title.isBlank();
        if (preview && !(mc.gui.screen() instanceof ChatScreen)) return 0;
        CloudMusic.LyricFrame lyrics = CloudMusic.lyricFrame();
        boolean showLyrics = !lyrics.current().isBlank() || !lyrics.next().isBlank();
        boolean attached = !coldMist && showLyrics && spatialLyrics && !mc.options.getCameraType().isFirstPerson()
                && drawSpatialLyrics(canvas, lyrics, width);
        boolean inCard = showLyrics && !attached;
        boolean compact = terrain || violet || monolith;
        float baseHeight = monolith ? 32F : compact ? 29F : 36F;
        float height = coldMist ? 49F : baseHeight + (inCard ? 28F : 0F);
        if (terrain) PanelRenderer.terrainPanel(canvas, left, top, width, height, 1F);
        else if (violet) VioletTheme.panel(canvas, left, top, width, height, 0.94F);
        else if (monolith) MonolithTheme.panel(canvas, left, top, width, height, 1F, true);
        else if (coldMist) ColdMist.panel(canvas, left, top, width, height, 1F, preview ? 0.65F : CloudMusic.playbackProgress());
        else Atmosphere.glass(canvas, left, top, width, height, 4, 0.85F);
        drawCover(canvas, left + 5, top + (monolith ? 5.5F : compact ? 4F : 5F), compact ? 21F : 26F, monolith);
        float textX = left + (compact ? 31F : 36F);
        float textWidth = left + width - textX - (compact ? 6F : 6F);
        int foreground = terrain ? TerrainTheme.TEXT : violet ? VioletTheme.TEXT : monolith ? MonolithTheme.TEXT : Atmosphere.WHITE;
        int secondary = terrain ? TerrainTheme.MUTED : violet ? VioletTheme.MUTED : monolith ? MonolithTheme.MUTED : Atmosphere.MIST;
        text(0, canvas, violet ? VioletTheme.semibold(8F) : monolith ? MonolithTheme.semibold(8F) : Fonts.semibold(8),
                preview ? "Music Overlay" : title, textX, top + (monolith ? 8.5F : compact ? 6.5F : 8F), textWidth, foreground);
        text(1, canvas, violet ? VioletTheme.font(7F) : monolith ? MonolithTheme.regular(6.8F) : Fonts.regular(7),
                CloudMusic.artist(), textX, top + (monolith ? 16F : compact ? 14F : 17F), textWidth, secondary);
        updateTime();
        text(2, canvas, terrain ? TerrainTheme.mono(6F) : monolith ? MonolithTheme.mono(6.2F) : Fonts.number(6), timeLabel, textX,
                top + (monolith ? 23F : compact ? 21F : 25F), textWidth, monolith ? MonolithTheme.SUBTLE : secondary);
        if (!coldMist) {
            float barY = top + (monolith ? 27.5F : compact ? 25.5F : 30F);
            float barH = monolith ? 1.5F : 0.8F;
            SkiaRender.rect(canvas, textX, barY, textWidth, barH,
                    terrain ? TerrainTheme.RULE : monolith ? MonolithTheme.TRACK : 0x428897AA);
            float progress = CloudMusic.playbackProgress();
            if (progress > 0F) SkiaRender.rect(canvas, textX, barY, textWidth * progress, barH,
                    terrain ? TerrainTheme.ACCENT : violet ? VioletTheme.accent(0) : monolith ? MonolithTheme.ACCENT : Atmosphere.WHITE);
        }
        if (coldMist) {
            float phase = lyrics.transition();
            SkiaFont lyricFont = Fonts.medium(7.5F);
            if (!lyrics.previous().isBlank() && phase < 0.5F) {
                text(5, canvas, lyricFont, lyrics.previous(), left + 6, top + 41, width - 12,
                        SkiaRender.alpha(ColdMist.TEXT, 1F - phase * 2F));
            }
            if (!lyrics.current().isBlank() && (phase >= 0.5F || lyrics.previous().isBlank())) {
                float alpha = lyrics.previous().isBlank() ? phase : phase * 2F - 1F;
                text(3, canvas, lyricFont, lyrics.current(), left + 6, top + 41, width - 12,
                        SkiaRender.alpha(ColdMist.TEXT, alpha));
            }
        } else if (inCard) {
            if (monolith) {
                SkiaRender.rect(canvas, left + 5F, top + baseHeight, width - 10F, 0.5F, MonolithTheme.RULE);
            }
            drawLyrics(canvas, lyrics, left + 6, top + baseHeight + (monolith ? 2F : 0F), width - 12, false);
        }
        return height;
    }

    public static float raindropHeight(CloudMusic.LyricFrame lyrics) {
        if (CloudMusic.title().isBlank() && !(mc.gui.screen() instanceof ChatScreen)) return 0F;
        return lyrics.current().isBlank() && lyrics.next().isBlank() ? 37.5F : 56F;
    }

    public static void drawRaindrop(Canvas canvas, CloudMusic.LyricFrame lyrics, float left, float top,
                                    float width, float height) {
        ColdMist.panel(canvas, left, top, width, height, 1F);
        drawCover(canvas, left + 5F, top + 5F, 27.5F, false);
        float x = left + 37.5F;
        float measure = width - 42.5F;
        String title = CloudMusic.title();
        boolean preview = title.isBlank();
        updateTime();
        text(0, canvas, Fonts.semibold(5.6F), preview ? "Music Overlay" : title, x, top + 9.5F, measure, RaindropGlass.TEXT);
        text(1, canvas, Fonts.regular(4.9F), CloudMusic.artist(), x, top + 17F, measure, RaindropGlass.SUBTITLE);
        text(2, canvas, Fonts.regular(4.4F), timeLabel, x, top + 23.5F, measure, RaindropGlass.SUBTITLE);
        float progress = preview ? 0.65F : Math.clamp(CloudMusic.playbackProgress(), 0F, 1F);
        SkiaRender.rect(canvas, x, top + 30F, measure, 0.7F, 0x42BDD3EB);
        if (progress > 0F) {
            SkiaRender.horizontalGradient(canvas, x, top + 30F, measure * progress, 0.8F, 0.4F,
                    0xDB8CD2EE, 0xFFF5FAFF);
        }
        if (height <= 38F) return;
        float phase = lyrics.transition();
        float shift = (1F - phase) * 8.5F;
        float lyricX = left + 5F;
        canvas.save();
        try {
            canvas.clipRect(Rect.makeXYWH(lyricX, top + 35.5F, width - 10F, 18F));
            var font = Fonts.medium(5.3F);
            if (phase < 0.98F) {
                text(5, canvas, font, lyrics.previous(), lyricX, top + 32F + shift, width - 10F,
                        SkiaRender.alpha(RaindropGlass.TEXT, 1F - phase));
            }
            text(3, canvas, font, lyrics.current(), lyricX, top + 40.5F + shift, width - 10F,
                    SkiaRender.alpha(RaindropGlass.TEXT, 0.76F + 0.24F * phase));
            if (phase > 0.02F) {
                text(4, canvas, Fonts.regular(4.6F), lyrics.next(), lyricX, top + 49F + shift, width - 10F,
                        SkiaRender.alpha(RaindropGlass.SUBTITLE, phase));
            }
        } finally {
            canvas.restore();
        }
    }

    private static void updateTime() {
        int seconds = CloudMusic.positionSeconds();
        int duration = CloudMusic.durationSeconds();
        if (timeLabel == null || seconds != lastSecond || duration != lastDuration) {
            lastSecond = seconds;
            lastDuration = duration;
            timeLabel = clock(seconds) + " / " + clock(duration);
        }
    }

    private static boolean drawSpatialLyrics(Canvas canvas, CloudMusic.LyricFrame lyrics, float width) {
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 center = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        Vec3 relative = center.add(0, mc.player.getBbHeight() + 0.55, 0).subtract(camera.position());
        var forward = camera.forwardVector();
        if (forward.dot((float)relative.x, (float)relative.y, (float)relative.z) <= Camera.PROJECTION_Z_NEAR) return false;
        camera.getViewRotationProjectionMatrix(viewProjection);
        viewProjection.transformProject((float)relative.x, (float)relative.y, (float)relative.z, projected);
        if (!projected.isFinite() || Math.abs(projected.x) >= 1 || Math.abs(projected.y) >= 1 || Math.abs(projected.z) >= 1) return false;
        int screenWidth = mc.getWindow().getGuiScaledWidth();
        float screenX = (1 + projected.x) * screenWidth / 2;
        float screenY = (1 - projected.y) * mc.getWindow().getGuiScaledHeight() / 2;
        if (screenY < 76) return false;
        float left = Math.clamp(screenX - width / 2, 2, screenWidth - width - 2);
        drawLyrics(canvas, lyrics, left, screenY - 30, width, true);
        return true;
    }

    private static void drawLyrics(Canvas canvas, CloudMusic.LyricFrame lyrics, float left, float top, float width, boolean floating) {
        float phase = lyrics.transition();
        float shift = 12 * (1 - phase);
        SkiaFont primary = Fonts.semibold(floating ? 9.5F : 8F);
        SkiaFont secondary = Fonts.regular(floating ? 8F : 7.5F);
        canvas.save();
        try {
            canvas.clipRect(Rect.makeXYWH(left, top, width, 24));
            if (phase < 0.99F && !lyrics.previous().isBlank()) {
                lyricLine(5, canvas, primary, lyrics.previous(), left, top - 6 + shift, width,
                        SkiaRender.alpha(Atmosphere.WHITE, 1F - phase), floating);
            }
            lyricLine(3, canvas, primary, lyrics.current(), left, top + 6 + shift, width,
                    SkiaRender.alpha(Atmosphere.WHITE, 0.58F + 0.42F * phase), floating);
            if (phase > 0.02F) {
                lyricLine(4, canvas, secondary, lyrics.next(), left, top + 18 + shift, width,
                        SkiaRender.alpha(Atmosphere.MIST, 0.8F * phase), floating);
            }
        } finally {
            canvas.restore();
        }
    }

    private static void lyricLine(int index, Canvas canvas, SkiaFont font, String value, float left,
                                  float centerY, float width, int color, boolean floating) {
        String line = labels[index].get(font, value, width);
        float textX = floating ? left + (width - font.getStringWidth(line)) / 2 : left;
        font.drawStringCenteredY(canvas, line, textX, centerY, color, floating);
    }

    private static void drawCover(Canvas canvas, float left, float top, float size, boolean monolith) {
        Image cover = MusicArtwork.SHARED.hudCover();
        float r = monolith ? MonolithTheme.CONTROL_RADIUS : RaindropTheme.active() ? 4.6F : 3F;
        SkiaRender.roundRect(canvas, left, top, size, size, r, monolith ? MonolithTheme.SURFACE_ALT : 0xB7212D42);
        if (cover == null) {
            SkiaRender.roundRectOutline(canvas, left + 5, top + 5, size - 10, size - 10, size / 2, 1,
                    monolith ? MonolithTheme.MUTED : Atmosphere.MIST);
            SkiaRender.circle(canvas, left + size / 2, top + size / 2, 2,
                    monolith ? MonolithTheme.ACCENT : Atmosphere.WATER);
            if (monolith) {
                SkiaRender.roundRectOutline(canvas, left + 0.3F, top + 0.3F, size - 0.6F, size - 0.6F,
                        r, 0.65F, MonolithTheme.BORDER);
            }
            return;
        }
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, left, top, size, size, r);
            canvas.drawImageRect(cover, Rect.makeWH(cover.getWidth(), cover.getHeight()), Rect.makeXYWH(left, top, size, size), SamplingMode.LINEAR, null, true);
        } finally {
            canvas.restore();
        }
        if (monolith) {
            SkiaRender.roundRectOutline(canvas, left + 0.3F, top + 0.3F, size - 0.6F, size - 0.6F,
                    r, 0.65F, MonolithTheme.BORDER);
        }
    }

    public static void clearCover() {
        MusicArtwork.SHARED.close();
    }

    private static void text(int index, Canvas canvas, SkiaFont font, String value, float left, float centerY, float width, int color) {
        font.drawStringCenteredY(canvas, labels[index].get(font, value, width), left, centerY, color, false);
    }

    private static final class FittedText {
        private String source;
        private float width;
        private SkiaFont font;
        private String fitted;

        String get(SkiaFont font, String value, float width) {
            if (this.font != font || this.width != width || !value.equals(source)) {
                this.font = font;
                this.width = width;
                this.source = value;
                fitted = fit(font, value, width);
            }
            return fitted;
        }
    }

    private static String fit(SkiaFont font, String value, float width) {
        if (font.getStringWidth(value) <= width) return value;
        int end = 0;
        while (end < value.length()) {
            int next = value.offsetByCodePoints(end, 1);
            if (font.getStringWidth(value.substring(0, next) + "…") > width) break;
            end = next;
        }
        return value.substring(0, end) + "…";
    }

    private static String clock(int seconds) {
        int remainder = seconds % 60;
        return seconds / 60 + (remainder < 10 ? ":0" : ":") + remainder;
    }

    private MusicOverlayRenderer() {
    }
}
