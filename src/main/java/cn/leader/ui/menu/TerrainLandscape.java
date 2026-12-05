package cn.leader.ui.menu;

import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.Picture;
import org.jetbrains.skija.PictureRecorder;
import org.jetbrains.skija.Rect;
import org.jetbrains.skija.Shader;

final class TerrainLandscape {
    private static final int COLUMNS = 17;
    private static final int ROWS = 15;
    private static final float HALF_WIDTH = 14.5F;
    private static final float HALF_DEPTH = HALF_WIDTH / 2F;
    private static final float STEP = 10F;
    private static final int WATER_HEIGHT = 2;

    static Picture record() {
        Tile[][] tiles = terrain();
        try (PictureRecorder recorder = new PictureRecorder(); Path face = new Path();
             Paint paint = new Paint().setAntiAlias(true)) {
            Canvas canvas = recorder.beginRecording(Rect.makeLTRB(-280, -155, 310, 285));
            drawGround(canvas, face, paint);
            for (int depth = 0; depth < COLUMNS + ROWS - 1; depth++) {
                for (int x = Math.max(0, depth - ROWS + 1); x <= Math.min(COLUMNS - 1, depth); x++) {
                    int z = depth - x;
                    Tile tile = tiles[x][z];
                    if (tile.height() == 0) continue;
                    int east = x + 1 < COLUMNS ? tiles[x + 1][z].height() : 0;
                    int south = z + 1 < ROWS ? tiles[x][z + 1].height() : 0;
                    drawTile(canvas, face, paint, x, z, tile, east, south);
                }
            }
            return recorder.finishRecordingAsPicture();
        }
    }

    private static Tile[][] terrain() {
        Tile[][] tiles = new Tile[COLUMNS][ROWS];
        for (int x = 0; x < COLUMNS; x++) {
            for (int z = 0; z < ROWS; z++) {
                int variation = noise(x, z);
                double dx = (x - 8.0) / 8.8;
                double dz = (z - 7.3) / 8.1;
                if (dx * dx + dz * dz > 1.12 + (variation % 4) * 0.045) {
                    tiles[x][z] = new Tile(0, false, false);
                    continue;
                }

                double channel = 10.6 + Math.sin(z * 0.55) * 1.3 + z * 0.065;
                double distanceToRiver = Math.abs(x - channel);
                double lake = Math.hypot((x - 12) / 2.9, (z - 3.2) / 2.5);
                boolean water = distanceToRiver < 1.0 || lake <= 1.0;
                double ridge = Math.max(peak(x, z, 4, 5, 11, 1.53), peak(x, z, 5, 10, 8, 1.34));
                double shoulder = peak(x, z, 14, 8, 6, 1.37);
                int height = water ? WATER_HEIGHT : Math.max(2, (int) Math.round(Math.max(ridge, shoulder)));
                if (!water && distanceToRiver < 2.3) height = Math.min(height, 3);
                boolean tree = !water && height >= 3 && height <= 7 && variation % 7 == 0;
                tiles[x][z] = new Tile(height, water, tree);
            }
        }
        return tiles;
    }

    private static double peak(int x, int z, int cx, int cz, int height, double slope) {
        return height - Math.hypot(x - cx, (z - cz) * 0.88) * slope;
    }

    private static void drawGround(Canvas canvas, Path contour, Paint paint) {
        canvas.save();
        try {
            canvas.translate(13, 169);
            canvas.scale(1, 0.40F);
            try (Shader shadow = Shader.makeRadialGradient(0, 0, 249, new int[]{
                    0xAA0A1520, 0x390A1520, 0x000A1520})) {
                canvas.drawCircle(0, 0, 249, paint.setShader(shadow));
                paint.setShader(null);
            }
            for (int ring = 0; ring < 3; ring++) {
                float radius = 167 + ring * 28F;
                contour.rewind();
                for (int i = 0; i < 80; i++) {
                    double angle = i * Math.PI / 40;
                    double offset = 13 * Math.sin(angle * 3 + 0.5) + 8 * Math.cos(angle * 5 + 0.3);
                    float x = (float) (Math.cos(angle) * (radius + offset));
                    float y = (float) (Math.sin(angle) * (radius + offset));
                    if (i == 0) contour.moveTo(x, y);
                    else contour.lineTo(x, y);
                }
                contour.closePath();
                canvas.drawPath(contour, paint.setStroke(true).setStrokeWidth(0.9F).setColor(0x2C7CAEA7));
            }
            paint.setStroke(false);
        } finally {
            canvas.restore();
        }
    }

    private static void drawTile(Canvas canvas, Path face, Paint paint, int x, int z, Tile tile, int east, int south) {
        int height = tile.height();
        int variation = noise(x, z);
        float cx = (x - z) * HALF_WIDTH;
        float top = (x + z) * HALF_DEPTH - height * STEP;
        float middle = top + HALF_DEPTH;
        float front = top + 2 * HALF_DEPTH;
        int light = (variation % 7) - 3;
        if (height > east) drawWall(canvas, face, paint, cx + HALF_WIDTH, middle, cx, front,
                height, east, tile.water(), light + 8);
        if (height > south) drawWall(canvas, face, paint, cx, front, cx - HALF_WIDTH, middle,
                height, south, tile.water(), light - 6);

        int topColor = tile.water() ? 0xFF487B83 : height >= 8 ? 0xFF9EB6AF : height == 7 ? 0xFF809F91 : 0xFF638975;
        polygon(canvas, face, paint, tone(topColor, light * 2), cx, top, cx + HALF_WIDTH, middle,
                cx, front, cx - HALF_WIDTH, middle);
        if (tile.water()) {
            if (variation % 2 == 0) {
                paint.setStrokeWidth(0.7F).setColor(0x6479BFC0);
                canvas.drawLine(cx - 5, middle, cx + 4, middle, paint);
            }
        } else if (tile.tree()) {
            drawTree(canvas, face, paint, cx, middle + 1, 8.5F + variation % 4);
        } else if (variation % 6 == 0) {
            polygon(canvas, face, paint, tone(topColor, height >= 8 ? -12 : 11),
                    cx - 6, middle - 1, cx - 2, middle - 3, cx + 3, middle - 1, cx - 2, middle + 2);
        }
    }

    private static void drawWall(Canvas canvas, Path face, Paint paint, float left, float leftY,
                                 float right, float rightY, int height, int neighbor, boolean water, int light) {
        float exposed = (height - neighbor) * STEP;
        int stone = water ? 0xFF33535D : 0xFF374C52;
        polygon(canvas, face, paint, tone(stone, light), left, leftY, right, rightY,
                right, rightY + exposed, left, leftY + exposed);

        float edge = Math.min(4F, exposed);
        int cap = water ? 0xFF4A7278 : height >= 8 ? 0xFF77928B : 0xFF506F61;
        polygon(canvas, face, paint, tone(cap, light), left, leftY, right, rightY,
                right, rightY + edge, left, leftY + edge);
    }

    private static void drawTree(Canvas canvas, Path face, Paint paint, float x, float y, float height) {
        paint.setStrokeWidth(1.6F).setColor(0xFF384A45);
        canvas.drawLine(x, y, x, y - 5, paint);
        for (int tier = 0; tier < 2; tier++) {
            float base = y - 2 - tier * 4;
            float width = height * (tier == 0 ? 0.49F : 0.35F);
            float tip = base - height * 0.66F;
            polygon(canvas, face, paint, 0xFF31574F, x, tip, x - width, base, x, base + 2);
            polygon(canvas, face, paint, 0xFF4A7768, x, tip, x, base + 2, x + width, base);
        }
    }

    private static void polygon(Canvas canvas, Path face, Paint paint, int color, float... points) {
        face.rewind();
        face.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) face.lineTo(points[i], points[i + 1]);
        face.closePath();
        canvas.drawPath(face, paint.setColor(color));
    }

    private static int noise(int x, int z) {
        int hash = x * 374761393 + z * 668265263;
        hash = (hash ^ (hash >>> 13)) * 1274126177;
        return (hash ^ (hash >>> 16)) & Integer.MAX_VALUE;
    }

    private static int tone(int color, int light) {
        int r = Math.clamp(((color >>> 16) & 255) + light, 0, 255);
        int g = Math.clamp(((color >>> 8) & 255) + light, 0, 255);
        int b = Math.clamp((color & 255) + light, 0, 255);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private record Tile(int height, boolean water, boolean tree) {
    }

    private TerrainLandscape() {
    }
}
