package cn.leader.ui.hud;

import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.music.CloudMusic;
import cn.leader.ui.music.MusicArtwork;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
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

    public static float draw(Canvas canvas, boolean spatialLyrics, boolean coldMist, boolean terrain,
                             float left, float top, float width) {
        String title = CloudMusic.title();
        boolean preview = title.isBlank();
        if (preview && !(mc.gui.screen() instanceof ChatScreen)) return 0;
        CloudMusic.LyricFrame lyrics = CloudMusic.lyricFrame();
        boolean showLyrics = !lyrics.current().isBlank() || !lyrics.next().isBlank();
        boolean attached = !coldMist && showLyrics && spatialLyrics && !mc.options.getCameraType().isFirstPerson()
                && drawSpatialLyrics(canvas, lyrics, width);
        boolean inCard = showLyrics && !attached;
        float baseHeight = terrain ? 29F : 36F;
        float height = coldMist ? 49F : baseHeight + (inCard ? 28F : 0F);
        if (terrain) PanelRenderer.terrainPanel(canvas, left, top, width, height, 1F);
        else if (coldMist) ColdMist.panel(canvas, left, top, width, height, 1F, preview ? 0.65F : CloudMusic.playbackProgress());
        else Atmosphere.glass(canvas, left, top, width, height, 4, 0.85F);
        drawCover(canvas, left + 5, top + (terrain ? 4F : 5F), terrain ? 21F : 26F);
        float textX = left + (terrain ? 31F : 36F);
        float textWidth = left + width - textX - (terrain ? 5F : 6F);
        int foreground = terrain ? TerrainTheme.TEXT : Atmosphere.WHITE;
        int secondary = terrain ? TerrainTheme.MUTED : Atmosphere.MIST;
        text(0, canvas, Fonts.semibold(8), preview ? "Music Overlay" : title, textX, top + (terrain ? 6.5F : 8F), textWidth, foreground);
        text(1, canvas, Fonts.regular(7), CloudMusic.artist(), textX, top + (terrain ? 14F : 17F), textWidth, secondary);
        int seconds = CloudMusic.positionSeconds();
        int duration = CloudMusic.durationSeconds();
        if (seconds != lastSecond || duration != lastDuration) {
            lastSecond = seconds;
            lastDuration = duration;
            timeLabel = clock(seconds) + " / " + clock(duration);
        }
        text(2, canvas, terrain ? TerrainTheme.mono(6F) : Fonts.number(6), timeLabel, textX,
                top + (terrain ? 21F : 25F), textWidth, secondary);
        if (!coldMist) {
            float barY = top + (terrain ? 25.5F : 30F);
            SkiaRender.rect(canvas, textX, barY, textWidth, 0.8F, terrain ? TerrainTheme.RULE : 0x428897AA);
            float progress = CloudMusic.playbackProgress();
            if (progress > 0F) SkiaRender.rect(canvas, textX, barY, textWidth * progress, 0.8F,
                    terrain ? TerrainTheme.ACCENT : Atmosphere.WHITE);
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
            drawLyrics(canvas, lyrics, left + 6, top + baseHeight, width - 12, false);
        }
        return height;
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

    private static void drawCover(Canvas canvas, float left, float top, float size) {
        Image cover = MusicArtwork.SHARED.hudCover();
        SkiaRender.roundRect(canvas, left, top, size, size, 3, 0xB7212D42);
        if (cover == null) {
            SkiaRender.roundRectOutline(canvas, left + 5, top + 5, size - 10, size - 10, size / 2, 1, Atmosphere.MIST);
            SkiaRender.circle(canvas, left + size / 2, top + size / 2, 2, Atmosphere.WATER);
            return;
        }
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, left, top, size, size, 3);
            canvas.drawImageRect(cover, Rect.makeWH(cover.getWidth(), cover.getHeight()), Rect.makeXYWH(left, top, size, size), SamplingMode.LINEAR, null, true);
        } finally {
            canvas.restore();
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


