package cn.leader.module.impl.combat.velocity;

import cn.leader.util.player.MovementUtil;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class KnockbackInput {
    private static final float DIAGONAL = (float) (1.0D / Math.sqrt(2.0D));
    private static final double SPRINT_JUMP_BOOST = 0.20D;
    private static final double MIN_IMPROVEMENT = 1.0E-5D;
    private static final Vec2[] KEYBOARD_INPUTS = {
            Vec2.ZERO,
            new Vec2(0F, 1F), new Vec2(0F, -1F), new Vec2(1F, 0F), new Vec2(-1F, 0F),
            new Vec2(DIAGONAL, DIAGONAL), new Vec2(-DIAGONAL, DIAGONAL),
            new Vec2(DIAGONAL, -DIAGONAL), new Vec2(-DIAGONAL, -DIAGONAL)
    };

    public static boolean sprintReady(boolean sprinting, boolean sprintKey, float forward, boolean allowed) {
        return allowed && (sprinting || sprintKey && forward > 0F);
    }

    public static Choice choose(Vec3 motion, Vec2 current, float yaw, float walkAcceleration,
                         float sprintAcceleration, boolean counterMove, boolean canSprintJump) {
        Vec3 jumpBoost = Vec3.directionFromRotation(0F, yaw).scale(SPRINT_JUMP_BOOST);
        // Avoid extending airtime for a small push or a push perpendicular to the jump.
        boolean tryJump = canSprintJump && horizontalDot(motion, jumpBoost) < -0.03D;
        Choice best = new Choice(current, false);
        double bestSpeedSquared = Double.POSITIVE_INFINITY;

        // Evaluate the player's current input first so an equal result keeps their keys.
        int alternatives = counterMove ? KEYBOARD_INPUTS.length : 0;
        for (int i = -1; i < alternatives; i++) {
            Vec2 input = i < 0 ? current : KEYBOARD_INPUTS[i];
            float acceleration = input.y > 0F ? sprintAcceleration : walkAcceleration;
            Vec3 afterInput = motion.add(MovementUtil.movementInputToVelocity(
                    new Vec3(input.x, 0D, input.y), acceleration, yaw));
            double speedSquared = afterInput.horizontalDistanceSqr();
            boolean jump = false;
            if (tryJump && input.y > 0F) {
                double withJump = afterInput.add(jumpBoost).horizontalDistanceSqr();
                if (withJump + MIN_IMPROVEMENT < speedSquared) {
                    speedSquared = withJump;
                    jump = true;
                }
            }

            if (speedSquared + MIN_IMPROVEMENT < bestSpeedSquared) {
                bestSpeedSquared = speedSquared;
                best = new Choice(input, jump);
            }
        }
        return best;
    }

    public static double horizontalDot(Vec3 a, Vec3 b) {
        return a.x * b.x + a.z * b.z;
    }

    public record Choice(Vec2 movement, boolean jump) {}

    private KnockbackInput() {}
}
