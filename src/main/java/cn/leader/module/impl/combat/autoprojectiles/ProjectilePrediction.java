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
        private int lastReading = -1;

        public void sample(int milliseconds, int tick) {
            if (milliseconds < 0) return;
            // The tab list is cached. React to a new reading immediately, but don't
            // count every frame of the same reading as a new network observation.
            if (milliseconds == lastReading && tick >= sampledAt && tick - sampledAt < 20) return;
            double next = Math.clamp(milliseconds, 0, 2000);
            if (rtt < 0D || tick < sampledAt || rtt == 0D && next > 0D) {
                rtt = next;
                jitter = 0D;
            } else {
                double change = Math.abs(next - lastReading);
                jitter = jitter * 0.65D + Math.min(200D, change) * 0.2D;
                rtt += (next - rtt) * (Math.abs(next - rtt) >= 75D ? 0.85D : 0.5D);
            }
            lastReading = milliseconds;
            sampledAt = tick;
        }

        public double roundTripTicks(double limitMs) { return Math.min(Math.max(0D, rtt), limitMs) / 50D; }
        public double jitterTicks() { return jitter / 50D; }
        public void reset() { rtt = -1D; jitter = 0D; sampledAt = Integer.MIN_VALUE; lastReading = -1; }
    }

    // The server already knows the opponent's reported position. Only our
    // downlink plus uplink separates that snapshot from processing our use.
    public static double leadTicks(double rtt, int sampleAge, boolean legacy) {
        return rtt + sampleAge + (legacy ? 0.65D : 0D);
    }

    public static boolean closingToMelee(Vec3 eye, AABB target, Vec3 relativeStep, double reach) {
        double now = target.distanceToSqr(eye);
        // Project only two input steps. Looking further ahead tends to reject
        // good opening casts every time two players sprint at each other.
        double soon = target.move(relativeStep.scale(2D)).distanceToSqr(eye);
        return soon < now && soon <= reach * reach;
    }

    // Both the cast and the subsequent slot change travel over the same uplink.
    // Reserve a server step for impact and a bounded allowance for jitter.
    public static int swapTicks(double flightTicks, double jitterTicks) {
        return (int) Math.ceil(flightTicks + Math.min(2D, jitterTicks * 0.5D)) + 1;
    }

    // Recover the step after a batch of airborne displacements. Each step is
    // v[n+1] = (v[n] - gravity) * drag, while the packet reports their sum.
    public static double nextVertical(double average, int span, double gravity, double drag) {
        if (span <= 1) return (average - gravity) * drag;
        if (drag == 1D) return average - gravity * (span + 1D) * .5D;
        double power = Math.pow(drag, span);
        double distance = (1D - power) / (1D - drag);
        double terminal = gravity * drag / (1D - drag);
        return (average + terminal) * span * power / distance - terminal;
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
        int acknowledgement = (int) Math.ceil(flightTicks + roundTripTicks + Math.min(3D, jitterTicks));
        return elapsed >= acknowledgement + 3 || elapsed >= acknowledgement && missedFor >= 2;
    }

    private ProjectilePrediction() {}
}
