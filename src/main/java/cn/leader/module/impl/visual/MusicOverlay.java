package cn.leader.module.impl.visual;

import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.MusicOverlayRenderer;
import cn.leader.util.render.TerrainTheme;
import org.jetbrains.skija.Canvas;

public final class MusicOverlay extends Drag {
    private final ModeValue style = new ModeValue("Style", "Classic", () -> !TerrainTheme.active(), "Classic", "Cold Mist");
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
        boolean coldMist = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        width = Math.min(terrain ? 154F : 174F, mc.getWindow().getGuiScaledWidth() - 16F);
        height = width >= 60F
                ? MusicOverlayRenderer.draw(canvas, spatialLyrics.getValue(), coldMist, terrain, getLeft(), renderY, width)
                : 0F;
    }
}
