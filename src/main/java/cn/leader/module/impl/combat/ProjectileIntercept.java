package cn.leader.module.impl.combat;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

final class ProjectileIntercept {
    private static final int MAX_FLIGHT_TICKS = 40;
    private static final double STEP = 0.5;

    record Flight(double speed, double drag, double gravity, double forwardOffset, double pitchSpeed,
                  double sideOffset, boolean gravityAfterMove) {
        Flight(double speed, double drag, double gravity, double forwardOffset, double pitchSpeed) {
            this(speed, drag, gravity, forwardOffset, pitchSpeed, 0D, false);
        }

        static Flight legacy(boolean rod) {
            return new Flight(1.5D, rod ? 0.92D : 0.99D, rod ? 0.04D * 0.92D : 0.03D, 0D, 0D, 0.16D, true);
        }

        Flight(double speed, double drag, double gravity, double forwardOffset) {
            this(speed, drag, gravity, forwardOffset, 0D);
        }

        // The fishing hook adds a scaled copy of the unnormalised direction to its base speed.
        double speedAt(Vec3 direction) {
            if (pitchSpeed == 0D) return speed;
            double horizontal = direction.horizontalDistance();
            double slope = horizontal > 0D ? direction.y / horizontal : 5D;
            return speed + pitchSpeed * Math.hypot(1D, Math.clamp(slope, -5D, 5D));
        }

        Vec3 position(Vec3 origin, Vec3 launch, double time) {
            double dragDistance = dragDistance(time);
            return origin.add(launch.scale(dragDistance)).add(0D, -drop(time, dragDistance), 0D);
        }

        Vec3 launchRequired(Vec3 delta, double time, Vec3 inherited) {
            double dragDistance = dragDistance(time);
            Vec3 adjusted = delta.add(0D, drop(time, dragDistance), 0D);
            double horizontal = adjusted.horizontalDistance();
            if (sideOffset > 0D && horizontal > sideOffset) {
                // In 1.8 the spawn point sits to one side of the yaw axis.
                double sin = sideOffset / horizontal;
                double cos = Math.sqrt(1D - sin * sin);
                adjusted = new Vec3((adjusted.x * cos + adjusted.z * sin) * cos, adjusted.y,
                        (adjusted.z * cos - adjusted.x * sin) * cos);
            }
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
            return gravity * (time - (gravityAfterMove ? dragDistance : drag * dragDistance)) / (1D - drag);
        }
    }

    record Aim(float yaw, float pitch, double ticks, Vec3 start, Vec3 launch) {}

    // Sample the remote interpolation destination, which can stay unchanged for several frames.
    static final class Track {
        private Vec3 position = Vec3.ZERO;
        private Vec3 velocity = Vec3.ZERO;
        private int changedAt;
        private int sampledAt;
        private int cadence = 1;
        private Vec3 previousStep = Vec3.ZERO;
        private Vec3 olderStep = Vec3.ZERO;

        Vec3 position() { return position; }
        Vec3 velocity() { return velocity; }
        int age() { return Math.min(2, sampledAt - changedAt); }

        void sample(Vec3 latest, Vec3 visibleStep, int tick, boolean newTarget) {
            int elapsed = tick - changedAt;
            if (newTarget || tick < sampledAt || tick - sampledAt > 3) {
                velocity = visibleStep.lengthSqr() <= 1D ? visibleStep : Vec3.ZERO;
                cadence = 1;
                previousStep = olderStep = Vec3.ZERO;
            } else if (tick == sampledAt) {
                return;
            } else if (latest.distanceToSqr(position) < 1.0E-8D) {
                sampledAt = tick;
                if (elapsed >= 3 || elapsed > cadence) {
                    velocity = previousStep = olderStep = Vec3.ZERO;
                }
                return;
            } else {
                cadence = elapsed <= 3 ? elapsed : 1;
                Vec3 step = latest.subtract(position).scale(1D / cadence);
                if (step.lengthSqr() > 2.25D || latest.distanceToSqr(position) > 9D) {
                    velocity = previousStep = olderStep = Vec3.ZERO;
                } else {
                    double speed = step.horizontalDistance();
                    double oldSpeed = previousStep.horizontalDistance();
                    double dot = previousStep.x * step.x + previousStep.z * step.z;
                    boolean steady = oldSpeed > 0.02D && dot > 0.94D * speed * oldSpeed
                            && speed > oldSpeed * 0.65D && speed < oldSpeed * 1.5D;
                    // Average quantised steps only while the target maintains its heading and speed.
                    Vec3 horizontal = step;
                    if (steady) {
                        horizontal = olderStep == Vec3.ZERO ? step.add(previousStep).scale(0.5D)
                                : step.add(previousStep).add(olderStep).scale(1D / 3D);
                    }
                    olderStep = steady ? previousStep : Vec3.ZERO;
                    previousStep = step;
                    velocity = new Vec3(horizontal.x, step.y, horizontal.z);
                }
            }
            position = latest;
            sampledAt = changedAt = tick;
        }
    }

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
                    Vec3 forward = Vec3.directionFromRotation(0F, yaw);
                    Vec3 start = origin.add(forward.scale(flight.forwardOffset()))
                            .add(-forward.z * flight.sideOffset(), 0D, forward.x * flight.sideOffset());
                    Vec3 launch = direction.normalize().scale(flight.speedAt(direction)).add(inherited);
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
        Vec3 required = flight.launchRequired(target.apply(time).subtract(origin), time, inherited);
        double speed = flight.speedAt(required);
        return required.lengthSqr() - speed * speed;
    }

    private ProjectileIntercept() {}
}
