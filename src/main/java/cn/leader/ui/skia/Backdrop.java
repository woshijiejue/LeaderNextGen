package cn.leader.ui.skia;

import org.jetbrains.skija.*;

public final class Backdrop {
    private Surface blurSurface;
    private Image blurred;
    private int surfaceWidth = -1;
    private int surfaceHeight = -1;
    private int frameWidth;
    private int frameHeight;
    private Paint blurPaint;
    private Paint drawPaint;
    private float sigmaX;
    private float sigmaY;

    public void capture(Skia skia, int downsample, float radius) {
        capture(skia, downsample, radius, radius);
    }

    public void capture(Skia skia, int downsample, float radiusX, float radiusY) {
        capture(skia.surface, skia.context, downsample, radiusX, radiusY);
    }

    void capture(Surface source, DirectContext context, int downsample, float radiusX, float radiusY) {
        release();
        if (source == null) return;

        frameWidth = source.getWidth();
        frameHeight = source.getHeight();
        int width = Math.max(1, frameWidth / downsample);
        int height = Math.max(1, frameHeight / downsample);

        if (blurSurface == null || width != surfaceWidth || height != surfaceHeight) {
            if (blurSurface != null) blurSurface.close();
            blurSurface = context == null ? Surface.makeRasterN32Premul(width, height)
                    : Surface.makeRenderTarget(context, false, ImageInfo.makeN32Premul(width, height));
            surfaceWidth = width;
            surfaceHeight = height;
        }

        if (blurSurface == null) return;

        float nextSigmaX = radiusX / downsample;
        float nextSigmaY = radiusY / downsample;
        if (blurPaint == null || sigmaX != nextSigmaX || sigmaY != nextSigmaY) {
            if (blurPaint != null) blurPaint.close();
            try (ImageFilter filter = ImageFilter.makeBlur(nextSigmaX, nextSigmaY, FilterTileMode.CLAMP)) {
                blurPaint = new Paint().setImageFilter(filter).setBlendMode(BlendMode.SRC);
            }
            sigmaX = nextSigmaX;
            sigmaY = nextSigmaY;
        }
        try (Image frame = source.makeImageSnapshot()) {
            Canvas canvas = blurSurface.getCanvas();
            canvas.drawImageRect(frame, Rect.makeWH(frame.getWidth(), frame.getHeight()), Rect.makeWH(width, height), SamplingMode.LINEAR, blurPaint, true);
        }

        blurred = blurSurface.makeImageSnapshot();
    }

    public boolean isReady() {
        return blurred != null;
    }

    /** The caller owns this shader. Its coordinates are framebuffer pixels. */
    public Shader makeFrameShader() {
        if (blurred == null) return null;
        return blurred.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR,
                Matrix33.makeScale((float) frameWidth / blurred.getWidth(), (float) frameHeight / blurred.getHeight()));
    }

    public void draw(Canvas canvas, float x, float y, float width, float height, float radius, float screenWidth, float screenHeight, float alpha) {
        if (blurred == null) return;

        canvas.save();
        try {
            canvas.clipRRect(RRect.makeXYWH(x, y, width, height, radius), ClipMode.INTERSECT, true);
            drawImage(canvas, screenWidth, screenHeight, alpha);
        } finally {
            canvas.restore();
        }
    }

    // The caller clips the shape first. Sample in framebuffer coordinates even when the UI is scaled or scrolled.
    public void drawClipped(Canvas canvas, float alpha) {
        if (blurred == null) return;

        canvas.save();
        try {
            canvas.resetMatrix();
            drawImage(canvas, frameWidth, frameHeight, alpha);
        } finally {
            canvas.restore();
        }
    }

    private void drawImage(Canvas canvas, float width, float height, float alpha) {
        if (drawPaint == null) drawPaint = new Paint();
        drawPaint.setAlphaf(Math.clamp(alpha, 0F, 1F));
        canvas.drawImageRect(blurred, Rect.makeWH(blurred.getWidth(), blurred.getHeight()),
                Rect.makeWH(width, height), SamplingMode.LINEAR, drawPaint, true);
    }

    public void release() {
        if (blurred != null) {
            blurred.close();
            blurred = null;
        }
    }

    public void destroy() {
        release();
        if (drawPaint != null) {
            drawPaint.close();
            drawPaint = null;
        }
        if (blurPaint != null) {
            blurPaint.close();
            blurPaint = null;
        }
        if (blurSurface != null) {
            blurSurface.close();
            blurSurface = null;
        }
    }
}
