package cn.leader.module.impl.visual;

import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.MusicOverlayRenderer;
import cn.leader.ui.music.CloudMusic;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;

public final class MusicOverlay extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);
    public final BoolValue spatialLyrics = new BoolValue("Spatial Lyrics", false);

    public MusicOverlay() {
        super("Music Overlay");
        setDescription("Display the current track, progress and optional third-person lyrics");
        percentX = 0.5F;
        percentY = 0.016F;
        setEnabled(true);
    }

    @Override
    protected float horizontalAnchor() {
        return 0.5F;
    }

    @Override
    public void render(Canvas canvas) {
        boolean terrain = TerrainTheme.active();
        boolean raindrop = RaindropTheme.active();
        boolean violet = !terrain && !raindrop && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
        boolean monolith = !terrain && !raindrop && !violet && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        boolean coldMist = !terrain && !violet && !monolith && (ColdMist.hudStyle() || style.is("Cold Mist"));
        width = Math.min(raindrop ? 150F : terrain || monolith ? 162F : 174F,
                screenWidth() - 16F);
        if (raindrop && width >= 60F) {
            var lyrics = CloudMusic.lyricFrame();
            height = MusicOverlayRenderer.raindropHeight(lyrics);
            fitToScreen();
            if (height > 0F) MusicOverlayRenderer.drawRaindrop(canvas, lyrics, getLeft(), renderY, width, height);
            return;
        }
        height = width >= 60F
                ? MusicOverlayRenderer.draw(canvas, spatialLyrics.getValue(), coldMist, terrain, violet, monolith, getLeft(), renderY, width)
                : 0F;
    }
}
