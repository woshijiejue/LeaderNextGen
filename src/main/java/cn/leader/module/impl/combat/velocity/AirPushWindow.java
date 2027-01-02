package cn.leader.module.impl.combat.velocity;

import cn.leader.util.player.MovementUtil;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/** One local impact. A release may defer a send, but cannot increase the send budget. */
public final class AirPushWindow {
    private Vec3 origin;
    private Vec3 direction;
    private double strength;
    private int start;
    private int remaining;
    private int deadline;
    private int reverseTicks;
    private int lastSent;

    public void start(int tick, Vec3 motion, Vec3 position, boolean send, int duration) {
        clear();
        double speed = motion.horizontalDistance();
        if (!Double.isFinite(speed) || speed < 1E-6 || !Double.isFinite(motion.y)) return;
        start = tick;
        origin = position;
        direction = new Vec3(motion.x / speed, 0, motion.z / speed);
        strength = speed;
        reverseTicks = Math.clamp(duration, 0, 20);
        lastSent = tick - 1;
        if (send && motion.y > 0 && speed >= 0.1D) {
            remaining = Math.clamp(Math.round(0.000408163D * 8000D * speed + 0.7142857D), 1, 5);
            deadline = tick + remaining; // One spare tick for a release or a sprint restart.
        }
    }

    public static boolean eligible(double distanceToBox) {
        return Double.isFinite(distanceToBox) && distanceToBox >= 11D;
    }

    public boolean available(int tick) {
        return remaining > 0 && tick >= start && tick <= deadline && tick != lastSent;
    }

    public boolean active(int tick) {
        return tick >= start && ((remaining > 0 && tick <= deadline)
                || (reverseTicks > 0 && tick - start <= reverseTicks));
    }

    public void sent(int tick) {
        if (!available(tick)) return;
        lastSent = tick;
        remaining--;
    }

    // Input is sampled after LocalPlayer increments tickCount. Stop permanently
    // at the requested signed speed, or upon recovering the original position.
    public Vec2 reverse(int tick, Vec3 position, Vec3 motion, float yaw, float percent, boolean minimize) {
        if (direction == null || reverseTicks == 0 || tick <= start) return null;
        double speed = KnockbackInput.horizontalDot(motion, direction);
        double target = strength * Math.clamp(percent, -100F, 0F) / 100D;
        double offset = KnockbackInput.horizontalDot(position.subtract(origin), direction);
        if (tick - start > reverseTicks || !Float.isFinite(yaw) || !Double.isFinite(speed)
                || !Double.isFinite(target) || !Double.isFinite(offset) || speed <= target
                || (minimize && speed <= 0D && offset + speed <= 0D)) {
            reverseTicks = 0;
            return null;
        }
        float reverseYaw = (float) Math.toDegrees(Math.atan2(direction.z, direction.x)) + 90F;
        return MovementUtil.correctedInput(1F, 0F, reverseYaw - yaw);
    }

    public void clear() {
        direction = origin = null;
        remaining = reverseTicks = 0;
    }
}
