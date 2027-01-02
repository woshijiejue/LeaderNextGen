package cn.leader.util.player;

import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Convex pieces of the target's entry faces. All coordinates are relative to the eye. */
public final class VisibleFaces {
    private static final Axis[] AXES = Axis.values();
    private static final int MAX_PIECES = 48;
    private List<List<Vec3>> faces = new ArrayList<>();

    public VisibleFaces(AABB box) {
        for (int i = 0; i < AXES.length; i++) {
            Axis axis = AXES[i];
            double depth = Math.clamp(0D, box.min(axis), box.max(axis));
            if (depth == 0D) continue;
            Axis u = AXES[(i + 1) % 3], v = AXES[(i + 2) % 3];
            Vec3 a = new Vec3(box.minX, box.minY, box.minZ).with(axis, depth);
            Vec3 c = new Vec3(box.maxX, box.maxY, box.maxZ).with(axis, depth);
            faces.add(List.of(a, a.with(u, box.max(u)), c, a.with(v, box.max(v))));
        }
    }

    public List<List<Vec3>> faces() {
        return faces;
    }

    // A box casts a convex shadow bounded by its near faces and planes through
    // the eye and silhouette edges. Keep the outside of each plane, then
    // continue clipping only the inside. No fixed inset can erase a thin strip.
    public void subtract(AABB obstacle) {
        List<List<Vec3>> remaining = new ArrayList<>();
        for (List<Vec3> face : faces) {
            List<Vec3> inside = face;
            for (Axis axis : AXES) {
                double near = Math.clamp(0D, obstacle.min(axis), obstacle.max(axis));
                if (near == 0D || inside.isEmpty()) continue;
                Vec3 normal = Vec3.ZERO.with(axis, Math.signum(near));
                inside = split(inside, normal, Math.abs(near), remaining);
                for (Axis side : AXES) {
                    if (side == axis || inside.isEmpty()) continue;
                    // In the (axis, side) plane, an edge at (near, h) projects
                    // to side = h * axis / near. Only outward edges bound the shadow.
                    if (obstacle.max(side) >= 0D) {
                        Vec3 plane = Vec3.ZERO.with(axis, obstacle.max(side) / near).with(side, -1D);
                        inside = split(inside, plane, 0D, remaining);
                    }
                    if (obstacle.min(side) <= 0D && !inside.isEmpty()) {
                        Vec3 plane = Vec3.ZERO.with(axis, -obstacle.min(side) / near).with(side, 1D);
                        inside = split(inside, plane, 0D, remaining);
                    }
                }
            }
            if (remaining.size() >= MAX_PIECES) break;
        }
        faces = remaining;
    }

    private static List<Vec3> split(List<Vec3> polygon, Vec3 normal, double offset, List<List<Vec3>> remaining) {
        List<Vec3> inside = new ArrayList<>(), outside = new ArrayList<>();
        Vec3 previous = polygon.getLast();
        double a = normal.dot(previous) - offset;
        for (Vec3 point : polygon) {
            double b = normal.dot(point) - offset;
            if ((a < 0D) != (b < 0D)) {
                Vec3 crossing = previous.lerp(point, a / (a - b));
                inside.add(crossing);
                outside.add(crossing);
            }
            (b < 0D ? outside : inside).add(point);
            previous = point;
            a = b;
        }
        if (outside.size() >= 3) remaining.add(outside);
        return inside;
    }

    public static Vec3 center(List<Vec3> face) {
        Vec3 sum = Vec3.ZERO;
        for (Vec3 point : face) sum = sum.add(point);
        return sum.scale(1D / face.size());
    }

    // The perpendicular projection onto the original face is tried on the
    // fast path. After clipping, the closest remaining point may lie on an edge.
    public static Vec3 closestEdge(List<Vec3> face) {
        Vec3 best = face.getLast(), start = best;
        for (Vec3 end : face) {
            Vec3 edge = end.subtract(start);
            if (edge.lengthSqr() > 0D) {
                Vec3 point = start.lerp(end, Math.clamp(-start.dot(edge) / edge.lengthSqr(), 0D, 1D));
                if (point.lengthSqr() < best.lengthSqr()) best = point;
            }
            start = end;
        }
        return best;
    }
}
