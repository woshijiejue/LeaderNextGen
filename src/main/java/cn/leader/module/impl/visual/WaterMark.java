package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.RaindropGlass;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class WaterMark extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final BoolValue showVersion = new BoolValue("Show Version", true, () -> !violet());
    private final BoolValue showFps = new BoolValue("Show FPS", true, () -> !violet());
    private final BoolValue showTime = new BoolValue("Show Time", true, () -> !violet());

    public WaterMark() {
        super("WaterMark");
        setDescription("Client WaterMark");
        this.percentX = 0.013F;
        this.percentY = 0.007F;
        setEnabled(true);
    }

    private boolean violet() {
        return !TerrainTheme.active() && !RaindropTheme.active() && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
    }

    @Override
    public void render(Canvas canvas) {
        boolean terrain = TerrainTheme.active();
        boolean violet = violet();
        boolean monolith = !terrain && !violet && !RaindropTheme.active()
                && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        boolean coldMist = !terrain && !violet && !monolith && (ColdMist.hudStyle() || style.is("Cold Mist"));
        if (violet) {
            drawViolet(canvas);
            return;
        }
        if (monolith) {
            drawMonolith(canvas);
            return;
        }
        if (coldMist) {
            boolean rain = RaindropTheme.active();
            SkiaFont brand = Fonts.semibold(rain ? 6.4F : 8.5F);
            SkiaFont info = Fonts.regular(rain ? 5.9F : 7.5F);
            var playerInfo = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
            String stats = (showFps.getValue() ? mc.getFps() + " fps    " : "")
                    + (playerInfo == null ? "" : playerInfo.getLatency() + " ms");
            String name = "Leader";
            float brandWidth = brand.getStringWidth(name);
            if (rain) {
                width = 25F + brandWidth + info.getStringWidth(stats);
                height = 16F;
                fitToScreen();
                ColdMist.panel(canvas, renderX, renderY, width, height, 0.96F);
                float cy = renderY + 8F;
                float x = renderX + 7F;
                SkiaRender.line(canvas, x - 1.8F, cy + 2.6F, x - 1.8F, cy - 2.6F, 1.35F, RaindropGlass.CYAN);
                SkiaRender.line(canvas, x - 1.8F, cy - 2.6F, x + 2.7F, cy, 1.25F, 0xFFACC7FF);
                SkiaRender.line(canvas, x + 2.7F, cy, x - 1.8F, cy + 2.6F, 1.25F, RaindropGlass.MINT);
                brand.drawStringCenteredY(canvas, name, renderX + 14F, cy, RaindropGlass.TEXT, true);
                info.drawStringCenteredY(canvas, stats, renderX + 20F + brandWidth, cy, RaindropGlass.SUBTITLE, true);
                return;
            }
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

    private void drawMonolith(Canvas canvas) {
        SkiaFont brand = MonolithTheme.bold(8.5F);
        SkiaFont badge = MonolithTheme.monoBold(6.5F);
        SkiaFont mono = MonolithTheme.mono(7.2F);

        String name = "LEADER";
        String version = showVersion.getValue() ? Client.version : "";
        String fps = showFps.getValue() ? mc.getFps() + " FPS" : "";
        String time = showTime.getValue() ? LocalTime.now().format(TIME) : "";

        float padX = 7F;
        float markSize = 8F;
        float h = 19F;
        float sep = 9F;

        float content = markSize + 5F + brand.getStringWidth(name);
        float badgeWidth = version.isEmpty() ? 0F : badge.getStringWidth(version) + 6F;
        if (!version.isEmpty()) content += 5F + badgeWidth;
        if (!fps.isEmpty()) content += sep + mono.getStringWidth(fps);
        if (!time.isEmpty()) content += sep + mono.getStringWidth(time);

        this.width = content + padX * 2F;
        this.height = h;
        fitToScreen();

        MonolithTheme.panel(canvas, renderX, renderY, width, height, 1F, true);
        float centerY = renderY + height / 2F + 0.3F;
        float x = renderX + padX;

        MonolithTheme.mark(canvas, x, centerY - markSize / 2F, markSize, 1F);
        x += markSize + 5F;

        brand.drawStringCenteredY(canvas, name, x, centerY, MonolithTheme.TEXT, false);
        x += brand.getStringWidth(name);

        if (!version.isEmpty()) {
            x += 5F;
            SkiaRender.roundRect(canvas, x, centerY - 5F, badgeWidth, 10F, MonolithTheme.CONTROL_RADIUS, MonolithTheme.SURFACE_ALT);
            SkiaRender.roundRectOutline(canvas, x + 0.3F, centerY - 4.7F, badgeWidth - 0.6F, 9.4F,
                    MonolithTheme.CONTROL_RADIUS, 0.6F, MonolithTheme.BORDER);
            badge.drawStringCenteredY(canvas, version, x + 3F, centerY, MonolithTheme.ACCENT, false);
            x += badgeWidth;
        }

        for (String part : new String[]{fps, time}) {
            if (part.isEmpty()) continue;
            SkiaRender.rect(canvas, x + sep / 2F, centerY - 4F, 0.7F, 8F, MonolithTheme.RULE);
            x += sep;
            mono.drawStringCenteredY(canvas, part, x, centerY, MonolithTheme.MUTED, false);
            x += mono.getStringWidth(part);
        }
    }

    private void drawViolet(Canvas canvas) {
        width = 96F;
        height = 30F;
        fitToScreen();
        float x = renderX;
        float y = renderY;
        VioletTheme.panel(canvas, x, y, width, height, 1F);
        int accent = VioletTheme.accent(0);
        SkiaRender.roundRect(canvas, x + 2F, y + 3F, 1.6F, height - 6F, 0.8F, accent);

        float markX = x + 14F;
        float markY = y + 8F;
        SkiaRender.rect(canvas, markX + 5F, markY, 6F, 2F, accent);
        SkiaRender.rect(canvas, markX + 2F, markY + 2F, 12F, 3F, accent);
        SkiaRender.rect(canvas, markX, markY + 5F, 16F, 6F, accent);
        for (int drop = 0; drop < 3; drop++) {
            float dropX = markX + 3F + drop * 4F;
            SkiaRender.line(canvas, dropX + 1.6F, markY + 13F, dropX, markY + 16F, 1.7F, accent);
        }
        VioletTheme.semibold(10.5F).drawStringCenteredY(canvas, "Heartend", x + 36F, y + 15F,
                VioletTheme.TEXT, false);
    }
}
