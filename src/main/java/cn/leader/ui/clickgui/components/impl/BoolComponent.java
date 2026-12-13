package cn.leader.ui.clickgui.components.impl;

import cn.leader.module.value.impl.BoolValue;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import org.jetbrains.skija.Canvas;

public final class BoolComponent extends ValueComponent {
    private static final float HEIGHT = 18.0F;
    private static final float TERRAIN_HEIGHT = 16.0F;

    public BoolComponent(BoolValue value) {
        super(value);
    }

    @Override
    public float getHeight() {
        return TerrainTheme.active() ? TERRAIN_HEIGHT : HEIGHT;
    }

    @Override
    public float render(Canvas canvas, float mouseX, float mouseY, float x, float y, float width, float alpha) {
        BoolValue value = (BoolValue) getValue();
        boolean enabled = value.getValue();
        boolean terrain = TerrainTheme.active();
        boolean monolith = !terrain && MonolithTheme.active();
        float height = terrain ? TERRAIN_HEIGHT : HEIGHT;
        if (hovered(mouseX, mouseY, x, y, width, height)) {
            SkiaRender.roundRect(canvas, x, y, width, height, monolith ? MonolithTheme.CONTROL_RADIUS : 3.0F,
                    SkiaRender.alpha(monolith ? MonolithTheme.HOVER : 0xFFFFFFFF, (monolith ? 0.65F : 0.035F) * alpha));
        }

        SkiaFont font = monolith ? MonolithTheme.regular(7.5F) : Fonts.regular(7.5F);
        float switchWidth = terrain ? 16.0F : monolith ? 18.0F : 20.0F;
        float switchX = x + width - switchWidth - 5.0F;
        String labelText = trim(font, value.getName(), switchX - x - 14.0F);
        font.drawStringCenteredY(canvas, labelText, x + 5.0F, y + height / 2.0F,
                SkiaRender.alpha(terrain ? (enabled ? TerrainTheme.TEXT : TerrainTheme.MUTED)
                        : monolith ? (enabled ? MonolithTheme.TEXT : MonolithTheme.MUTED)
                        : (enabled ? 0xFFE9E9EF : 0xFFA8A8B3), alpha), !monolith && Fonts.shadow());

        float switchHeight = terrain ? 7F : monolith ? 9F : 10F;
        float switchY = y + (height - switchHeight) / 2.0F;
        if (monolith) {
            if (enabled) {
                MonolithTheme.spectrum(canvas, switchX, switchY, switchWidth, switchHeight, alpha);
            } else {
                SkiaRender.roundRect(canvas, switchX, switchY, switchWidth, switchHeight, switchHeight / 2F,
                        SkiaRender.alpha(MonolithTheme.TRACK, alpha));
                SkiaRender.roundRectOutline(canvas, switchX + 0.3F, switchY + 0.3F, switchWidth - 0.6F, switchHeight - 0.6F,
                        switchHeight / 2F - 0.3F, 0.6F, SkiaRender.alpha(MonolithTheme.BORDER_STRONG, alpha));
            }
            float knobX = enabled ? switchX + switchWidth - 4.5F : switchX + 4.5F;
            SkiaRender.circle(canvas, knobX, switchY + switchHeight / 2F, 2.8F,
                    SkiaRender.alpha(enabled ? MonolithTheme.ACCENT_DARK : MonolithTheme.MUTED, alpha));
            return lastHeight = height;
        }
        int accent = terrain ? TerrainTheme.ACCENT : PanelRenderer.accent(0);
        int inactive = terrain ? TerrainTheme.EDGE : 0xFF555560;
        SkiaRender.roundRect(canvas, switchX, switchY, switchWidth, switchHeight, switchHeight / 2,
                SkiaRender.alpha(enabled ? accent : inactive, alpha * (enabled ? 0.9F : 0.65F)));
        float knobRadius = terrain ? 2.15F : 3.5F;
        float knobX = enabled ? switchX + switchWidth - knobRadius - 2.0F : switchX + knobRadius + 2.0F;
        SkiaRender.circle(canvas, knobX, switchY + switchHeight / 2.0F, knobRadius,
                SkiaRender.alpha(terrain && enabled ? TerrainTheme.ACCENT_DARK : 0xFFFFFFFF, alpha));
        return lastHeight = height;
    }

    private static String trim(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String trimmed = text;
        while (!trimmed.isEmpty() && font.getStringWidth(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.offsetByCodePoints(trimmed.length(), -1));
        }
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    @Override
    public void mouseClicked(float mouseX, float mouseY, int button, float x, float y, float width) {
        if (button == 0 && hovered(mouseX, mouseY, x, y, width, getHeight())) {
            ((BoolValue) getValue()).toggle();
        }
    }
}
