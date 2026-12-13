package cn.leader.module.impl.movement;

/** The cells crossed by the player's center, relative to the current block. */
record SnapPath(int x, int z, int firstX, int firstZ) {
    private static final SnapPath STILL = new SnapPath(0, 0, 0, 0);

    static SnapPath ahead(double x, double z, double motionX, double motionZ, double range, boolean input) {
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

    boolean crossesEdge() {
        return x != 0 || z != 0;
    }

    boolean diagonal() {
        return x != 0 && z != 0;
    }
}
