package cn.leader.ui.clickgui.components.impl;

import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import org.jetbrains.skija.Canvas;

public final class NumberComponent extends ValueComponent {
    private static final float HEIGHT = 25.0F;
    private static final float TERRAIN_HEIGHT = 22.0F;
    private boolean dragging;

    public NumberComponent(NumberValue value) {
        super(value);
    }

    @Override
    public float getHeight() {
        return TerrainTheme.active() ? TERRAIN_HEIGHT : HEIGHT;
    }

    @Override
    public boolean isDragging() {
        return dragging;
    }

    @Override
    public float render(Canvas canvas, float mouseX, float mouseY, float x, float y, float width, float alpha) {
        NumberValue value = (NumberValue) getValue();
        if (dragging) updateValue(value, mouseX, x, width);
        boolean terrain = TerrainTheme.active();
        boolean monolith = !terrain && MonolithTheme.active();
        float height = terrain ? TERRAIN_HEIGHT : HEIGHT;

        if (hovered(mouseX, mouseY, x, y, width, height)) {
            SkiaRender.roundRect(canvas, x, y, width, height, monolith ? MonolithTheme.CONTROL_RADIUS : 3.0F,
                    SkiaRender.alpha(monolith ? MonolithTheme.HOVER : 0xFFFFFFFF, (monolith ? 0.65F : 0.035F) * alpha));
        }
        SkiaFont label = monolith ? MonolithTheme.regular(7.5F) : Fonts.regular(8.0F);
        SkiaFont number = terrain ? TerrainTheme.mono(8F) : monolith ? MonolithTheme.mono(7.2F) : Fonts.number(8.0F);
        String text = format(value.getValue());
        float valueX = x + width - 5.0F - number.getStringWidth(text);
        String labelText = trim(label, value.getName(), valueX - (x + 13.0F));
        label.drawStringCenteredY(canvas, labelText, x + 5.0F, y + 8.0F,
                SkiaRender.alpha(terrain ? TerrainTheme.MUTED : monolith ? MonolithTheme.MUTED : 0xFFC8C8D0, alpha), false);
        number.drawStringCenteredY(canvas, text, valueX, y + 8.0F,
                SkiaRender.alpha(terrain ? TerrainTheme.TEXT : monolith ? MonolithTheme.TEXT : 0xFFF2F2F5, alpha), false);

        float barX = x + 5.0F;
        float barY = y + (terrain ? 16F : 17.5F);
        float barHeight = terrain ? 2F : monolith ? 2.5F : 3F;
        float barRadius = barHeight / 2;
        float barWidth = Math.max(0.0F, width - 10.0F);
        float range = value.getMax() - value.getMin();
        float ratio = range <= 0.0F ? 0.0F : (value.getValue() - value.getMin()) / range;
        ratio = Math.max(0.0F, Math.min(1.0F, ratio));
        SkiaRender.roundRect(canvas, barX, barY, barWidth, barHeight, barRadius,
                SkiaRender.alpha(terrain ? TerrainTheme.EDGE : monolith ? MonolithTheme.TRACK : 0xFF41414B, alpha));
        if (monolith && ratio > 0F) {
            MonolithTheme.spectrum(canvas, barX, barY, barWidth * ratio, barHeight, alpha);
        } else if (ratio > 0.0F) {
            SkiaRender.roundRect(canvas, barX, barY, Math.max(barHeight, barWidth * ratio), barHeight, barRadius,
                    SkiaRender.alpha(terrain ? TerrainTheme.ACCENT : PanelRenderer.accent(0), alpha));
        }
        if (monolith) {
            float thumbX = barX + barWidth * ratio;
            float thumbY = barY + barRadius;
            SkiaRender.circle(canvas, thumbX, thumbY, 3.3F, SkiaRender.alpha(MonolithTheme.ACCENT, alpha));
            SkiaRender.circle(canvas, thumbX, thumbY, 1.8F, SkiaRender.alpha(MonolithTheme.TEXT, alpha));
        } else {
            SkiaRender.circle(canvas, barX + barWidth * ratio, barY + barRadius, terrain ? 2.2F : 3F,
                    SkiaRender.alpha(0xFFFFFFFF, alpha));
        }
        return lastHeight = height;
    }

    private static String format(float value) {
        if (Math.abs(value - Math.round(value)) < 0.0001F) return Integer.toString(Math.round(value));
        return String.format(java.util.Locale.ROOT, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String trim(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String trimmed = text;
        while (!trimmed.isEmpty() && font.getStringWidth(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.offsetByCodePoints(trimmed.length(), -1));
        }
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    private static void updateValue(NumberValue value, float mouseX, float x, float width) {
        float usableWidth = Math.max(1.0F, width - 10.0F);
        float percent = Math.max(0.0F, Math.min(1.0F, (mouseX - x - 5.0F) / usableWidth));
        float raw = value.getMin() + (value.getMax() - value.getMin()) * percent;
        float increment = value.getInc();
        if (increment > 0.0F) raw = value.getMin() + Math.round((raw - value.getMin()) / increment) * increment;
        value.setValue(raw);
    }

    @Override
    public void mouseClicked(float mouseX, float mouseY, int button, float x, float y, float width) {
        if (button == 0 && hovered(mouseX, mouseY, x, y, width, getHeight())) {
            dragging = true;
            updateValue((NumberValue) getValue(), mouseX, x, width);
        }
    }

    @Override
    public void mouseReleased(float mouseX, float mouseY, int button) {
        if (button == 0) dragging = false;
    }
}
