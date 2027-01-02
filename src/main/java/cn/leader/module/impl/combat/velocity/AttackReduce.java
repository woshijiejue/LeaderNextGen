package cn.leader.module.impl.combat.velocity;

import static cn.leader.module.impl.combat.velocity.Velocity.trace;
import static cn.leader.module.impl.combat.velocity.Velocity.skipped;

import cn.injection.accessor.LeaderPlayerAccessor;
import cn.leader.manager.RotationManager;
import cn.leader.util.IMinecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** One direct attack attempt per client tick. Misses consume time, not an attack credit. */
final class AttackReduce implements IMinecraft {
    private int age = -1;
    private int attackCount;
    private boolean attempted;
    private boolean evaluated;
    private boolean triggered;
    private ServerboundAttackPacket pending;
    private boolean accepted;

    static int window(LocalPlayer player, Vec3 motion, boolean positiveYOnly) {
        double strength = Math.hypot(motion.x, motion.z);
        String reason = !Double.isFinite(strength) || !Double.isFinite(motion.y) ? "non-finite velocity"
                : positiveYOnly && motion.y <= 0D ? "Y ≤ 0" : strength < 0.1D ? "horizontal speed < 0.1"
                : player.onClimbable() ? "climbing" : player.isInLiquid() ? "in liquid" : null;
        if (reason != null) {
            skipped("Delay / AttackReduce not triggered · " + reason);
            return 0;
        }
        // The donor's coefficients operate on 1/8000 velocity units. 26.2 supplies a Vec3.
        return (int) Math.clamp(Math.round(0.000408163D * (strength * 8000D) + 0.7142857D), 1L, 5L);
    }

    static boolean sprinting(LocalPlayer player) {
        return player.isSprinting() || ((LeaderPlayerAccessor) player).leader$wasSprinting();
    }

    void observe(int ticks) {
        attackCount = ticks;
    }

    void arm() {
        age = 0;
        evaluated = triggered = false;
        trace("AttackReduce window opened · " + attackCount + "t");
    }

    boolean active() {
        return age >= 0;
    }

    void tick(boolean enabled) {
        attempted = false;
        if (active() && (!enabled || ++age >= attackCount)) {
            trace("AttackReduce ended · " + (!enabled ? "disabled" : evaluated ? "window expired"
                    : mc.gui.screen() != null ? "screen open, click skipped" : "window expired before the click check"), !enabled || !triggered);
            age = -1;
        }
    }

    void reset() {
        age = -1;
        attackCount = 0;
        attempted = accepted = false;
        pending = null;
    }

    void sent(Packet<?> packet) {
        if (packet == pending) accepted = true;
    }

    void click(LocalPlayer player) {
        if (!active() || attempted) return;
        evaluated = true;
        if (mc.gameMode == null || !sprinting(player)) {
            skipped("AttackReduce skipped · " + (mc.gameMode == null ? "game mode unavailable" : "not sprinting now or in the last report"));
            return;
        }
        Player target = raycast(player);
        if (target == null) return;

        attempted = true;
        accepted = false;
        pending = new ServerboundAttackPacket(target.getId());
        try {
            player.connection.send(pending);
        } finally {
            pending = null;
        }
        // A cancelled or buffered request must never produce a local reduction.
        if (!accepted || player != mc.player || !player.connection.isAcceptingMessages()) {
            skipped("AttackReduce failed · " + (!accepted ? "attack packet cancelled or buffered" : "connection or player changed"));
            return;
        }
        player.swing(InteractionHand.MAIN_HAND);
        player.setDeltaMovement(player.getDeltaMovement().multiply(0.6D, 1D, 0.6D));
        player.setSprinting(false);
        triggered = true;
        trace("AttackReduce triggered · target #" + target.getId() + " · attack packet passed local checks, horizontal speed ×0.6, sprint stopped");
    }

    private Player miss(String reason) {
        skipped("AttackReduce skipped · " + reason);
        return null;
    }

    private Player raycast(LocalPlayer player) {
        boolean rotating = instance.getRotationManager().isActive();
        float yaw = rotating ? RotationManager.currentRotations[0] : player.getYRot();
        float pitch = rotating ? RotationManager.currentRotations[1] : player.getXRot();
        Vec3 eye = player.getEyePosition();
        Vec3 ray = Vec3.directionFromRotation(pitch, yaw).scale(3D);
        Vec3 end = eye.add(ray);
        var block = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double limit = Math.min(9D, eye.distanceToSqr(block.getLocation()));
        if (limit <= 0D) return miss("a block obstructs the view");
        // A nearer non-player also occludes the ray. Never substitute an Aura target.
        var hit = ProjectileUtil.getEntityHitResult(player, eye, end, player.getBoundingBox().expandTowards(ray).inflate(1D),
                entity -> entity != player && !entity.isSpectator() && entity.isPickable(), limit);
        if (hit == null) return miss((rotating ? "module rotation" : "player view") +
                (block.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? " · no target before the block" : " · 3-block ray missed"));
        if (!(hit.getEntity() instanceof Player other)) return miss("hit a non-player entity of type " + hit.getEntity().getType());
        if (!other.isAlive() || other.isRemoved()) return miss("target dead or removed");
        if (!mc.level.players().contains(other)) return miss("target missing from the world's player list");
        return other;
    }
}
