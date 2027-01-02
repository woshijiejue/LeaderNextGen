package cn.leader.module.impl.combat.backtrack;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BacktrackGeometry {
    private BacktrackGeometry() {}

    public static double yawDifference(Vec3 from, float yaw, Vec3 to) {
        float towards = (float) (-Math.atan2(to.x - from.x, to.z - from.z) * 57.29578F);
        return Math.abs(Mth.wrapDegrees(towards - yaw));
    }

    public static boolean receding(Vec3 feet, Vec3 eyes, Vec3 look, AABB localBox, Vec3 oldPos, Vec3 newPos,
                            boolean teleport, double min, double max, double closest) {
        if (feet.distanceToSqr(newPos) > (max + 1.2) * (max + 1.2)) return false;
        // Legacy living entities have a 0.1 collision border even when modern pick radius is zero.
        AABB box = localBox.inflate(0.1F);
        double next = rayDistanceSq(eyes, look, box.move(newPos), max, closest);
        if (next < 0 || next <= min * min) return false;
        double previous = rayDistanceSq(eyes, look, box.move(oldPos), max + 2, closest);
        return previous >= 0 && next > previous && (!teleport || next - previous < 64);
    }

    static double rayDistanceSq(Vec3 eyes, Vec3 look, AABB box, double range, double closest) {
        // RotationUtils.toBox blends the upper torso towards the nearest inset point.
        boolean inside = eyes.x > box.minX && eyes.x < box.maxX && eyes.y > box.minY
                && eyes.y < box.maxY && eyes.z > box.minZ && eyes.z < box.maxZ;
        Vec3 dir = look;
        if (!inside) {
            Vec3 center = new Vec3((box.minX + box.maxX) * .5, box.minY + box.getYsize() * .825,
                    (box.minZ + box.maxZ) * .5);
            Vec3 inset = new Vec3(Mth.clamp(eyes.x, box.minX + .03, box.maxX - .03),
                    Mth.clamp(eyes.y, box.minY + .03, box.maxY - .03),
                    Mth.clamp(eyes.z, box.minZ + .03, box.maxZ - .03));
            Vec3 aim = center.lerp(inset, closest).subtract(eyes);
            float yaw = (float) (Math.atan2(aim.z, aim.x) * 57.29578F) - 90F;
            float pitch = (float) (-Math.atan2(aim.y, aim.horizontalDistance()) * 57.29578F);
            dir = Vec3.directionFromRotation(pitch, yaw);
        }

        // The old calculateIntercept includes the endpoint and the exit face for eyes inside.
        double near = Double.NEGATIVE_INFINITY, far = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            double start = axis == 0 ? eyes.x : axis == 1 ? eyes.y : eyes.z;
            double delta = axis == 0 ? dir.x : axis == 1 ? dir.y : dir.z;
            double low = axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ;
            double high = axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;
            if (delta == 0) {
                if (start < low || start > high) return -1;
                continue;
            }
            double a = (low - start) / delta, b = (high - start) / delta;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
        }
        double hit = near >= 0 ? near : far;
        return near <= far && hit >= 0 && hit <= range ? hit * hit * dir.lengthSqr() : -1;
    }
}
