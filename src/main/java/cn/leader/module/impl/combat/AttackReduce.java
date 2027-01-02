package cn.leader.module.impl.combat;

import static cn.leader.module.impl.combat.AmunixVelocity.trace;
import static cn.leader.module.impl.combat.AmunixVelocity.skipped;

import cn.injection.accessor.AmunixPlayerAccessor;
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
final class AmunixAttackReduce implements IMinecraft {
    private int age = -1;
    private int attackCount;
    private boolean attempted;
    private boolean evaluated;
    private boolean triggered;
    private ServerboundAttackPacket pending;
    private boolean accepted;

    static int window(LocalPlayer player, Vec3 motion, boolean positiveYOnly) {
        double strength = Math.hypot(motion.x, motion.z);
        String reason = !Double.isFinite(strength) || !Double.isFinite(motion.y) ? "速度非有限值"
                : positiveYOnly && motion.y <= 0D ? "Y ≤ 0" : strength < 0.1D ? "水平 < 0.1"
                : player.onClimbable() ? "攀爬中" : player.isInLiquid() ? "处于流体" : null;
        if (reason != null) {
            skipped("Delay / AttackReduce 未触发 · " + reason);
            return 0;
        }
        // The donor's coefficients operate on 1/8000 velocity units. 26.2 supplies a Vec3.
        return (int) Math.clamp(Math.round(0.000408163D * (strength * 8000D) + 0.7142857D), 1L, 5L);
    }

    static boolean sprinting(LocalPlayer player) {
        return player.isSprinting() || ((AmunixPlayerAccessor) player).amunix$wasSprinting();
    }

    void observe(int ticks) {
        attackCount = ticks;
    }

    void arm() {
        age = 0;
        evaluated = triggered = false;
        trace("AttackReduce 开窗 · " + attackCount + "t");
    }

    boolean active() {
        return age >= 0;
    }

    void tick(boolean enabled) {
        attempted = false;
        if (active() && (!enabled || ++age >= attackCount)) {
            trace("AttackReduce 结束 · " + (!enabled ? "已关闭" : evaluated ? "窗口到期"
                    : mc.gui.screen() != null ? "界面打开，未执行点击" : "未进入点击判定就到期"), !enabled || !triggered);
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
            skipped("AttackReduce 跳过 · " + (mc.gameMode == null ? "没有游戏模式" : "当前及上次上报均未疾跑"));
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
            skipped("AttackReduce 失败 · " + (!accepted ? "攻击包被取消或暂存" : "连接或玩家已更换"));
            return;
        }
        player.swing(InteractionHand.MAIN_HAND);
        player.setDeltaMovement(player.getDeltaMovement().multiply(0.6D, 1D, 0.6D));
        player.setSprinting(false);
        triggered = true;
        trace("AttackReduce 触发 · 目标 #" + target.getId() + " · 攻击包通过本地过滤，水平 ×0.6，停冲");
    }

    private Player miss(String reason) {
        skipped("AttackReduce 跳过 · " + reason);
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
        if (limit <= 0D) return miss("视点被方块遮挡");
        // A nearer non-player also occludes the ray. Never substitute an Aura target.
        var hit = ProjectileUtil.getEntityHitResult(player, eye, end, player.getBoundingBox().expandTowards(ray).inflate(1D),
                entity -> entity != player && !entity.isSpectator() && entity.isPickable(), limit);
        if (hit == null) return miss((rotating ? "模块转向" : "本人视角") +
                (block.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? " · 方块前无目标" : " · 3 格射线落空"));
        if (!(hit.getEntity() instanceof Player other)) return miss("命中非玩家 " + hit.getEntity().getType());
        if (!other.isAlive() || other.isRemoved()) return miss("目标死亡或已移除");
        if (!mc.level.players().contains(other)) return miss("目标不在世界玩家列表");
        return other;
    }
}
