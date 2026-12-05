package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.ColdMist;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import org.jetbrains.skija.Canvas;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class WaterMark extends Drag {
    private final ModeValue style = new ModeValue("Style", "Classic", () -> !TerrainTheme.active(), "Classic", "Cold Mist");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final BoolValue showVersion = new BoolValue("Show Version", true);
    private final BoolValue showFps = new BoolValue("Show FPS", true);
    private final BoolValue showTime = new BoolValue("Show Time", true);

    public WaterMark() {
        super("WaterMark");
        setDescription("Client WaterMark");
        this.percentX = 0.01f;
        this.percentY = 0.01f;
        setEnabled(true);
    }

    @Override
    public void render(Canvas canvas) {
        boolean terrain = TerrainTheme.active();
        boolean coldMist = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        if (coldMist) {
            SkiaFont brand = Fonts.semibold(8.5F);
            SkiaFont info = Fonts.regular(7.5F);
            var playerInfo = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
            String stats = (showFps.getValue() ? mc.getFps() + " fps    " : "")
                    + (playerInfo == null ? "" : playerInfo.getLatency() + " ms");
            String name = "Leader";
            float brandWidth = brand.getStringWidth(name);
            this.width = 18 + brandWidth + info.getStringWidth(stats);
            this.height = 13;
            ColdMist.panel(canvas, renderX, renderY, width, height, 0.58F);
            SkiaRender.circle(canvas, renderX + 4, renderY + 6.5F, 1.3F, ColdMist.ACCENT);
            brand.drawStringCenteredY(canvas, name, renderX + 8, renderY + 6.5F, Atmosphere.WHITE, true);
            info.drawStringCenteredY(canvas, stats, renderX + 13 + brandWidth, renderY + 6.5F, Atmosphere.MIST, true);
            return;
        }
        SkiaFont title = Fonts.bold(terrain ? 8.5F : 10);
        SkiaFont number = terrain ? TerrainTheme.mono(7F) : Fonts.number(8.5F);
        SkiaFont info = terrain ? number : Fonts.regular(8.5F);
        boolean shadow = terrain || Fonts.shadow();

        String name = terrain ? "Leader" : Client.name;
        String version = showVersion.getValue() ? Client.version : "";
        String fps = showFps.getValue() ? mc.getFps() + " fps" : "";
        String time = showTime.getValue() ? LocalTime.now().format(TIME) : "";

        float height = terrain ? 14.0F : 22.0F;
        float padding = terrain ? 5.0F : 7.0F;
        float markWidth = terrain ? 10.0F : 11.0F;
        float separator = terrain ? 6.0F : 9.0F;

        float contentWidth = markWidth + title.getStringWidth(name);
        if (!version.isEmpty()) contentWidth += 4.0F + info.getStringWidth(version);
        if (!fps.isEmpty()) contentWidth += separator + number.getStringWidth(fps);
        if (!time.isEmpty()) contentWidth += separator + number.getStringWidth(time);

        this.width = contentWidth + padding * 2.0F;
        this.height = height;

        float centerY = renderY + (terrain ? height : height - 1) / 2.0F;
        float x = renderX + padding;
        if (terrain) {
            PanelRenderer.terrainPanel(canvas, renderX, renderY, width, height, 1F);
            TerrainTheme.mark(canvas, x, centerY - 3.5F, 7);
        } else {
            float radius = PanelRenderer.radius();
            int first = PanelRenderer.accent(0);
            int second = PanelRenderer.accent(6);
            PanelRenderer.panel(canvas, renderX, renderY, width, height, radius, 1.0F, first);
            canvas.save();
            SkiaRender.clipRoundRect(canvas, renderX, renderY, width, height, radius);
            SkiaRender.horizontalGradient(canvas, renderX, renderY, width, 1.5F, 0, first, second);
            canvas.restore();
            SkiaRender.roundRect(canvas, x - 1, centerY - 5, 10, 10, 3, SkiaRender.alpha(first, 0.18F));
            DragonTheme.drawCrest(canvas, x - 1, centerY - 5, 10, 1.0F);
        }
        x += markWidth;

        title.drawStringCenteredY(canvas, name, x, centerY, terrain ? TerrainTheme.TEXT : 0xFFFFFFFF, shadow);
        x += title.getStringWidth(name);

        if (!version.isEmpty()) {
            x += 4.0F;
            info.drawStringCenteredY(canvas, version, x, centerY, terrain ? TerrainTheme.MUTED : 0xFFA8A8B3, shadow);
            x += info.getStringWidth(version);
        }

        for (String part : new String[]{fps, time}) {
            if (part.isEmpty()) continue;
            float halfRule = terrain ? 2.5F : 4F;
            SkiaRender.line(canvas, x + separator / 2.0F, centerY - halfRule, x + separator / 2.0F, centerY + halfRule,
                    0.5F, terrain ? TerrainTheme.RULE : 0x35FFFFFF);
            x += separator;
            number.drawStringCenteredY(canvas, part, x, centerY, terrain ? TerrainTheme.TEXT : 0xFFE4E4EA, shadow);
            x += number.getStringWidth(part);
        }
    }
}
