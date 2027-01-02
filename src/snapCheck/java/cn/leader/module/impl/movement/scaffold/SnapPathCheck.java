package cn.leader.module.impl.movement.scaffold;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;

/** Standalone checks for the path geometry. Run with the Gradle snapPathCheck task. */
public final class SnapPathCheck {
    private static void checkSideHits() {
        for (int base : new int[]{-33, 0, 31}) {
            BlockPos block = new BlockPos(base, 4, base);
            for (Direction face : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
                Vec3 normal = face.getUnitVec3();
                Vec3 center = Vec3.atCenterOf(block).add(normal.scale(.5));
                Vec3 eye = center.add(normal.scale(.5)).add(0, 2, 0);
                Vec3 edge = center.add(normal.z * .48, .48, normal.x * .48);
                Vec3 first = SnapPath.insetSideHit(eye, block, face, edge, Float.NaN);
                check(first.subtract(center).dot(normal) == 0, "stay on " + face);
                check(Math.abs(first.subtract(center).horizontalDistance() - .42) < 1e-6, "lateral inset");
                check(Math.abs(first.y - 4.92) < 1e-6, "upper inset");
                Vec3 stable = SnapPath.insetSideHit(eye, block, face, center, (float)Math.toDegrees(Math.atan(4)));
                check(stable.distanceTo(center) < 1e-5, "reuse reachable pitch");
                check(Math.abs(SnapPath.insetSideHit(eye, block, face, center, 89).y - 4.08) < 1e-6, "lower inset");
            }
        }
    }

    private static void check(boolean ok, String scenario) {
        if (!ok) throw new AssertionError(scenario);
    }

    public static void main(String[] args) {
        checkSideHits();
        checkStuckRescue();
        check(!SnapPath.diagonalHeading(0, 0), "no idle hold");
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                check(SnapPath.diagonalHeading(sx, sz), "diagonal heading");
                check(SnapPath.diagonalHeading(sx * 0.42, sz), "diagonal boundary");
                check(!SnapPath.diagonalHeading(sx, sz * 0.41), "straight boundary");
                check(!SnapPath.diagonalHeading(0, sz), "straight heading");
            }
        }
        for (int base : new int[]{-100, 0, 100}) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    double x = base + sx * 0.08;
                    double z = base + sz * 0.18;
                    String first = SnapPath.besideFeet(x, z, 0.3, 0.3, (dx, dz) -> dx + "," + dz);
                    check(first.equals(-sx + ",0"), "nearest side of diagonal");
                    String second = SnapPath.besideFeet(x, z, 0.3, 0.3,
                            (dx, dz) -> dx == 0 && dz == -sz ? "hit" : null);
                    check("hit".equals(second), "blocked first side");
                    var path = SnapPath.ahead(x, z, -sx, -sz, 0.3, true);
                    check(path.diagonal() && path.firstX() == -sx && path.firstZ() == 0, "diagonal order");
                    check(SnapPath.ahead(x, z, -sx, 0, 0.3, true).x() == -sx, "straight crossing");
                }
            }
        }
        check(SnapPath.besideFeet(0.5, 0.5, 0.3, 0.3, (dx, dz) -> 1) == null, "no stray blocks");
        check(SnapPath.besideFeet(0.3, 0.7, 0.3, 0.3, (dx, dz) -> 1) == null, "touch is not overlap");
        check(SnapPath.besideFeet(-0.5, -0.05, 0.3, 0.3, (dx, dz) -> dz) == 1, "single Z side");
        check(!SnapPath.ahead(0.5, 0.5, 0, 0, 0.3, true).crossesEdge(), "stationary");
        check(SnapPath.supportedFraction(t -> false) == 1D, "already airborne");
        for (int i = 0; i < 1000; i++) {
            double safe = i / 1000D;
            double stop = SnapPath.supportedFraction(t -> t <= safe);
            check(stop <= safe && safe - stop < 1D / 256, "safe edge " + i);
        }
        System.out.println("SnapPath checks passed");
    }

    private record Block(int x, int drop, int z) {
        boolean adjacent(Block other) {
            return drop == other.drop && Math.abs(x - other.x) + Math.abs(z - other.z) == 1;
        }
    }

    private static Block next(Set<Block> solid, int budget) {
        return SnapRescuePath.find(0, 0, 0, 0, 2, 4, budget,
                (x, d, z) -> !solid.contains(new Block(x, d, z)),
                (x, d, z) -> {
                    Block target = new Block(x, d, z);
                    return solid.stream().anyMatch(target::adjacent) ? target : null;
                });
    }

    private static void checkStuckRescue() {
        // Start stationary, beyond the footprint of a horizontal log or ledge.
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                int steps = Math.abs(x) + Math.abs(z);
                if (steps == 0 || steps > 4) continue;
                for (int drop = 0; drop <= 2; drop++) {
                    Set<Block> world = new HashSet<>();
                    world.add(new Block(x, drop, z));
                    check(next(world, steps - 1) == null, "insufficient time or blocks");
                    for (int left = steps; left > 0; left--) {
                        Block target = next(world, left);
                        check(target != null && target.drop == drop, "lost side support");
                        check(Math.abs(target.x) + Math.abs(target.z) == left - 1, "step must approach feet");
                        check(world.add(target), "duplicate placement");
                    }
                    check(world.contains(new Block(0, drop, 0)), "missing landing");
                }
            }
        }
        check(next(Set.of(), 10) == null, "air cannot be clicked");
        check(new Block(0, 1, 0).equals(next(Set.of(new Block(2, 0, 0), new Block(1, 1, 0)), 3)),
                "prefer immediate lower landing to a long side path");
        Block corner = SnapRescuePath.find(-1, 0, 0, 1, 1, 4, 1,
                (x, d, z) -> true, (x, d, z) -> x == -1 && z == 1 ? new Block(x, d, z) : null);
        check(new Block(-1, 0, 1).equals(corner), "corner of footprint is already a landing");
        Block blocked = SnapRescuePath.find(0, 0, 0, 0, 0, 4, 3,
                (x, d, z) -> x != 1, (x, d, z) -> x == 2 ? new Block(x, d, z) : null);
        check(blocked == null, "cannot extend through blocked cells");
        Block visible = SnapRescuePath.find(0, 0, 0, 0, 0, 4, 2,
                (x, d, z) -> true, (x, d, z) -> x == 1 && z == 0 ? new Block(x, d, z) : null);
        check(new Block(1, 0, 0).equals(visible), "retry the opposite face after an occluded one");
    }
}
