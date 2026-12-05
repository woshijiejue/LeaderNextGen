package cn.leader.ui.skia;

import org.jetbrains.skija.*;

public final class Backdrop {
    private Surface blurSurface;
    private Image blurred;
    private int surfaceWidth = -1;
    private int surfaceHeight = -1;
    private Paint blurPaint;
    private Paint drawPaint;
    private float sigmaX;
    private float sigmaY;

    public void capture(Skia skia, int downsample, float radius) {
        capture(skia, downsample, radius, radius);
    }

    public void capture(Skia skia, int downsample, float radiusX, float radiusY) {
        release();
        if (skia.surface == null || skia.context == null) return;

        int width = Math.max(1, skia.getWidth() / downsample);
        int height = Math.max(1, skia.getHeight() / downsample);

        if (blurSurface == null || width != surfaceWidth || height != surfaceHeight) {
            if (blurSurface != null) blurSurface.close();
            blurSurface = Surface.makeRenderTarget(skia.context, false, ImageInfo.makeN32Premul(width, height));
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
        try (Image frame = skia.surface.makeImageSnapshot()) {
            Canvas canvas = blurSurface.getCanvas();
            canvas.drawImageRect(frame, Rect.makeWH(frame.getWidth(), frame.getHeight()), Rect.makeWH(width, height), SamplingMode.LINEAR, blurPaint, true);
        }

        blurred = blurSurface.makeImageSnapshot();
    }

    public boolean isReady() {
        return blurred != null;
    }

    public void draw(Canvas canvas, float x, float y, float width, float height, float radius, float screenWidth, float screenHeight, float alpha) {
        if (blurred == null) return;

        if (drawPaint == null) drawPaint = new Paint();
        canvas.save();
        try {
            canvas.clipRRect(RRect.makeXYWH(x, y, width, height, radius), ClipMode.INTERSECT, true);
            drawPaint.setAlphaf(Math.clamp(alpha, 0F, 1F));
            canvas.drawImageRect(blurred, Rect.makeWH(blurred.getWidth(), blurred.getHeight()),
                    Rect.makeWH(screenWidth, screenHeight), SamplingMode.LINEAR, drawPaint, true);
        } finally {
            canvas.restore();
        }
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
