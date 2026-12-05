package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Image;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Rect;
import org.jetbrains.skija.SamplingMode;
import org.jetbrains.skija.ImageFilter;
import org.jetbrains.skija.FilterTileMode;

import java.io.IOException;
import java.io.InputStream;
import java.util.Random;

public final class BailuTheme {
    public static final int WHITE = 0xFFF7F8FC;
    public static final int INK = 0xFF171827;
    public static final int ACCENT = 0xFFB883D4;
    public static final int ACCENT_LIGHT = 0xFFE7B9D6;

    private static final String[] BACKGROUNDS = {
            "20ec9441-71cb-4ced-8331-71579f88fcf6.png",
            "2a311791ddc67040342b94ef29170716.png",
            "44058348-1cb7-4d99-895b-ac65d6356bd1.png",
            "5debf76e-13ed-47a3-94ce-a550b773b254.png",
            "adcf8a03-226d-45f9-ac92-b00c18f7f486.png"
    };
    private static final String[] PORTRAITS = {
            "3579155f-0736-4e56-8064-bdbee4898e3d.png",
            "3a440b33be8d8c9eefd75349541f6d5e.png",
            "b0f8eba15cee34f56ecee17c65f040a5.png",
            "download.png"
    };
    private static final String[] GPT_DRAGON_BACKGROUNDS = {
            "download.png",
            "download (1).png",
            "download (2).png"
    };
    private static final String[] GPT_DRAGON_PORTRAITS = {
            "download (4).png"
    };
    private static final Random RANDOM = new Random();
    private static Image[] backgroundImages;
    private static Image[] portraitImages;
    private static String loadedStyle;
    private static int backgroundIndex = -1;
    private static int portraitIndex = -1;

    public static void drawBackground(Canvas canvas, float width, float height, float alpha) {
        drawBackground(canvas, width, height, alpha, 0.0F, 0.0F);
    }

    public static void drawBackground(Canvas canvas, float width, float height, float alpha,
                                      float offsetX, float offsetY) {
        drawBackground(canvas, width, height, alpha, offsetX, offsetY, 0);
    }

    public static void drawGlassBackground(Canvas canvas, float width, float height, float offsetX, float offsetY) {
        drawBackground(canvas, width, height, 1, offsetX, offsetY, 12);
    }

    private static void drawBackground(Canvas canvas, float width, float height, float alpha,
                                       float offsetX, float offsetY, float blur) {
        Image image = selectedBackground();
        if (image == null || width <= 0 || height <= 0) return;

        float scale = Math.max(width / image.getWidth(), height / image.getHeight()) * 1.075F;
        float drawWidth = image.getWidth() * scale;
        float drawHeight = image.getHeight() * scale;
        float left = (width - drawWidth) * 0.5F + offsetX;
        float top = (height - drawHeight) * 0.5F + offsetY;
        try (Paint paint = new Paint();
             ImageFilter filter = blur > 0 ? ImageFilter.makeBlur(blur, blur, FilterTileMode.CLAMP) : null) {
            paint.setAlphaf(clamp(alpha));
            if (filter != null) paint.setImageFilter(filter);
            paint.setBlendMode(org.jetbrains.skija.BlendMode.SRC_OVER);
            canvas.drawImageRect(image,
                    Rect.makeWH(image.getWidth(), image.getHeight()),
                    Rect.makeXYWH(left, top, drawWidth, drawHeight),
                    SamplingMode.LINEAR, paint, true);
        }
    }

    public static void drawPortrait(Canvas canvas, float x, float y, float width, float height, float alpha) {
        Image image = selectedPortrait();
        if (image == null || width <= 0 || height <= 0) return;

        Rect source = Rect.makeWH(image.getWidth(), image.getHeight());
        float drawX = x;
        float drawY = y;
        float drawWidth = width;
        float drawHeight = height;
        if (isGPTDragon()) {
            source = Rect.makeXYWH(image.getWidth() * 0.49F, 0,
                    image.getWidth() * 0.51F, image.getHeight());
            float scale = Math.min(width / source.getWidth(), height / source.getHeight());
            drawWidth = source.getWidth() * scale;
            drawHeight = source.getHeight() * scale;
            drawX = x + (width - drawWidth) * 0.5F;
            drawY = y + (height - drawHeight) * 0.5F;
        }

        canvas.save();
        SkiaRender.clipRoundRect(canvas, x, y, width, height, 0.0F);
        try (Paint paint = new Paint()) {
            paint.setAlphaf(clamp(alpha));
            paint.setBlendMode(org.jetbrains.skija.BlendMode.SRC_OVER);
            canvas.drawImageRect(image,
                    source,
                    Rect.makeXYWH(drawX, drawY, drawWidth, drawHeight),
                    SamplingMode.LINEAR, paint, true);
        }
        canvas.restore();
    }

    public static void drawCrest(Canvas canvas, float x, float y, float size, float alpha) {
        int white = SkiaRender.alpha(WHITE, alpha);
        int accent = SkiaRender.alpha(ACCENT_LIGHT, alpha);
        float stroke = Math.max(0.9F, size * 0.075F);
        SkiaRender.line(canvas, x + size * 0.5F, y + size * 0.12F,
                x + size * 0.84F, y + size * 0.46F, stroke, accent);
        SkiaRender.line(canvas, x + size * 0.84F, y + size * 0.46F,
                x + size * 0.5F, y + size * 0.88F, stroke, white);
        SkiaRender.line(canvas, x + size * 0.5F, y + size * 0.88F,
                x + size * 0.16F, y + size * 0.46F, stroke, white);
        SkiaRender.line(canvas, x + size * 0.16F, y + size * 0.46F,
                x + size * 0.5F, y + size * 0.12F, stroke, accent);
        SkiaRender.circle(canvas, x + size * 0.5F, y + size * 0.46F, size * 0.07F, accent);
    }

    private static Image selectedBackground() {
        ensureAssets();
        if (backgroundImages.length == 0) return null;
        if (backgroundIndex < 0) backgroundIndex = RANDOM.nextInt(backgroundImages.length);
        return backgroundImages[backgroundIndex];
    }

    private static Image selectedPortrait() {
        ensureAssets();
        if (portraitImages.length == 0) return null;
        if (portraitIndex < 0) portraitIndex = RANDOM.nextInt(portraitImages.length);
        return portraitImages[portraitIndex];
    }

    private static void ensureAssets() {
        String style = currentStyle();
        if (backgroundImages != null && portraitImages != null && style.equals(loadedStyle)) return;
        close(backgroundImages);
        close(portraitImages);
        boolean dragon = style.equalsIgnoreCase("GPT龙娘");
        String folder = dragon ? "gpt_dragon" : "bailu";
        backgroundImages = loadAll("/assets/leadernextgen/images/" + folder + "/backgrounds/",
                dragon ? GPT_DRAGON_BACKGROUNDS : BACKGROUNDS);
        portraitImages = loadAll("/assets/leadernextgen/images/" + folder + "/portraits/",
                dragon ? GPT_DRAGON_PORTRAITS : PORTRAITS);
        loadedStyle = style;
        backgroundIndex = -1;
        portraitIndex = -1;
    }

    private static String currentStyle() {
        Client client = Client.instance;
        ClientSetting setting = client == null || client.getModuleManager() == null
                ? null : client.getModuleManager().getModule(ClientSetting.class);
        return setting == null ? "Bailu" : setting.style.getValue();
    }

    public static boolean isGPTDragon() {
        return currentStyle().equalsIgnoreCase("GPT龙娘");
    }

    private static Image[] loadAll(String prefix, String[] names) {
        Image[] images = new Image[names.length];
        int loaded = 0;
        for (String name : names) {
            try (InputStream stream = BailuTheme.class.getResourceAsStream(prefix + name)) {
                if (stream != null) images[loaded++] = Image.makeFromEncoded(stream.readAllBytes());
            } catch (IOException | RuntimeException ignored) {
            }
        }
        Image[] result = new Image[loaded];
        System.arraycopy(images, 0, result, 0, loaded);
        return result;
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    public static void close() {
        close(backgroundImages);
        close(portraitImages);
        backgroundImages = null;
        portraitImages = null;
        loadedStyle = null;
        backgroundIndex = -1;
        portraitIndex = -1;
    }

    private static void close(Image[] images) {
        if (images == null) return;
        for (Image image : images) if (image != null) image.close();
    }

    private BailuTheme() {
    }
}
