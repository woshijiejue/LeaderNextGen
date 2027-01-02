package cn.leader.module.impl.visual.esp;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

public final class EspProjection {
    private static final double MIN_W = 1.0E-5;

    private final Matrix4fc viewProjection;
    private final Vec3 camera;
    private final boolean zeroToOneDepth;
    private final float width;
    private final float height;
    private final Vector4f[] corners = new Vector4f[8];

    public EspProjection(Matrix4fc viewProjection, Vec3 camera, boolean zeroToOneDepth, float width, float height) {
        this.viewProjection = viewProjection;
        this.camera = camera;
        this.zeroToOneDepth = zeroToOneDepth;
        this.width = width;
        this.height = height;
        for (int i = 0; i < corners.length; i++) corners[i] = new Vector4f();
    }

    public float width() {
        return width;
    }

    public Bounds project(AABB box) {
        if (box.contains(camera)) return null;

        for (int i = 0; i < corners.length; i++) {
            Vector4f point = corners[i].set(
                    (float) (((i & 1) == 0 ? box.minX : box.maxX) - camera.x),
                    (float) (((i & 2) == 0 ? box.minY : box.maxY) - camera.y),
                    (float) (((i & 4) == 0 ? box.minZ : box.maxZ) - camera.z), 1F).mul(viewProjection);
            if (!point.isFinite()) return null;
        }

        Extents extents = new Extents();
        for (int i = 0; i < corners.length; i++) {
            for (int axis = 1; axis <= 4; axis <<= 1) {
                if ((i & axis) == 0) includeEdge(corners[i], corners[i | axis], extents);
            }
        }
        if (extents.minX >= 1F || extents.maxX <= -1F || extents.minY >= 1F || extents.maxY <= -1F) return null;

        Bounds bounds = new Bounds((extents.minX + 1F) * 0.5F * width, (1F - extents.maxY) * 0.5F * height,
                (extents.maxX + 1F) * 0.5F * width, (1F - extents.minY) * 0.5F * height);
        return bounds.right() - bounds.left() >= 1F && bounds.bottom() - bounds.top() >= 1F ? bounds : null;
    }

    private void includeEdge(Vector4f from, Vector4f to, Extents extents) {
        double start = 0D;
        double end = 1D;
        // Intersect depth planes before dividing by W to handle near-plane crossings.
        for (int plane = 0; plane < 3; plane++) {
            double a = depthDistance(from, plane);
            double b = depthDistance(to, plane);
            if (a < 0D && b < 0D) return;
            if (a < 0D) start = Math.max(start, a / (a - b));
            if (b < 0D) end = Math.min(end, a / (a - b));
        }
        if (start > end) return;
        extents.include(from, to, start);
        extents.include(from, to, end);
    }

    private double depthDistance(Vector4f point, int plane) {
        return switch (plane) {
            case 0 -> point.w - MIN_W;
            case 1 -> (double) point.w - point.z;
            default -> zeroToOneDepth ? point.z : (double) point.w + point.z;
        };
    }

    private static final class Extents {
        private float minX = Float.POSITIVE_INFINITY;
        private float minY = Float.POSITIVE_INFINITY;
        private float maxX = Float.NEGATIVE_INFINITY;
        private float maxY = Float.NEGATIVE_INFINITY;

        private void include(Vector4f from, Vector4f to, double t) {
            double w = (1D - t) * from.w + t * to.w;
            float x = (float) (((1D - t) * from.x + t * to.x) / w);
            float y = (float) (((1D - t) * from.y + t * to.y) / w);
            if (!Float.isFinite(x) || !Float.isFinite(y)) return;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
    }

    public record Bounds(float left, float top, float right, float bottom) {}
}
