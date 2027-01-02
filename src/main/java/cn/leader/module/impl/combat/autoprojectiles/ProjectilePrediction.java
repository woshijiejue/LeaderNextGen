package cn.leader.module.impl.combat.autoprojectiles;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded forecasts; collision resolution is supplied by the actual level. */
public final class ProjectilePrediction {
    static final int HORIZON = 64;

    @FunctionalInterface
    public interface Collision {
        Vec3 move(AABB box, Vec3 requested);
    }

    public static final class Latency {
        private double rtt = -1D;
        private double jitter;
        private int sampledAt = Integer.MIN_VALUE;

        public void sample(int milliseconds, int tick) {
            if (milliseconds < 0 || sampledAt != Integer.MIN_VALUE && tick >= sampledAt && tick - sampledAt < 20) return;
            double next = Math.clamp(milliseconds, 0, 2000);
            if (rtt < 0D || tick < sampledAt) {
                rtt = next;
                jitter = 0D;
            } else {
                jitter = jitter * 0.75D + Math.abs(next - rtt) * 0.25D;
                // Follow congestion quickly, and avoid oscillating aim as it clears.
                rtt += (next - rtt) * (next > rtt ? 0.75D : 0.25D);
            }
            sampledAt = tick;
        }

        public double roundTripTicks(double limitMs) { return Math.min(Math.max(0D, rtt), limitMs) / 50D; }
        public double jitterTicks() { return jitter / 50D; }
        public void reset() { rtt = -1D; jitter = 0D; sampledAt = Integer.MIN_VALUE; }
    }

    public static Vec3[] offsets(AABB initial, Vec3 observed, boolean grounded, double gravity,
                          double verticalDrag, double stepHeight, Collision collision) {
        Vec3[] result = new Vec3[HORIZON + 1];
        result[0] = Vec3.ZERO;
        AABB box = initial;
        Vec3 velocity = observed;
        for (int tick = 1; tick < result.length; tick++) {
            // A tiny downward probe distinguishes standing from walking off an edge.
            Vec3 requested = new Vec3(velocity.x, grounded ? -1.0E-4D : velocity.y, velocity.z);
            Vec3 movement = collision.move(box, requested);
            boolean blockedX = Math.abs(movement.x - requested.x) > 1.0E-7D;
            boolean blockedZ = Math.abs(movement.z - requested.z) > 1.0E-7D;
            boolean floor = requested.y < 0D && Math.abs(movement.y - requested.y) > 1.0E-7D;
            if (stepHeight > 0D && (grounded || floor) && (blockedX || blockedZ)) {
                Vec3 up = collision.move(box, new Vec3(0D, stepHeight, 0D));
                Vec3 across = collision.move(box.move(up), new Vec3(requested.x, 0D, requested.z));
                Vec3 down = collision.move(box.move(up).move(across), new Vec3(0D, -up.y - 1.0E-4D, 0D));
                Vec3 stepped = up.add(across).add(down);
                if (across.horizontalDistanceSqr() > movement.horizontalDistanceSqr() + 1.0E-8D) {
                    movement = stepped;
                    floor = down.y > -up.y - 1.0E-4D + 1.0E-7D;
                    blockedX = Math.abs(across.x - requested.x) > 1.0E-7D;
                    blockedZ = Math.abs(across.z - requested.z) > 1.0E-7D;
                }
            }
            box = box.move(movement);
            result[tick] = result[tick - 1].add(movement);
            boolean ceiling = requested.y > 0D && movement.y < requested.y - 1.0E-7D;
            grounded = floor;
            double nextY = grounded ? 0D : ((ceiling ? 0D : velocity.y) - gravity) * verticalDrag;
            // Preserve ordinary sustained input, but do not project knockback at full speed forever.
            double horizontal = velocity.horizontalDistance();
            double retained = horizontal > 0.36D ? (0.30D + (horizontal - 0.30D) * (grounded ? 0.6D : 0.91D)) / horizontal : 1D;
            velocity = new Vec3(blockedX ? 0D : velocity.x * retained, nextY, blockedZ ? 0D : velocity.z * retained);
            if (grounded && velocity.horizontalDistanceSqr() < 1.0E-10D) {
                java.util.Arrays.fill(result, tick + 1, result.length, result[tick]);
                break;
            }
        }
        return result;
    }

    public static Vec3 at(Vec3[] offsets, double ticks) {
        double time = Math.clamp(ticks, 0D, offsets.length - 1D);
        int whole = (int) time;
        return whole == offsets.length - 1 ? offsets[whole] : offsets[whole].lerp(offsets[whole + 1], time - whole);
    }

    public static boolean reelReady(int elapsed, double flightTicks, double roundTripTicks, double jitterTicks,
                             int missedFor, boolean confirmed, boolean invalid, boolean expired) {
        if (confirmed || invalid || expired) return true;
        // Await the server's impact metadata. Local hook simulation can run ahead of it.
        int acknowledgement = (int) Math.ceil(flightTicks + roundTripTicks + Math.min(4D, jitterTicks) + 2D);
        return elapsed >= acknowledgement && missedFor >= 2;
    }

    private ProjectilePrediction() {}
}
