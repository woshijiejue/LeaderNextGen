package cn.leader.module.impl.combat;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

final class ProjectileIntercept {
    private static final int MAX_FLIGHT_TICKS = 40;
    private static final double STEP = 0.5;

    record Flight(double speed, double drag, double gravity, double forwardOffset) {
        Vec3 position(Vec3 origin, Vec3 launch, double time) {
            double dragDistance = dragDistance(time);
            return origin.add(launch.scale(dragDistance)).add(0D, -drop(time, dragDistance), 0D);
        }

        Vec3 launchRequired(Vec3 delta, double time, Vec3 inherited) {
            double dragDistance = dragDistance(time);
            Vec3 adjusted = delta.add(0D, drop(time, dragDistance), 0D);
            double horizontal = adjusted.horizontalDistance();
            if (forwardOffset > 0D && horizontal > forwardOffset) {
                double planarScale = (horizontal - forwardOffset) / horizontal;
                adjusted = adjusted.multiply(planarScale, 1D, planarScale);
            }
            return adjusted.scale(1D / dragDistance).subtract(inherited);
        }

        private double dragDistance(double time) {
            int whole = (int) time;
            double tail = Math.pow(drag, whole);
            return (1D - tail) / (1D - drag) + (time - whole) * tail;
        }

        private double drop(double time, double dragDistance) {
            return gravity * (time - drag * dragDistance) / (1D - drag);
        }
    }

    record Aim(float yaw, float pitch, double ticks, Vec3 start, Vec3 launch) {}

    static List<Aim> solve(Flight flight, Vec3 origin, Vec3 inherited, DoubleFunction<Vec3> target) {
        List<Aim> results = new ArrayList<>(2);
        double previousTime = STEP;
        double previousError = speedError(flight, origin, inherited, target, previousTime);
        for (double time = 2 * STEP; time <= MAX_FLIGHT_TICKS; time += STEP) {
            double error = speedError(flight, origin, inherited, target, time);
            if ((previousError > 0D) != (error > 0D)) {
                double lo = previousTime;
                double hi = time;
                for (int iteration = 0; iteration < 9; iteration++) {
                    double mid = (lo + hi) * 0.5;
                    if ((speedError(flight, origin, inherited, target, mid) > 0D) == (previousError > 0D)) lo = mid;
                    else hi = mid;
                }
                double intercept = (lo + hi) * 0.5;
                Vec3 direction = flight.launchRequired(target.apply(intercept).subtract(origin), intercept, inherited);
                float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
                float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance()));
                if (Math.abs(pitch) < 78F) {
                    Vec3 start = origin.add(Vec3.directionFromRotation(0F, yaw).scale(flight.forwardOffset()));
                    Vec3 launch = direction.normalize().scale(flight.speed()).add(inherited);
                    results.add(new Aim(yaw, pitch, intercept, start, launch));
                    if (results.size() == 2) break;
                }
            }
            previousError = error;
            previousTime = time;
        }
        return results;
    }

    private static double speedError(Flight flight, Vec3 origin, Vec3 inherited,
                                     DoubleFunction<Vec3> target, double time) {
        return flight.launchRequired(target.apply(time).subtract(origin), time, inherited).lengthSqr()
                - flight.speed() * flight.speed();
    }

    private ProjectileIntercept() {}
}
