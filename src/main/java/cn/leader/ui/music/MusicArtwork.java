package cn.leader.ui.music;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.skija.ColorAlphaType;
import org.jetbrains.skija.ColorType;
import org.jetbrains.skija.Image;
import org.jetbrains.skija.ImageInfo;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;

public final class MusicArtwork implements AutoCloseable {
    public static final MusicArtwork SHARED = new MusicArtwork();
    private static final int CACHE_LIMIT = 4;
    private static final int BASE_COLOR = 0xFF344C60;
    private final LinkedHashMap<Long, Entry> covers = new LinkedHashMap<>(8, 0.75F, true);
    private Entry selected;
    private Entry fallback;

    private MusicArtwork() {}

    int sleeveColor() {
        Entry art = menuCover();
        Pixels pixels = art.pixels();
        return pixels == null ? BASE_COLOR : pixels.color;
    }

    void draw(GuiGraphicsExtractor graphics, int x, int y, int size) {
        Entry art = menuCover();
        Pixels pixels = art.pixels();
        if (pixels == null) {
            graphics.fillGradient(x, y, x + size, y + size, 0xFF618588, 0xFF222840);
            return;
        }
        if (!art.uploaded) {
            NativeImage nativeImage = new NativeImage(pixels.width, pixels.height, false);
            DynamicTexture texture = null;
            try {
                nativeImage.getPixelBytes().put(pixels.rgba);
                texture = new DynamicTexture(() -> "网易云专辑封面", nativeImage);
                Minecraft.getInstance().getTextureManager().register(art.texture, texture);
                art.uploaded = true;
            } finally {
                if (!art.uploaded) {
                    if (texture == null) nativeImage.close();
                    else texture.close();
                }
            }
        }
        graphics.blit(art.texture, x, y, x + size, y + size, 0, 1, 0, 1);
    }

    /** Borrowed for this frame. The cache owns and closes the raster image. */
    public Image hudCover() {
        Entry art = current();
        if (art == null) return null;
        Pixels pixels = art.pixels();
        if (pixels == null) return null;
        if (art.hud == null) {
            var info = new ImageInfo(pixels.width, pixels.height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL);
            art.hud = Image.makeRaster(info, pixels.rgba, pixels.width * 4L);
        }
        return art.hud;
    }

    private Entry menuCover() {
        Entry art = current();
        if (art != null && art.pixels() != null) return art;
        if (fallback == null) fallback = new Entry(0, null);
        return fallback;
    }

    private Entry current() {
        long id = CloudMusic.songId();
        if (id == 0) return null;
        if (selected == null || selected.id != id) selected = covers.get(id);
        byte[] bytes = CloudMusic.coverBytes();
        if (bytes == null) return selected;
        if (selected != null) {
            if (bytes == selected.source || !selected.failed()) return selected;
            selected.close();
        }
        selected = new Entry(id, bytes);
        covers.put(id, selected);
        if (covers.size() > CACHE_LIMIT) covers.pollFirstEntry().getValue().close();
        return selected;
    }

    private static Pixels prepare(byte[] encoded) {
        try {
            BufferedImage image = encoded == null ? sleeve() : decode(encoded);
            if (image == null) return null;
            int width = image.getWidth();
            int height = image.getHeight();
            int[] colors = image.getRGB(0, 0, width, height, null, 0, width);
            byte[] rgba = new byte[colors.length * 4];
            int offset = 0;
            for (int color : colors) {
                rgba[offset++] = (byte)(color >>> 16);
                rgba[offset++] = (byte)(color >>> 8);
                rgba[offset++] = (byte)color;
                rgba[offset++] = (byte)(color >>> 24);
            }
            int red = 0, green = 0, blue = 0;
            for (int row = 0; row < 8; row++) {
                for (int col = 0; col < 8; col++) {
                    int rgb = colors[((2 * row + 1) * height / 16) * width + (2 * col + 1) * width / 16];
                    red += (rgb >>> 16) & 255;
                    green += (rgb >>> 8) & 255;
                    blue += rgb & 255;
                }
            }
            int tint = 0xFF000000 | ((17 + red / 210) << 16) | ((28 + green / 210) << 8) | (38 + blue / 210);
            return new Pixels(width, height, rgba, tint);
        } catch (IOException | RuntimeException error) {
            cn.leader.Client.logger.debug("Album cover could not be prepared", error);
            return null;
        }
    }

    private static BufferedImage decode(byte[] encoded) throws IOException {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(encoded))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                int longest = Math.max(reader.getWidth(0), reader.getHeight(0));
                int scale = Math.ceilDiv(longest, 256);
                var params = reader.getDefaultReadParam();
                params.setSourceSubsampling(scale, scale, 0, 0);
                return reader.read(0, params);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage sleeve() {
        int size = 256;
        var sleeve = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        var canvas = sleeve.createGraphics();
        try {
            canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            canvas.setPaint(new GradientPaint(0, 0, new Color(0x618588), size, size, new Color(0x222840)));
            canvas.fillRect(0, 0, size, size);
            try (var stream = MusicArtwork.class.getResourceAsStream("/assets/leadernextgen/images/raindrop/lakeshore.jpg")) {
                var lake = stream == null ? null : ImageIO.read(stream);
                if (lake != null) {
                    int crop = Math.min(lake.getHeight(), lake.getWidth());
                    int left = (lake.getWidth() - crop) / 2;
                    canvas.drawImage(lake, 0, 0, size, size, left, 0, left + crop, crop, null);
                }
            } catch (IOException ignored) {}
            canvas.setColor(new Color(0xBB102033, true));
            canvas.fillOval(28, 28, 200, 200);
            for (int inset = 30; inset < 102; inset += 5) {
                canvas.setColor(new Color(0x345EABBB, true));
                canvas.drawOval(inset, inset, size - inset * 2, size - inset * 2);
            }
            canvas.setColor(new Color(0xA7CFD0));
            canvas.fillOval(102, 102, 52, 52);
            canvas.setColor(new Color(0x193343));
            canvas.fillOval(123, 123, 10, 10);
        } finally {
            canvas.dispose();
        }
        return sleeve;
    }

    @Override
    public void close() {
        covers.values().forEach(Entry::close);
        covers.clear();
        if (fallback != null) fallback.close();
        fallback = null;
        selected = null;
    }

    private record Pixels(int width, int height, byte[] rgba, int color) {}

    private static final class Entry {
        final long id;
        final byte[] source;
        final Identifier texture;
        final CompletableFuture<Pixels> preparation;
        boolean uploaded;
        Image hud;

        Entry(long id, byte[] source) {
            this.id = id;
            this.source = source;
            this.texture = Identifier.fromNamespaceAndPath("leadernextgen", "player/artwork/" + id);
            this.preparation = CompletableFuture.supplyAsync(() -> prepare(source));
        }

        Pixels pixels() { return preparation.getNow(null); }

        boolean failed() { return preparation.isDone() && pixels() == null; }

        void close() {
            preparation.cancel(false);
            if (hud != null) hud.close();
            if (uploaded) Minecraft.getInstance().getTextureManager().release(texture);
        }
    }
}
