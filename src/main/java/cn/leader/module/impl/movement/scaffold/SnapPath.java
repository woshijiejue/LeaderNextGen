package cn.leader.module.impl.movement.scaffold;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.function.DoublePredicate;

/** The cells crossed by the player's center, relative to the current block. */
public record SnapPath(int x, int z, int firstX, int firstZ) {
    private static final SnapPath STILL = new SnapPath(0, 0, 0, 0);

    public static SnapPath ahead(double x, double z, double motionX, double motionZ, double range, boolean input) {
        double length = Math.hypot(motionX, motionZ);
        if (length < 1.0E-4D || !input && length < 0.03D) return STILL;
        double distance = input ? range : Math.min(range, length);
        double dx = motionX / length * distance;
        double dz = motionZ / length * distance;
        double localX = x - Math.floor(x);
        double localZ = z - Math.floor(z);
        int nextX = (int) Math.floor(localX + dx);
        int nextZ = (int) Math.floor(localZ + dz);
        if (nextX == 0 && nextZ == 0) return STILL;
        if (nextX == 0 || nextZ == 0) return new SnapPath(nextX, nextZ, nextX, nextZ);
        double crossX = ((dx > 0D ? 1D : 0D) - localX) / dx;
        double crossZ = ((dz > 0D ? 1D : 0D) - localZ) / dz;
        return crossX <= crossZ ? new SnapPath(nextX, nextZ, nextX, 0) : new SnapPath(nextX, nextZ, 0, nextZ);
    }

    public boolean crossesEdge() {
        return x != 0 || z != 0;
    }

    public boolean diagonal() {
        return x != 0 && z != 0;
    }

    // Keep the normal coordinate on the face. Reuse the last pitch as far as
    // the interior of this full block allows, including at negative coordinates.
    public static Vec3 insetSideHit(Vec3 eye, BlockPos block, Direction face, Vec3 hit, float pitch) {
        double x = face.getStepX() == 0 ? inset(hit.x, block.getX()) : hit.x;
        double z = face.getStepZ() == 0 ? inset(hit.z, block.getZ()) : hit.z;
        double y = pitch > 0F && pitch < 90F
                ? eye.y - Math.hypot(x - eye.x, z - eye.z) * Math.tan(Math.toRadians(pitch)) : hit.y;
        return new Vec3(x, inset(y, block.getY()), z);
    }

    private static double inset(double value, int base) {
        return Math.clamp(value, base + 0.08D, base + 0.92D);
    }

    // Nearest of eight headings. A diagonal bridge can cross only one edge in a tick.
    public static boolean diagonalHeading(double x, double z) {
        double ax = Math.abs(x), az = Math.abs(z);
        return Math.min(ax, az) > Math.max(ax, az) * (Math.sqrt(2D) - 1D);
    }

    /** Nearest overlapping edge first. A face neighbour can also connect a diagonal gap. */
    public static <T> T besideFeet(double x, double z, double halfWidth, double halfDepth, CellProbe<T> probe) {
        double localX = x - Math.floor(x);
        double localZ = z - Math.floor(z);
        double overlapX = halfWidth - Math.min(localX, 1D - localX);
        double overlapZ = halfDepth - Math.min(localZ, 1D - localZ);
        int sx = localX < 0.5D ? -1 : 1;
        int sz = localZ < 0.5D ? -1 : 1;
        if (overlapX > 0.001D && overlapX >= overlapZ) {
            T result = probe.at(sx, 0);
            if (result != null) return result;
        }
        if (overlapZ > 0.001D) {
            T result = probe.at(0, sz);
            if (result != null) return result;
        }
        return overlapX > 0.001D && overlapX < overlapZ ? probe.at(sx, 0) : null;
    }

    @FunctionalInterface
    public interface CellProbe<T> {
        T at(int dx, int dz);
    }

    // Called only if the endpoint is unsupported. Keep both axes on the original path.
    public static double supportedFraction(DoublePredicate supported) {
        if (!supported.test(0D)) return 1D;
        double lo = 0D, hi = 1D;
        for (int i = 0; i < 8; i++) {
            double mid = (lo + hi) * 0.5D;
            if (supported.test(mid)) lo = mid;
            else hi = mid;
        }
        return lo;
    }
}
