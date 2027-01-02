package cn.leader.module.impl.combat.autoprojectiles;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

public final class ProjectileIntercept {
    private static final int MAX_FLIGHT_TICKS = 40;
    private static final double STEP = 0.5;

    // Project the rear edge of the target box onto the original cast direction.
    public static boolean pastTarget(Vec3 forward, Vec3 hook, AABB box) {
        double farX = forward.x >= 0D ? box.maxX : box.minX;
        double farZ = forward.z >= 0D ? box.maxZ : box.minZ;
        return (hook.x - farX) * forward.x + (hook.z - farZ) * forward.z > 0D;
    }

    public record Flight(double speed, double drag, double gravity, double forwardOffset, double pitchSpeed,
                  double sideOffset, boolean gravityAfterMove) {
        public Flight(double speed, double drag, double gravity, double forwardOffset, double pitchSpeed) {
            this(speed, drag, gravity, forwardOffset, pitchSpeed, 0D, false);
        }

        public static Flight legacy(boolean rod) {
            return new Flight(1.5D, rod ? 0.92D : 0.99D, rod ? 0.04D * 0.92D : 0.03D, 0D, 0D, 0.16D, true);
        }

        public Flight(double speed, double drag, double gravity, double forwardOffset) {
            this(speed, drag, gravity, forwardOffset, 0D);
        }

        // The fishing hook adds a scaled copy of the unnormalised direction to its base speed.
        double speedAt(Vec3 direction) {
            if (pitchSpeed == 0D) return speed;
            double horizontal = direction.horizontalDistance();
            double slope = horizontal > 0D ? direction.y / horizontal : 5D;
            return speed + pitchSpeed * Math.hypot(1D, Math.clamp(slope, -5D, 5D));
        }

        public Vec3 position(Vec3 origin, Vec3 launch, double time) {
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

    public record Aim(float yaw, float pitch, double ticks, Vec3 start, Vec3 launch) {}

    // Sample the remote interpolation destination, which can stay unchanged for several frames.
    public static final class Track {
        private Vec3 position = Vec3.ZERO;
        private Vec3 velocity = Vec3.ZERO;
        private int changedAt;
        private int sampledAt;
        private final Vec3[] history = new Vec3[64];
        private int count;
        private int cursor;
        private int quiet;
        private boolean reliable;
        private int stableSince;
        private double velocityError;
        private int strideTicks = 1;
        private int verticalSpan = 1;

        public Vec3 position() { return position; }
        public Vec3 velocity() { return velocity; }
        public int verticalSpan() { return verticalSpan; }
        public int age() { return Math.min(4, sampledAt - changedAt); }

        public boolean stationary() {
            return sampledAt - changedAt >= 4;
        }

        private Vec3 ago(int ticks) {
            return history[Math.floorMod(cursor - ticks, history.length)];
        }

        public void sample(Vec3 latest, Vec3 visibleStep, int tick, boolean newTarget) {
            boolean reset = newTarget || tick < sampledAt || tick - sampledAt > 1 || latest.distanceToSqr(position) > 2.25D;
            if (!reset && tick == sampledAt) return;
            if (reset) {
                count = quiet = 0;
                velocity = visibleStep.lengthSqr() <= 1D ? visibleStep : Vec3.ZERO;
                reliable = false;
                stableSince = tick;
                velocityError = 0D;
                strideTicks = verticalSpan = 1;
            }
            int elapsed = Math.max(1, tick - changedAt);
            Vec3 delta = latest.subtract(position);
            boolean changed = delta.lengthSqr() > 1.0E-8D;
            boolean moving = delta.horizontalDistanceSqr() > 0.0001D;
            if (reset || changed) changedAt = tick;
            quiet = reset || moving ? 0 : quiet + 1;
            sampledAt = tick;
            position = latest;
            cursor = (cursor + 1) % history.length;
            history[cursor] = latest;
            count = Math.min(history.length, count + 1);
            if (count < 2) return;

            if (changed) verticalSpan = elapsed <= 3 ? elapsed : 1;
            double vertical = changed ? delta.y / verticalSpan : velocity.y;
            if (quiet >= 4) {
                velocity = new Vec3(0D, stationary() ? 0D : vertical, 0D);
                velocityError = 0D;
                reliable = true;
                stableSince = tick;
                return;
            }
            // A held interpolation endpoint is not a zero-speed measurement.
            // Keep the last fit and advance time only via age().
            if (!changed) return;
            if (moving) strideTicks = Math.clamp(elapsed, 1, 3);
            Vec3 step = delta.scale(1D / Math.min(3, elapsed));
            double previousSpeed = velocity.horizontalDistance();
            double speed = step.horizontalDistance();
            double dot = step.x * velocity.x + step.z * velocity.z;
            boolean turn = previousSpeed > .05D && dot < .75D * previousSpeed * speed;
            boolean brake = previousSpeed > .10D && speed < previousSpeed * .55D;
            if (turn || brake || elapsed > 3) {
                stableSince = elapsed > 3 ? tick : tick - elapsed;
                reliable = false;
                velocityError = previousSpeed + speed;
                velocity = new Vec3(step.x, vertical, step.z);
                return;
            }

            // Fit between actual position changes. A raw four-frame difference
            // can contain either one or two three-tick batches, depending on phase.
            int available = Math.min(count - 1, tick - stableSince);
            int span = endpointSpan(4, available);
            int recentSpan = endpointSpan(2, available);
            Vec3 mean = latest.subtract(ago(span)).scale(1D / span);
            Vec3 recent = latest.subtract(ago(recentSpan)).scale(1D / recentSpan);
            Vec3 fitted = mean.lerp(recent, .35D);
            velocityError = mean.subtract(recent).horizontalDistance() * .65D
                    + step.subtract(recent).horizontalDistance() * .15D;
            reliable = span >= 4 && speed > .015D && recent.horizontalDistance() > .02D
                    && recent.x * mean.x + recent.z * mean.z > .92D * mean.horizontalDistance() * recent.horizontalDistance()
                    && recent.horizontalDistance() + .035D >= mean.horizontalDistance();
            velocity = new Vec3(fitted.x, vertical, fitted.z);
        }

        private int endpointSpan(int desired, int available) {
            int span = Math.min(desired, available);
            while (span < available && ago(span).distanceToSqr(ago(span + 1)) < 1.0E-8D) span++;
            return span;
        }

        public boolean confident(double ticks, double jitterTicks, double halfWidth) {
            if (count < 4 || quiet < 4 && (!reliable || age() >= strideTicks)) return false;
            double uncertainty = velocityError * Math.max(1D, ticks)
                    + velocity.horizontalDistance() * Math.min(4D, jitterTicks) * 0.5D;
            return uncertainty <= Math.max(0.10D, halfWidth - 0.04D);
        }

        public double recentFloor() {
            double floor = position.y;
            for (int i = 1; i < Math.min(count, 13); i++) floor = Math.min(floor, ago(i).y);
            return floor;
        }

        public boolean predictable(Vec3 origin, double ticks) {
            if (count < 4) return false;
            Vec3 line = position.subtract(origin);
            double distance = line.horizontalDistance();
            if (distance < 0.1D) return false;
            double dx = line.z / distance, dz = -line.x / distance;
            double lateral = velocity.x * dx + velocity.z * dz;
            if (quiet >= 4) return true;
            if (!reliable || age() >= strideTicks) return false;
            if (velocity.horizontalDistance() < .145D) return changedAt - stableSince >= 6 && velocityError < .025D;
            if (Math.abs(lateral) < .045D) return true;

            // With repeated reversals, a constant-velocity forecast that crosses
            // the previous turning point is unlikely to survive the flight.
            double peak = 0D, trough = 0D, last = 0D;
            int turns = 0;
            boolean rising = false;
            double sign = Math.signum(lateral);
            for (int i = 1; i < count; i++) {
                Vec3 old = ago(i);
                double side = sign * ((old.x - position.x) * dx + (old.z - position.z) * dz);
                peak = Math.max(peak, side);
                if (!rising) {
                    last = Math.min(last, side);
                    if (side - last > 0.48D) {
                        rising = true;
                        last = side;
                        turns++;
                    }
                } else {
                    last = Math.max(last, side);
                    if (last - side > 0.48D) {
                        rising = false;
                        last = side;
                        turns++;
                    }
                }
                trough = Math.min(trough, side);
            }
            if (turns < 2 || peak - trough < 1.5D) return true;
            return peak > Math.abs(lateral) * ticks + 0.52D;
        }
    }

    public static List<Aim> solve(Flight flight, Vec3 origin, Vec3 inherited, DoubleFunction<Vec3> target) {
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
