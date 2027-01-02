package cn.leader.module.impl.player;

import cn.leader.module.impl.visual.ChestESP;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.BlendMode;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.FilterBlurMode;
import org.jetbrains.skija.MaskFilter;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Shader;

/** The HUD and world geometry sample the same per-block vanilla destroy progress. */
final class BedRender implements IMinecraft {
    private static final int STEPS = 12;
    private BlockPos block;
    private AABB bounds;
    private float from, to;
    private long updated;

    void clear() {
        block = null;
        bounds = null;
        from = to = 0;
    }

    void sample(BlockPos pos, AABB box, float value) {
        long now = System.nanoTime();
        from = pos.equals(block) && value >= to ? progress(now) : 0;
        block = pos;
        bounds = box;
        to = Math.clamp(value, 0F, 1F);
        updated = now;
    }

    private float progress(long now) {
        float t = Math.clamp((now - updated) / 50_000_000F, 0F, 1F);
        return from + (to - from) * t;
    }

    boolean visible() {
        return block != null && System.nanoTime() - updated < 150_000_000L;
    }

    void hud(Canvas canvas, boolean liquid, float strength) {
        if (!visible() || mc.gui.hud.isHidden()) return;
        long now = System.nanoTime();
        float progress = progress(now);
        float width = Math.min(158F, mc.getWindow().getGuiScaledWidth() - 20F);
        if (width < 62F) return;
        float x = (mc.getWindow().getGuiScaledWidth() - width) / 2F;
        float y = mc.getWindow().getGuiScaledHeight() * .5F + 30F;
        int accent = PanelRenderer.accent(0);
        int light = ColorUtil.interpolate(PanelRenderer.accent(90), 0xFFFFFFFF, .32F);
        float padding = 9F, centerY = y + 10F;
        var font = Fonts.number(8F);
        String label = (int) (progress * 100) + "%";
        float left = x + padding, right = x + width - padding;
        float labelX = right - font.getStringWidth(label);
        float track = labelX - padding - left;
        float top = centerY - 3F, fill = track * progress;
        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        boolean effects = post != null && post.bedBreakerBarActive();
        if (effects) PanelRenderer.drawEffects(canvas, x, y, width, 20, 9.5F, 1F, accent, true, strength);
        boolean blurred = effects && post.blurActive() && instance.getSkiaManager().hasFrostedCards();
        SkiaRender.roundRect(canvas, x, y, width, 20, 9.5F, blurred ? 0x99080C14 : 0xD2090D15);
        SkiaRender.roundRect(canvas, left, top, track, 6, 3, 0x26FFFFFF);
        if (fill > .01F) {
            float phase = (now % 8_000_000_000L) * (float) (Math.PI * 2 / 8_000_000_000L);
            canvas.save();
            try {
                if (liquid) {
                    SkiaRender.clipRoundRect(canvas, x, y, width, 20F, 9.5F);
                    liquid(canvas, left, top, track, fill, phase, accent, light, effects ? strength : 0F);
                } else {
                    if (effects && strength > 0F) {
                        SkiaRender.blurredRoundRect(canvas, left, top, fill, 6F, Math.min(3F, fill * .5F),
                                7F, SkiaRender.alpha(accent, .45F * strength));
                    }
                    SkiaRender.clipRoundRect(canvas, left, top, fill, 6F, Math.min(3F, fill * .5F));
                    current(canvas, left, top, track, phase, accent, light);
                }
            } finally {
                canvas.restore();
            }
        }
        font.drawStringCenteredY(canvas, label, labelX, centerY, 0xFFF1FBFF, false);
    }

    // Shift two smooth, overlapping gradients along X. Coordinates stay anchored to the
    // full track so changing the mined percentage never stretches the moving reflections.
    private static void current(Canvas canvas, float x, float y, float track, float phase, int accent, int light) {
        int[] colors = new int[33];
        int deep = ColorUtil.interpolate(accent, 0xFF06354B, .38F);
        for (int i = 0; i < colors.length; i++) {
            float u = i * track / (colors.length - 1);
            double value = .47 + .28 * Math.cos(u * .103 - phase * 3) + .16 * Math.sin(u * .166 - phase * 4);
            colors[i] = ColorUtil.interpolate(deep, light, (float) value);
        }
        try (Shader gradient = Shader.makeLinearGradient(x, y, x + track, y, colors);
             Paint paint = new Paint().setAntiAlias(true).setShader(gradient)) {
            canvas.drawRect(org.jetbrains.skija.Rect.makeXYWH(x, y, track, 6), paint);
        }
    }

    private static void liquid(Canvas canvas, float x, float y, float track, float fill, float phase,
                               int accent, int light, float strength) {
        // Rotate the world water surface by 90 degrees. Only the leading edge moves.
        float amplitude = Math.min(.65F, Math.min(fill, track - fill) * .25F);
        try (Path body = new Path(); Path reflection = new Path()) {
            body.moveTo(x, y);
            for (int i = 0; i <= STEPS; i++) {
                float v = i / (float) STEPS;
                double ripple = .67 * Math.sin(v * 5.6 - phase * 3) + .33 * Math.sin(v * 8.9 + phase * 2);
                float edge = (float) (x + fill + amplitude * ripple);
                body.lineTo(edge, y + 6 * v);
                if (i == 0) reflection.moveTo(edge, y);
                else reflection.lineTo(edge, y + 6 * v);
            }
            body.lineTo(x, y + 6).closePath();
            // Taper the light into the water instead of drawing a vertical stroke.
            float end = x + fill;
            reflection.cubicTo(end - 6, y + 5.8F, end - 11, y + 2.3F, end - 24, y + 2.5F)
                    .cubicTo(end - 14, y + 2, end - 8, y + .25F, end, y).closePath();
            canvas.save();
            try {
                SkiaRender.clipRoundRect(canvas, x, y, track, 6F, 3F);
                canvas.clipPath(body, ClipMode.INTERSECT, true);
                current(canvas, x, y, track, phase, accent, light);
            } finally {
                canvas.restore();
            }
            // Let the halo spill over the track, but keep it inside the HUD panel.
            if (strength > 0F) bloom(canvas, reflection, accent, light, strength * Math.min(1F, fill / 20F));
        }
    }

    private static void bloom(Canvas canvas, Path reflection, int accent, int light, float intensity) {
        int crest = ColorUtil.interpolate(light, 0xFFFFFFFF, .55F);
        try (Paint paint = new Paint().setAntiAlias(true).setBlendMode(BlendMode.PLUS)) {
            for (int layer = 4; layer >= 0; layer--) {
                float sigma = WorldHighlights.glowWidth(layer) * .52F;
                float strength = (float) Math.sqrt(WorldHighlights.glowOpacity(layer));
                int tint = layer == 0 ? crest : layer == 1 ? light : accent;
                try (MaskFilter blur = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)) {
                    paint.setColor(SkiaRender.alpha(tint, strength * intensity * (layer == 0 ? .48F : 1.2F)));
                    paint.setMaskFilter(blur);
                    canvas.drawPath(reflection, paint);
                }
            }
        }
    }

    void world(LevelRenderContext context, AABB bed, float strength) {
        int accent = PanelRenderer.accent(0);
        if (bed != null) ChestESP.submitBox(context, bed.inflate(.008), accent, .29F, .94F * strength);
        if (!visible()) return;
        long now = System.nanoTime();
        float progress = progress(now);
        var camera = context.levelState().cameraRenderState;
        if (camera.cullFrustum != null && !camera.cullFrustum.isVisible(bounds)) return;
        AABB box = bounds.inflate(.004).move(camera.pos.scale(-1));
        float phase = (now % 4_000_000_000L) * (float) (Math.PI * 2 / 4_000_000_000L);
        // A shared height field keeps the animated top, sides and luminous rim watertight.
        float[] height = new float[(STEPS + 1) * (STEPS + 1)];
        float amplitude = Math.min(.042F, Math.min(progress, 1 - progress));
        for (int i = 0; i <= STEPS; i++) {
            for (int j = 0; j <= STEPS; j++) {
                double wave = .62 * Math.sin(i * .53 + j * .23 - phase * 3)
                        + .38 * Math.sin(j * .72 - i * .31 + phase * 2);
                height[i * (STEPS + 1) + j] = (float) (box.minY + box.getYsize() * (progress + amplitude * wave));
            }
        }
        int light = ColorUtil.interpolate(accent, 0xFFFFFFFF, .48F);
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), WorldHighlights.FILL,
                (pose, out) -> surface(pose, out, box, height, accent, light, 0F));
        if (strength > 0F) {
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), WorldHighlights.GLOW,
                    (pose, out) -> surface(pose, out, box, height, accent, light, strength));
        }
    }

    private static void surface(PoseStack.Pose pose, VertexConsumer out, AABB box, float[] h,
                                int accent, int light, float strength) {
        float x = (float) box.minX, z = (float) box.minZ, bottom = (float) box.minY;
        float dx = (float) box.getXsize() / STEPS, dz = (float) box.getZsize() / STEPS;
        int stride = STEPS + 1;
        int top = SkiaRender.alpha(light, .39F);
        for (int i = 0; i < STEPS; i++) {
            float a = x + i * dx, b = z + i * dz;
            if (strength == 0F) {
                for (int j = 0; j < STEPS; j++) {
                    int k = i * stride + j;
                    float c = z + j * dz;
                    out.addVertex(pose, a, h[k], c).setColor(top);
                    out.addVertex(pose, a, h[k + 1], c + dz).setColor(top);
                    out.addVertex(pose, a + dx, h[k + stride + 1], c + dz).setColor(top);
                    out.addVertex(pose, a + dx, h[k + stride], c).setColor(top);
                }
            } else {
                // The whole waterline emits light, including the far edges seen from above.
                for (int side = 0; side <= STEPS; side += STEPS) {
                    int row = side * stride + i, column = i * stride + side;
                    rim(pose, out, x + side * dx, b, 0, dz, h[row], h[row + 1], accent, light, strength);
                    rim(pose, out, a, z + side * dz, dx, 0, h[column], h[column + stride], accent, light, strength);
                }
                continue;
            }
            int nearX = x > 0 ? 0 : STEPS, nearZ = z > 0 ? 0 : STEPS;
            if (x > 0 || box.maxX < 0) {
                int k = nearX * stride + i;
                edge(pose, out, x + nearX * dx, b, 0, dz, bottom, h[k], h[k + 1], accent);
            }
            if (z > 0 || box.maxZ < 0) {
                int k = i * stride + nearZ;
                edge(pose, out, a, z + nearZ * dz, dx, 0, bottom, h[k], h[k + stride], accent);
            }
        }
    }

    private static void rim(PoseStack.Pose pose, VertexConsumer out, float x, float z, float dx, float dz,
                            float y, float end, int accent, int light, float strength) {
        for (int layer = 0; layer < 5; layer++) {
            float width = WorldHighlights.glowWidth(layer) * (1F + .27F * layer);
            float opacity = WorldHighlights.glowOpacity(layer) * (1.28F + .46F * layer);
            int color = SkiaRender.alpha(layer < 2 ? light : accent, opacity * strength);
            WorldHighlights.line(pose, out, x, y, z, x + dx, end, z + dz, width, color, color);
        }
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer out, float x, float z, float dx, float dz,
                             float bottom, float y, float end, int accent) {
        int low = SkiaRender.alpha(accent, .28F), high = SkiaRender.alpha(accent, .66F);
        out.addVertex(pose, x, bottom, z).setColor(low);
        out.addVertex(pose, x, y, z).setColor(high);
        out.addVertex(pose, x + dx, end, z + dz).setColor(high);
        out.addVertex(pose, x + dx, bottom, z + dz).setColor(low);
    }
}
