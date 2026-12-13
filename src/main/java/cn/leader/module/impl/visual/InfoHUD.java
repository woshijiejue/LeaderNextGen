package cn.leader.module.impl.visual;

import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.RaindropGlass;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.jetbrains.skija.Canvas;

import java.util.ArrayList;
import java.util.List;

public final class InfoHUD extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);

    private final MultiBoolValue lines = new MultiBoolValue("Lines",
            new BoolValue("FPS", true),
            new BoolValue("Ping", true),
            new BoolValue("Coordinates", true),
            new BoolValue("Speed", true),
            new BoolValue("Facing", false)
    );

    private final BoolValue background = new BoolValue("Background", true);
    private final BoolValue header = new BoolValue("Header", true);

    public InfoHUD() {
        super("InfoHUD");
        setDescription("FPS / ping / coordinates / speed");
        percentX = 0.01F;
        percentY = 0.08F;
        setEnabled(true);
    }

    @Override
    public void render(Canvas canvas) {
        if (mc.player == null) {
            this.width = 0;
            this.height = 0;
            return;
        }

        boolean terrain = TerrainTheme.active();
        boolean raindrop = RaindropTheme.active();
        boolean violet = !terrain && !raindrop && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
        boolean monolith = !terrain && !raindrop && !violet && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        if (!terrain && !violet && !monolith && (ColdMist.hudStyle() || style.is("Cold Mist"))) {
            drawAtmosphere(canvas);
            return;
        }
        List<String[]> rows = new ArrayList<>();

        if (lines.isEnabled("FPS")) rows.add(new String[]{"FPS", String.valueOf(mc.getFps())});
        if (lines.isEnabled("Ping")) rows.add(new String[]{"Ping", latency() + " ms"});
        if (lines.isEnabled("Coordinates")) {
            rows.add(new String[]{"XYZ", mc.player.getBlockX() + ", " + mc.player.getBlockY() + ", " + mc.player.getBlockZ()});
        }
        if (lines.isEnabled("Speed")) {
            rows.add(new String[]{"Speed", String.format(java.util.Locale.ROOT, "%.2f b/s", horizontalSpeed())});
        }
        if (lines.isEnabled("Facing")) rows.add(new String[]{"Facing", facing()});

        if (rows.isEmpty()) {
            this.width = 0;
            this.height = 0;
            return;
        }

        SkiaFont label = violet ? VioletTheme.font(8F)
                : monolith ? MonolithTheme.mono(6.8F)
                : Fonts.regular(terrain ? 7.5F : 8.5F);
        SkiaFont value = violet ? VioletTheme.font(8F)
                : monolith ? MonolithTheme.mono(7.2F)
                : terrain ? TerrainTheme.mono(7.5F) : Fonts.number(8.5F);
        boolean shadow = terrain || (!monolith && Fonts.shadow());

        float padding = terrain ? 4F : violet || monolith ? 6F : 7F;
        float rowHeight = terrain ? 11F : monolith ? 12.5F : violet ? 13F : 15F;
        float headerHeight = header.getValue() ? (terrain ? 11F : monolith ? 13F : violet ? 14F : 17F) : 0F;
        float marker = terrain || violet || monolith ? 0F : 6F;

        float labelWidth = 0;
        float valueWidth = 0;
        for (String[] row : rows) {
            String l = monolith ? row[0].toUpperCase(java.util.Locale.ROOT) : row[0];
            labelWidth = Math.max(labelWidth, label.getStringWidth(l));
            valueWidth = Math.max(valueWidth, value.getStringWidth(row[1]));
        }

        this.width = Math.max(terrain ? 78F : 96F, padding * 2 + marker + labelWidth + (terrain ? 9F : 14F) + valueWidth);
        this.height = padding * 2 + headerHeight + rowHeight * rows.size();
        if (violet || monolith) fitToScreen();

        if (background.getValue()) {
            if (terrain) PanelRenderer.terrainPanel(canvas, renderX, renderY, width, height, 1F);
            else if (violet) VioletTheme.panel(canvas, renderX, renderY, width, height, 1F);
            else if (monolith) MonolithTheme.panel(canvas, renderX, renderY, width, height, 1F, true);
            else PanelRenderer.panel(canvas, renderX, renderY, width, height);
        }

        if (header.getValue()) {
            float headerTop = renderY + padding;
            float headerCenter = headerTop + headerHeight / 2.0F;
            if (monolith) {
                SkiaRender.rect(canvas, renderX + padding, headerCenter - 2.2F, 3.5F, 3.5F, MonolithTheme.ACCENT);
                MonolithTheme.monoBold(6.8F).drawStringCenteredY(canvas, "TELEMETRY", renderX + padding + 6.5F,
                        headerCenter, MonolithTheme.TEXT, false);
                SkiaRender.rect(canvas, renderX + padding, headerTop + headerHeight - 1.0F,
                        this.width - padding * 2F, 0.6F, MonolithTheme.RULE);
            } else {
                SkiaFont heading = violet ? VioletTheme.semibold(8F) : Fonts.semibold(terrain ? 7F : 8F);
                heading.drawStringCenteredY(canvas, terrain ? "状态" : violet ? "Session" : "SESSION", renderX + padding, headerCenter,
                        terrain ? TerrainTheme.ACCENT : violet ? VioletTheme.TEXT : PanelRenderer.accent(0), shadow);
                SkiaRender.line(canvas, renderX + padding, headerTop + headerHeight - 1.0F, renderX + this.width - padding,
                        headerTop + headerHeight - 1.0F, 0.5F, terrain ? TerrainTheme.RULE : 0x24FFFFFF);
            }
        }
        float y = renderY + padding + headerHeight;
        int index = 0;
        for (String[] row : rows) {
            float centerY = y + rowHeight / 2.0F;
            if (monolith) {
                if (index > 0) {
                    SkiaRender.rect(canvas, renderX + padding, y, width - padding * 2F, 0.5F, MonolithTheme.RULE);
                }
                String key = row[0].toUpperCase(java.util.Locale.ROOT);
                label.drawStringCenteredY(canvas, key, renderX + padding, centerY, MonolithTheme.SUBTLE, false);
                value.drawStringCenteredY(canvas, row[1], renderX + width - padding - value.getStringWidth(row[1]),
                        centerY, row[0].equals("XYZ") ? MonolithTheme.ACCENT : MonolithTheme.TEXT, false);
            } else {
                if (!terrain && !violet) {
                    if (index % 2 == 0) SkiaRender.roundRect(canvas, renderX + 3, y, width - 6, rowHeight, 3, 0x0CFFFFFF);
                    SkiaRender.roundRect(canvas, renderX + padding, centerY - 3.0F, 2.0F, 6.0F, 1.0F,
                            PanelRenderer.accent(index * 3));
                }
                int valueColor = terrain ? (row[0].equals("XYZ") ? TerrainTheme.ACCENT : TerrainTheme.TEXT) : 0xFFF2F2F5;
                label.drawStringCenteredY(canvas, row[0], renderX + padding + marker, centerY,
                        terrain ? TerrainTheme.MUTED : violet ? VioletTheme.MUTED : 0xFFA8A8B3, shadow);
                value.drawStringCenteredY(canvas, row[1], renderX + width - padding - value.getStringWidth(row[1]),
                        centerY, valueColor, shadow);
            }
            y += rowHeight;
            index++;
        }
    }

    private void drawAtmosphere(Canvas canvas) {
        SkiaFont font = Fonts.regular(7);
        List<String> pieces = new ArrayList<>();
        if (lines.isEnabled("Coordinates")) pieces.add(mc.player.getBlockX() + "  " + mc.player.getBlockY() + "  " + mc.player.getBlockZ());
        if (lines.isEnabled("Facing")) pieces.add(facing());
        String location = String.join("    ", pieces);
        String speed = lines.isEnabled("Speed") ? String.format(java.util.Locale.ROOT, "%.1f b/s",
                horizontalSpeed()) : "";
        if (speed.isEmpty() && location.isEmpty()) {
            width = height = 0;
            return;
        }
        height = speed.isEmpty() || location.isEmpty() ? 14 : 27;
        width = Math.max(15 + font.getStringWidth(speed), font.getStringWidth(location)) + 6;
        if (RaindropTheme.active()) {
            width += 8F;
            height += 8F;
            fitToScreen();
            if (background.getValue()) ColdMist.panel(canvas, renderX, renderY, width, height, 1F);
            if (!speed.isEmpty()) {
                RaindropGlass.ring(canvas, renderX + 10F, renderY + 11F, 4.2F, RaindropGlass.CYAN,
                        instance.getSkiaManager().raindropHudEffects());
                font.drawStringCenteredY(canvas, speed, renderX + 19F, renderY + 11F, RaindropGlass.TEXT, false);
            }
            if (!location.isEmpty()) font.drawStringCenteredY(canvas, location, renderX + 6F, renderY + height - 10F,
                    RaindropGlass.SUBTITLE, false);
            return;
        }
        if (!speed.isEmpty()) {
            SkiaRender.roundRectOutline(canvas, renderX + 2, renderY + 2, 9, 9, 4.5F, 1.4F, Atmosphere.WATER);
            font.drawStringCenteredY(canvas, speed, renderX + 15, renderY + 6.5F, Atmosphere.WHITE, true);
        }
        if (!location.isEmpty()) font.drawStringCenteredY(canvas, location, renderX + 2, renderY + height - 6, Atmosphere.MIST, true);
    }

    private int latency() {
        if (mc.getConnection() == null || mc.player == null) return 0;

        PlayerInfo entry = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return entry == null ? 0 : entry.getLatency();
    }

    private double horizontalSpeed() {
        double distance = Math.hypot(mc.player.getX() - mc.player.xo, mc.player.getZ() - mc.player.zo);
        return distance * mc.player.level().tickRateManager().tickrate();
    }

    private String facing() {
        return switch (mc.player.getDirection()) {
            case NORTH -> "North";
            case SOUTH -> "South";
            case EAST -> "East";
            case WEST -> "West";
            default -> "-";
        };
    }
}
