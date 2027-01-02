package cn.leader.module.impl.combat.velocity;

import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/** A short, one-shot wait for a predicted floor collision during descent. */
public final class GroundContact {
    private static final int MAX_STEPS = 3;
    public record Plan(int id, int steps, long time) {}

    private volatile Plan active;
    private int remaining;
    private long started;

    static int predict(Vec3 velocity, double gravity, double modifier, Predicate<Vec3> blocked) {
        return predict(velocity, gravity, modifier, false, blocked);
    }

    public static int predict(Vec3 velocity, double gravity, double modifier, boolean combo, Predicate<Vec3> blocked) {
        if (velocity.y >= 0D || gravity <= 0D || velocity.y < -0.9D) return 0;
        Vec3 offset = Vec3.ZERO;
        double horizontal = Math.clamp(1D - 0.09D * modifier, 0D, 1D);
        double vertical = Math.clamp(1D - 0.02D * modifier, 0D, 1D);
        int limit = combo ? MAX_STEPS : 2;
        for (int step = 1; step <= limit; step++) {
            Vec3 above = offset.add(velocity.x, 0D, velocity.z);
            if (blocked.test(above)) return 0;
            offset = above.add(0D, velocity.y, 0D);
            if (blocked.test(offset)) return step;
            velocity = velocity.add(0D, -gravity, 0D).multiply(horizontal, vertical, horizontal);
        }
        return 0;
    }

    public boolean active() { return active != null; }

    public boolean matches(int id) { return active != null && active.id() == id; }

    // Called after due() spends a movement step, under the packet hold lock.
    public boolean lastStep(int id) {
        return matches(id) && remaining == 0;
    }

    public boolean begin(Plan plan, Vec3 impulse, long now) {
        if (active() || plan.steps() < 1 || plan.steps() > MAX_STEPS || now - plan.time() > 100_000_000L
                || impulse.y <= 0D || impulse.horizontalDistanceSqr() < 0.085D * 0.085D) return false;
        remaining = plan.steps();
        started = now;
        active = plan;
        return true;
    }

    public void interrupt() { remaining = -1; }

    public boolean due(boolean grounded, boolean valid, long now) {
        if (!active()) return false;
        if (grounded || !valid || remaining <= 0 || now - started >= 150_000_000L) {
            interrupt();
            return true;
        }
        remaining--;
        return false;
    }

    public void reset() { active = null; }
}
