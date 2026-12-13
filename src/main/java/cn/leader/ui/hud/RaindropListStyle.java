package cn.leader.ui.hud;

import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.skia.Backdrop;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Data;
import org.jetbrains.skija.FilterTileMode;
import org.jetbrains.skija.ImageFilter;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.RRect;
import org.jetbrains.skija.Rect;
import org.jetbrains.skija.RuntimeEffect;
import org.jetbrains.skija.Shader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

public final class RaindropListStyle {
    public static final float PADDING = 3.8F;
    public static final float TEXT_GAP = 2.5F;
    private static final long SWEEP_NANOS = 2_200_000_000L;
    private static final float ROW_PHASE = 0.515F;
    private static final String INK = """
            uniform shader scene;
            uniform float4 rowX;
            uniform float4 rowY;
            uniform float4 sweep;

            half4 main(float2 pos) {
                float2 pixel = float2(dot(rowX.xyz, float3(pos, 1)), dot(rowY.xyz, float3(pos, 1)));
                half3 background = sample(scene, pixel).rgb;
                float luma = dot(float3(background), float3(0.2126, 0.7152, 0.0722));
                float row = (pos.y - sweep.x) * sweep.y;
                float crest = smoothstep(0.32, 0.94, 0.5 + 0.5 * cos(sweep.z + sweep.w * row));
                float shadow = 1.0 - smoothstep(0.16, 0.46, luma);
                float brightness = mix(0.11 + 0.81 * crest, 0.70 + 0.29 * crest, shadow);
                half3 navy = half3(0.088, 0.151, 0.235);
                half3 silver = mix(half3(0.730, 0.849, 0.926), half3(0.869, 0.886, 0.966), half(crest));
                return half4(mix(navy, silver, half(brightness)), 1);
            }
            """;
    private static RuntimeEffect ink;
    private static boolean shaderUnavailable;

    public record Row(String name, String suffix, float nameWidth, float x, float y, float width,
                      float height, float opacity, int customColor) {}

    public static void draw(Canvas canvas, List<Row> rows, SkiaFont main, SkiaFont suffix, float nominalHeight,
                            float phase, boolean rightAligned, boolean customColors, float backgroundOpacity,
                            RaindropGlass.Effects effects, Backdrop backdrop) {
        if (rows.isEmpty()) return;
        Row first = rows.getFirst();
        float top = first.y();
        float left = first.x(), right = first.x() + first.width(), bottom = top;
        float maxOpacity = 0F;
        for (Row row : rows) {
            left = Math.min(left, row.x());
            right = Math.max(right, row.x() + row.width());
            bottom = Math.max(bottom, row.y() + row.height());
            maxOpacity = Math.max(maxOpacity, row.opacity());
        }
        Rect bounds = Rect.makeLTRB(left, top, right, bottom);
        if (backgroundOpacity > 0.01F) {
            drawBackground(canvas, rows, maxOpacity, backgroundOpacity, effects, backdrop, rightAligned, phase, nominalHeight);
        }
        if (effects.shadowAlpha() > 0F) {
            float sigma = Math.clamp(effects.shadowRadius() * 0.048F, 0.25F, 1.4F);
            drawFiltered(canvas, bounds, sigma, effects.shadowAlpha() * 0.82F, () -> {
                for (Row row : rows) {
                    labels(canvas, row, main, suffix, 0xFF080E1A, 0xFF080E1A, row.opacity(),
                            center(row) + 0.55F);
                }
            });
        }
        if (effects.glowAlpha() > 0F) {
            float sigma = Math.clamp(effects.glowRadius() * 0.104F, 0.42F, 2.8F);
            drawFiltered(canvas, bounds, sigma, effects.glowAlpha(), () -> {
                for (Row row : rows) {
                    float wave = rowSweep(row, top, nominalHeight, phase);
                    labels(canvas, row, main, suffix, customColors ? row.customColor() : halo(wave), suffix(wave),
                            row.opacity() * (0.42F + 0.53F * wave), center(row));
                }
            });
        }
        try (Shader scene = !customColors && backdrop != null ? backdrop.makeFrameShader() : null;
             Shader foreground = makeInk(canvas, scene, top, nominalHeight, phase)) {
            for (Row row : rows) {
                float wave = rowSweep(row, top, nominalHeight, phase);
                int color = customColors ? row.customColor() : ink(wave);
                labels(canvas, row, main, suffix, color, suffix(wave), row.opacity(), center(row), foreground, 1F);
            }
        }
    }

    private static float center(Row row) {
        return row.y() + row.height() * 0.5F;
    }

    private static float rowSweep(Row row, float top, float nominalHeight, float phase) {
        return sweep(phase, (center(row) - top) / nominalHeight);
    }

    private static void labels(Canvas canvas, Row row, SkiaFont main, SkiaFont suffixFont, int mainColor,
                               int suffixColor, float opacity, float center) {
        labels(canvas, row, main, suffixFont, mainColor, suffixColor, opacity, center, null, 0.72F);
    }

    private static void labels(Canvas canvas, Row row, SkiaFont main, SkiaFont suffixFont, int mainColor,
                               int suffixColor, float opacity, float center, Shader foreground, float suffixAlpha) {
        boolean clipped = row.opacity() < 0.82F;
        if (clipped) canvas.save();
        try {
            if (clipped) canvas.clipRect(Rect.makeXYWH(row.x(), row.y(), row.width(), row.height()));
            float x = row.x() + PADDING;
            if (foreground == null) {
                main.drawStringCenteredY(canvas, row.name(), x, center, SkiaRender.alpha(mainColor, opacity), false);
            } else {
                main.drawShadedCenteredY(canvas, row.name(), x, center, foreground, opacity);
            }
            if (!row.suffix().isEmpty()) {
                suffixFont.drawStringCenteredY(canvas, row.suffix(), x + row.nameWidth() + TEXT_GAP, center,
                        SkiaRender.alpha(suffixColor, opacity * suffixAlpha), false);
            }
        } finally {
            if (clipped) canvas.restore();
        }
    }

    private static void drawBackground(Canvas canvas, List<Row> rows, float opacity, float backgroundOpacity,
                                       RaindropGlass.Effects effects, Backdrop backdrop, boolean rightAligned,
                                       float phase, float nominalHeight) {
        try (Path shape = new Path(); Paint fill = new Paint().setAntiAlias(true)) {
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                float r = Math.min(2.5F, row.height() / 3F);
                float top = i == 0 ? r : 0F;
                float bottom = i == rows.size() - 1 ? r : 0F;
                shape.addRRect(RRect.makeXYWH(row.x(), row.y(), row.width(), row.height(), top, top, bottom, bottom));
            }
            float alpha = opacity * Math.min(1F, backgroundOpacity / 0.55F);
            boolean frosted = RaindropGlass.backing(canvas, shape, alpha, 0xFF9EBDE4, effects, backdrop);
            canvas.drawPath(shape, fill.setColor(SkiaRender.alpha(0xFF152136,
                    opacity * backgroundOpacity * (frosted ? 0.38F : 0.48F))));
            if (effects.glowAlpha() <= 0F) return;
            canvas.save();
            try {
                canvas.clipPath(shape);
                float top = rows.getFirst().y();
                float amount = Math.min(1F, effects.glowAlpha() / 0.45F) * alpha;
                for (Row row : rows) {
                    float shimmer = rowSweep(row, top, nominalHeight, phase);
                    float x = rightAligned ? row.x() + row.width() - 0.62F : row.x();
                    int color = ColorUtil.interpolate(0xFF83BEDF, 0xFFE0DBFA, shimmer);
                    SkiaRender.rect(canvas, x, row.y(), 0.62F, row.height() - 0.12F,
                            SkiaRender.alpha(color, amount * row.opacity() * (0.034F + shimmer * 0.23F)));
                }
            } finally {
                canvas.restore();
            }
        }
    }

    public static float phase(long now) {
        return (float) (Math.floorMod(now, SWEEP_NANOS) * (Math.PI * 2 / SWEEP_NANOS));
    }

    public static float sweep(float phase, float row) {
        float t = (0.5F + 0.5F * (float) Math.cos(phase + ROW_PHASE * row) - 0.32F) / 0.62F;
        t = Math.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    public static int ink(float wave) {
        // Readable tint if the user disables the scene sample.
        return ColorUtil.interpolate(0xFF819BB7, 0xFFD7E5F0, wave);
    }

    public static int halo(float wave) {
        return ColorUtil.interpolate(0xFF6BA6D7, 0xFFD3E8FF, wave);
    }

    public static int suffix(float wave) {
        return ColorUtil.interpolate(0xFFBDC9D5, 0xFFF2F4F2, wave * 0.7F + 0.3F);
    }

    public static Shader makeInk(Canvas canvas, Shader scene, float top, float rowHeight, float phase) {
        if (scene == null || shaderUnavailable) return null;
        var m = canvas.getLocalToDeviceAsMatrix33().getMat();
        byte[] bytes = ByteBuffer.allocate(12 * Float.BYTES).order(ByteOrder.nativeOrder())
                .putFloat(m[0]).putFloat(m[1]).putFloat(m[2]).putFloat(0F)
                .putFloat(m[3]).putFloat(m[4]).putFloat(m[5]).putFloat(0F)
                .putFloat(top).putFloat(1F / rowHeight).putFloat(phase).putFloat(ROW_PHASE).array();
        try (Data uniforms = Data.makeFromBytes(bytes)) {
            if (ink == null) ink = RuntimeEffect.makeForShader(INK);
            return ink.makeShader(uniforms, new Shader[]{scene}, null, true);
        } catch (RuntimeException error) {
            shaderUnavailable = true;
            System.getLogger(RaindropListStyle.class.getName())
                    .log(System.Logger.Level.WARNING, "Raindrop text contrast shader is unavailable", error);
            return null;
        }
    }

    private static void drawFiltered(Canvas canvas, Rect bounds, float sigma, float opacity, Runnable mask) {
        if (opacity <= 0.01F) return;
        float spread = 4F * sigma + 1F;
        try (ImageFilter blur = ImageFilter.makeBlur(sigma, sigma, FilterTileMode.DECAL);
             Paint combine = new Paint().setAlphaf(opacity).setImageFilter(blur)) {
            canvas.saveLayer(bounds.getLeft() - spread, bounds.getTop() - spread,
                    bounds.getRight() + spread, bounds.getBottom() + spread, combine);
            try {
                mask.run();
            } finally {
                canvas.restore();
            }
        }
    }

    public static void close() {
        if (ink != null) {
            ink.close();
            ink = null;
        }
    }

    private RaindropListStyle() {}
}
