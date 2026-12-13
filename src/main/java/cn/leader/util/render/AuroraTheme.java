package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.FilterBlurMode;
import org.jetbrains.skija.MaskFilter;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.PaintMode;
import org.jetbrains.skija.PaintStrokeCap;
import org.jetbrains.skija.Path;

public final class AuroraTheme {
    public static final String NAME = "Aurora";
    public static final int INK = 0xFF05070F;
    public static final int TEXT = 0xFFF4F8FF;
    public static final int MUTED = 0xFFA9B8D6;
    public static final int CYAN = 0xFF7FE7FF;
    public static final int IRIS = 0xFFA98BFF;
    public static final int ROSE = 0xFFFF9BD2;
    public static final int MINT = 0xFF8FFFE3;

    public static boolean active() {
        Client client = Client.instance;
        if (client == null || client.getModuleManager() == null) return false;
        ClientSetting setting = client.getModuleManager().getModule(ClientSetting.class);
        return setting != null && setting.style.is(NAME);
    }

    public static float time() {
        return (float) (System.nanoTime() / 1_000_000_000.0D);
    }

    public static void drawCrest(Canvas canvas, float x, float y, float size, float alpha) {
        float cx = x + size * 0.5F;
        float cy = y + size * 0.5F;
        SkiaRender.radialGradient(canvas, cx, cy, size * 1.05F,
                SkiaRender.alpha(0x387FE7FF, alpha), 0x007FE7FF);
        SkiaRender.circleOutline(canvas, cx, cy, size * 0.38F, Math.max(0.8F, size * 0.055F),
                SkiaRender.alpha(0x55FFFFFF, alpha));
        SkiaRender.circle(canvas, cx, cy, size * 0.19F, SkiaRender.alpha(0xD9E8F7FF, alpha));
        SkiaRender.circle(canvas, cx - size * 0.05F, cy - size * 0.06F, size * 0.08F,
                SkiaRender.alpha(0xFFFFFFFF, alpha));
    }

    public static void drawScene(Canvas canvas, float width, float height, float offsetX, float offsetY, float time) {
        if (width <= 0F || height <= 0F) return;
        SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0, 0xFF0C1930, 0xFF1B2D50);
        SkiaRender.radialGradient(canvas, width * 0.30F + offsetX * 1.2F, height * 0.02F + offsetY,
                Math.max(width, height) * 0.95F, 0x2E6FE7E8, 0x000C1930);
        SkiaRender.radialGradient(canvas, width * 0.80F - offsetX * 1.5F, height * 0.40F - offsetY,
                Math.max(width, height) * 0.72F, 0x26A98BFF, 0x00A98BFF);
        SkiaRender.radialGradient(canvas, width * 0.84F - offsetX * 1.2F, height * 0.94F - offsetY,
                Math.max(width, height) * 0.62F, 0x1EFF9BD2, 0x00FF9BD2);
        drawStars(canvas, width, height, offsetX, offsetY, time);
        drawRibbon(canvas, width, height, offsetX, offsetY, time, 0.24F, 0.07F, 0.016F, 0.20F, 48F, 0x2E7FE7FF, 0F, 0.09F, 0.13F);
        drawRibbon(canvas, width, height, offsetX, offsetY, time, 0.38F, 0.07F, 0.024F, 0.17F, 50F, 0x2AA98BFF, 1.7F, 0.06F, 0.11F);
        drawRibbon(canvas, width, height, offsetX, offsetY, time, 0.31F, 0.05F, 0.030F, 0.13F, 46F, 0x24FF9BD2, 3.4F, 0.05F, 0.09F);
        drawRibbon(canvas, width, height, offsetX, offsetY, time, 0.56F, 0.035F, 0.018F, 0.10F, 46F, 0x1C8FFFE3, 5.1F, 0.04F, 0.07F);
        drawRibbon(canvas, width, height, offsetX, offsetY, time, 0.27F, 0.06F, 0.017F, 0.011F, 9F, 0x5E9FF3FF, 0.6F, 0.10F, 0.13F);
        SkiaRender.verticalGradient(canvas, 0, height * 0.72F, width, height * 0.28F, 0, 0x00142240, 0x30142240);
        SkiaRender.radialGradient(canvas, width * 0.5F, height * 1.05F, Math.max(width, height) * 0.7F, 0x1C5FE0C8, 0x005FE0C8);
        SkiaRender.radialGradient(canvas, width * 0.5F, height * 0.5F, Math.max(width, height) * 0.9F, 0x00000000, 0x4A03060E);
    }

    private static void drawStars(Canvas canvas, float width, float height, float offsetX, float offsetY, float time) {
        int count = Math.min(150, Math.max(28, (int) (width * height / 7000F)));
        for (int i = 0; i < count; i++) {
            float x = hash(i, 3.1F) * width + offsetX * 0.6F;
            float y = hash(i, 7.7F) * height * 0.72F + offsetY * 0.6F;
            float twinkle = 0.5F + 0.5F * (float) Math.sin(time * (0.5F + hash(i, 2.3F)) + i * 0.7F);
            float size = 0.45F + hash(i, 9.2F) * 1.15F;
            int alpha = Math.round((0.10F + 0.34F * hash(i, 5.5F)) * (0.35F + 0.65F * twinkle) * 255F);
            SkiaRender.circle(canvas, x, y, size, (alpha << 24) | 0xE8F3FF);
        }
    }

    private static void drawRibbon(Canvas canvas, float width, float height, float offsetX, float offsetY,
                                   float time, float baseY, float amplitude, float slope, float thicknessRatio,
                                   float blur, int color, float phase, float speed, float drift) {
        try (Path path = new Path();
             Paint paint = new Paint();
             MaskFilter filter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, blur)) {
            paint.setAntiAlias(true);
            paint.setMode(PaintMode.STROKE);
            paint.setStrokeCap(PaintStrokeCap.ROUND);
            paint.setStrokeWidth(Math.max(18F, height * thicknessRatio));
            paint.setColor(color);
            paint.setMaskFilter(filter);
            int steps = 28;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float x = -60F + t * (width + 120F) + offsetX * 0.9F + (float) Math.sin(time * drift + phase) * width * 0.05F;
                float wave = (float) Math.sin(t * Math.PI * 2.1F + time * speed + phase) * amplitude
                        + (float) Math.sin(t * 6.3F + time * speed * 0.6F + phase) * amplitude * 0.32F;
                float y = height * baseY + height * slope * (t - 0.5F) * 2F + wave * height + offsetY * 0.7F;
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            canvas.drawPath(path, paint);
        }
    }

    private static float hash(int index, float salt) {
        double value = Math.sin(index * 127.1D + salt * 311.7D) * 43758.5453D;
        return (float) (value - Math.floor(value));
    }

    private AuroraTheme() {
    }
}
