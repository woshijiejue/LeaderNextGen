package cn.leader.module.impl.combat;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.SlowEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.PacketUtil;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.player.RotationUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class KillAura extends Module {

    private static final long ATTACK_EPSILON = 15L;
    private static final double PREDICT_RANGE = 3.0D;
    private static final double PREDICT_ANGLE = 0.75D;

    private final NumberValue range = new NumberValue("Range", 3.0F, 1.0F, 6.0F, 0.1F);
    private final NumberValue rotationRange = new NumberValue("Rotation Range", 4.5F, 1.0F, 8.0F, 0.1F);
    private final BoolValue throughWalls = new BoolValue("Through Walls", false);
    private final NumberValue wallsRange = new NumberValue("Walls Range", 3.0F, 1.0F, 6.0F, 0.1F,
            this.throughWalls::getValue);
    private final ModeValue sort = new ModeValue("Sort", "Distance", "Distance", "Health", "Hurt Time");
    private final BoolValue playersOnly = new BoolValue("Players Only", true);

    private final ModeValue rotation = new ModeValue("Rotation", "Snap", "Snap", "Smooth");
    private final NumberValue rotationSpeed = new NumberValue("Rotation Speed", 180, 20, 180, 10,
            () -> this.rotation.is("Smooth"));
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", "Silent", "Strict", "None");

    private final NumberValue cpsMin = new NumberValue("CPS Min", 10, 1, 20, 1);
    private final NumberValue cpsMax = new NumberValue("CPS Max", 14, 1, 20, 1);
    private final ModeValue keepSprintMode = new ModeValue("Keep Sprint Mode", "Grim", "Off", "Legit", "Grim");
    private final BoolValue swing = new BoolValue("Swing", true);

    private final ModeValue autoBlock = new ModeValue("Auto Block", "Off", "Off", "Vanilla", "Predict",
            "Pulse", "Guard", "Cycle");
    private final NumberValue blockRange = new NumberValue("Block Range", 4.0F, 0.0F, 6.0F, 0.1F,
            () -> !this.autoBlock.is("Off"));
    private final NumberValue refreshTicks = new NumberValue("Refresh Ticks", 5, 1, 20, 1,
            this::holdsPulse);
    private final BoolValue holdToBlock = new BoolValue("Hold To Block", false,
            () -> this.autoBlock.is("Guard") || this.autoBlock.is("Cycle"));
    private final BoolValue smartUnblock = new BoolValue("Smart Unblock", false,
            () -> this.autoBlock.is("Guard"));
    private final NumberValue unblockTicks = new NumberValue("Unblock Ticks", 3, 1, 10, 1,
            () -> this.autoBlock.is("Guard") && this.smartUnblock.getValue());
    private final BoolValue noBlockAtFirst = new BoolValue("No Block At First", false,
            () -> this.autoBlock.is("Guard") || this.autoBlock.is("Cycle"));
    private final BoolValue ignoreSlowdown = new BoolValue("Ignore Slowdown", false,
            () -> this.autoBlock.is("Cycle"));

    private LivingEntity target;
    private float[] aimRotation;
    private long nextAttackAt;

    private boolean sprintPaused;
    private boolean sprintArmed;
    private int sprintTries;
    private boolean firstHit;
    private LivingEntity lastTarget;

    private boolean blocking;
    private boolean stopPending;
    private int predictHold;
    private int releaseGuard;

    private boolean reusePending;
    private int refreshLeft;
    private int cycleTick;
    private boolean cycleHit;
    private int smartUnblockLeft;
    private boolean damageTaken;
    private LivingEntity blockTarget;

    private final java.util.Map<Integer, Integer> lastSwings = new java.util.HashMap<>();

    private int apsCount;
    private int aps;
    private long apsWindowStart;

    public KillAura() {
        super("KillAura", Category.Combat);
        setDescription("Automatically attacks the closest valid target");
    }

    @Override
    public void onEnable() {
        this.target = null;
        this.aimRotation = null;
        this.nextAttackAt = 0L;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = true;
        this.lastTarget = null;
        this.blocking = false;
        this.stopPending = false;
        this.predictHold = 0;
        this.releaseGuard = 0;
        this.lastSwings.clear();
        resetHoldState();
        this.apsCount = 0;
        this.aps = 0;
        this.apsWindowStart = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        stopAutoBlock();
        this.target = null;
        this.aimRotation = null;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        clearRequest();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            reset();
            return;
        }

        if (mc.player.isDeadOrDying() || mc.gui.screen() != null) {
            reset();
            return;
        }

        this.sprintArmed = this.sprintPaused;
        this.sprintPaused = false;

        if (this.releaseGuard > 0) this.releaseGuard--;

        if (this.autoBlock.is("Predict")) {
            tickPredictBlock();
        }

        tickAps();
        updateSuffix();

        if (this.stopPending) {
            this.stopPending = false;

            if (!shouldAutoBlock()) {
                stopAutoBlock();
                return;
            }
        }

        this.target = selectTarget(effectiveRange());

        if (this.target != this.lastTarget) {
            this.lastTarget = this.target;
            this.firstHit = true;
        }

        if (holdBlockMode()) {
            tickHoldBlock();
        }

        LivingEntity aimTarget = this.target != null ? this.target : selectTarget(rotationRange());

        if (aimTarget == null) {
            this.aimRotation = null;
            this.target = null;
            clearRequest();

            if (!this.autoBlock.is("Predict") && !holdBlockMode()) {
                stopAutoBlock();
            }

            this.cycleHit = false;
            return;
        }

        this.aimRotation = RotationUtil.getRotations(AimUtil.aimPoint(aimTarget));
        instance.getRotationManager().request(this, this.aimRotation, requestSpeed(), correction());

        tryAttack();
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPost()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (this.autoBlock.is("Predict") || holdBlockMode()) return;

        if (this.autoBlock.is("Vanilla") && shouldAutoBlock()) {
            EntityUtil.doItemUseWithoutBlock();
            this.blocking = true;
            return;
        }

        if (this.blocking) {
            this.stopPending = true;
        }
    }

    private boolean tickPredictBlock() {
        if (this.predictHold > 0) {
            if (this.predictHold == 1 && ActionWindow.attackedThisWindow()) {
                return true;
            }

            if (--this.predictHold == 0) {
                stopAutoBlock();
                this.releaseGuard = 1;
            }
            return true;
        }

        if (!this.blocking && shouldPredictBlock()) {
            startPredictBlock();
            this.predictHold = 2;
            return true;
        }

        return false;
    }

    private void startPredictBlock() {
        if (ActionWindow.attackedThisWindow()) return;

        use();
    }

    private boolean shouldPredictBlock() {
        if (scaffoldBusy()) return false;

        boolean fresh = false;

        for (Player player : mc.level.players()) {
            int id = player.getId();
            int swing = player.swinging ? player.swingTime : -1;
            Integer previous = this.lastSwings.put(id, swing);

            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (mc.player.distanceTo(player) > PREDICT_RANGE) continue;
            if (!isLookingAtMe(player)) continue;

            boolean started = previous != null && swing >= 0 && (previous < 0 || swing < previous);
            if (!started) continue;

            fresh = true;
        }

        return fresh;
    }

    private boolean isLookingAtMe(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F).normalize();

        Vec3 end = eye.add(look.scale(PREDICT_RANGE + 0.5D));
        if (mc.player.getBoundingBox().inflate(0.3D).clip(eye, end).isPresent()) return true;

        Vec3 toMe = mc.player.getBoundingBox().getCenter().subtract(eye).normalize();
        return look.dot(toMe) > PREDICT_ANGLE;
    }

    private boolean shouldAutoBlock() {
        if (this.autoBlock.is("Off")) return false;
        if (mc.player == null || mc.level == null) return false;
        if (scaffoldBusy()) return false;

        double maxDistance = this.blockRange.getValue().doubleValue();
        AABB area = mc.player.getBoundingBox().inflate(maxDistance);

        List<LivingEntity> entities = mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player
                        && EntityUtil.isSelected(entity)
                        && (!this.playersOnly.getValue() || entity instanceof Player));

        for (LivingEntity entity : entities) {
            if (mc.player.distanceTo(entity) <= maxDistance) {
                return true;
            }
        }

        return false;
    }

    private void stopAutoBlock() {
        release();
    }

    private boolean release() {
        if (!this.blocking) return false;

        this.blocking = false;

        if (mc.getConnection() == null) return false;

        PacketUtil.sendPacket(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        return true;
    }

    private void use() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        RotationManager rotationManager = instance.getRotationManager();
        float yaw = rotationManager.isActive()
                ? RotationManager.toSentYaw(RotationManager.currentRotations[0])
                : RotationManager.toSentYaw(mc.player.getYRot());
        float pitch = rotationManager.isActive()
                ? RotationManager.currentRotations[1]
                : mc.player.getXRot();

        EntityUtil.interactItem(mc.player, InteractionHand.MAIN_HAND, yaw, pitch);
        this.blocking = true;
    }

    private boolean holdBlockMode() {
        return this.autoBlock.is("Pulse") || this.autoBlock.is("Guard") || this.autoBlock.is("Cycle");
    }

    private boolean holdsPulse() {
        return this.autoBlock.is("Pulse");
    }

    private void tickHoldBlock() {
        if (mc.player == null || mc.level == null) return;

        boolean wanted = mc.player.getMainHandItem().is(ItemTags.SWORDS)
                && shouldAutoBlock()
                && (!this.holdToBlock.getValue() || mc.options.keyUse.isDown());

        if (!wanted) {
            release();
            resetHoldState();
            return;
        }

        if (this.blockTarget != this.target) {
            this.blockTarget = this.target;
            this.damageTaken = false;
        }

        if (mc.player.hurtTime > 0) {
            this.damageTaken = true;
        }

        if (this.noBlockAtFirst.getValue() && !this.damageTaken) {
            release();
            return;
        }

        if (this.autoBlock.is("Guard") && this.smartUnblock.getValue()) {
            Velocity velocity = getModule(Velocity.class);

            if (mc.player.hurtTime > 0 && velocity != null && velocity.isHandlingKnockback()) {
                this.smartUnblockLeft = this.unblockTicks.getValue().intValue();
            }

            if (this.smartUnblockLeft > 0) {
                this.smartUnblockLeft--;
                release();
                return;
            }
        }

        switch (this.autoBlock.getValue()) {
            case "Pulse" -> tickPulse();
            case "Guard" -> tickGuard();
            case "Cycle" -> tickCycle();
        }
    }

    private void tickPulse() {
        if (this.reusePending) {
            this.reusePending = false;
            use();
            return;
        }

        if (!this.blocking) {
            this.refreshLeft = refreshInterval();
            use();
            return;
        }

        if (--this.refreshLeft <= 0) {
            this.refreshLeft = refreshInterval();

            if (release()) {
                this.reusePending = true;
            }
        }
    }

    private void tickGuard() {
        if (!this.blocking) {
            use();
        }
    }

    private void tickCycle() {
        this.cycleTick++;

        if (this.cycleTick > 3) {
            this.cycleTick = 1;
        }

        if (this.cycleTick == 3) {
            this.cycleHit = true;
            release();
            return;
        }

        this.cycleHit = false;

        if (!this.blocking) {
            use();
        }
    }

    private void tickHoldAttack() {
        boolean cycle = this.autoBlock.is("Cycle");

        if (!attackReady(true, cycle)) return;
        if (cycle && !this.cycleHit) return;

        this.cycleHit = false;

        if (this.blocking) {
            release();
        }

        hit();
        use();
    }

    private void resetHoldState() {
        this.reusePending = false;
        this.refreshLeft = refreshInterval();
        this.cycleTick = 0;
        this.cycleHit = false;
        this.smartUnblockLeft = 0;
        this.damageTaken = false;
        this.blockTarget = null;
    }

    private int refreshInterval() {
        return Math.max(1, this.refreshTicks.getValue().intValue());
    }

    @EventTarget
    public void onSlow(SlowEvent event) {
        if (!this.autoBlock.is("Cycle") || !this.ignoreSlowdown.getValue()) return;
        if (!this.blocking) return;
        if (!mc.player.getMainHandItem().is(ItemTags.SWORDS)) return;

        event.setCancelled(true);
    }

    private boolean scaffoldBusy() {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && scaffold.isEnabled();
    }

    private boolean attackReady(boolean holdMode, boolean ignoreInterval) {
        if (mc.player == null || this.target == null) return false;

        if (!ignoreInterval && System.currentTimeMillis() + ATTACK_EPSILON < this.nextAttackAt) return false;

        if (!holdMode) {
            if (mc.player.isUsingItem() && !this.blocking) return false;
            if (mc.player.getAttackStrengthScale(0.5F) < 1.0F) return false;
        }

        return inRange(this.target);
    }

    private void tryAttack() {
        if (this.autoBlock.is("Predict") && (this.predictHold > 0 || this.blocking || this.releaseGuard > 0)) return;

        if (holdBlockMode()) {
            tickHoldAttack();
            return;
        }

        if (!attackReady(false, false)) return;

        if (!this.firstHit && this.keepSprintMode.is("Legit") && this.target.hurtTime > 2) return;

        if (!this.firstHit && pauseSprint()) return;

        if (!ActionWindow.tryUse()) return;

        hit();
    }

    private void hit() {
        if (mc.gameMode != null) {
            mc.gameMode.attack(mc.player, this.target);
        }

        if (this.swing.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }

        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = false;
        this.nextAttackAt = System.currentTimeMillis() + clickInterval();
        this.apsCount++;
    }

    private boolean pauseSprint() {
        if (!this.keepSprintMode.is("Grim") || mc.player == null) return false;
        if (!mc.player.isSprinting()) return false;

        if (this.sprintArmed && ++this.sprintTries > 3) {
            this.sprintTries = 0;
            return false;
        }

        this.sprintPaused = true;
        this.sprintArmed = false;
        mc.player.setSprinting(false);
        return true;
    }

    @EventTarget
    public void onMoveInput(MoveInputEvent event) {
        if (this.sprintPaused && this.keepSprintMode.is("Grim")) {
            event.setSprint(false);
        }
    }

    private long clickInterval() {
        float min = Math.min(this.cpsMin.getValue(), this.cpsMax.getValue());
        float max = Math.max(this.cpsMin.getValue(), this.cpsMax.getValue());
        float cps = min + ThreadLocalRandom.current().nextFloat() * (max - min);

        return (long) (1000.0F / Math.max(1.0F, cps));
    }

    private LivingEntity selectTarget(double reach) {
        AABB area = mc.player.getBoundingBox().inflate(reach + 1.0D);

        List<LivingEntity> candidates = new ArrayList<>(mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player
                        && EntityUtil.isSelected(entity)
                        && (!this.playersOnly.getValue() || entity instanceof Player)
                        && mc.player.distanceTo(entity) <= reach));

        candidates.removeIf(entity -> !visible(entity));
        if (candidates.isEmpty()) return null;

        candidates.sort(comparator());
        return candidates.get(0);
    }

    private Comparator<LivingEntity> comparator() {
        return switch (this.sort.getValue()) {
            case "Health" -> Comparator.comparingDouble(LivingEntity::getHealth);
            case "Hurt Time" -> Comparator.comparingInt((LivingEntity entity) -> -entity.hurtTime);
            default -> Comparator.comparingDouble(entity -> mc.player.distanceToSqr(entity));
        };
    }

    private boolean inRange(LivingEntity entity) {
        return mc.player.distanceTo(entity) <= effectiveRange() && visible(entity);
    }

    private double effectiveRange() {
        return this.throughWalls.getValue()
                ? this.wallsRange.getValue().doubleValue()
                : this.range.getValue().doubleValue();
    }

    private double rotationRange() {
        return Math.max(effectiveRange(), this.rotationRange.getValue().doubleValue());
    }

    private boolean visible(LivingEntity entity) {
        if (this.throughWalls.getValue()) return true;

        Vec3 eye = mc.player != null ? mc.player.getEyePosition() : null;
        Vec3 point = AimUtil.aimPoint(entity);

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.MISS;
    }

    private float requestSpeed() {
        return this.rotation.is("Smooth") ? this.rotationSpeed.getValue() : 180.0F;
    }

    private MovementCorrection correction() {
        return switch (this.moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

    private void tickAps() {
        long now = System.currentTimeMillis();
        if (now - this.apsWindowStart >= 1000L) {
            this.aps = this.apsCount;
            this.apsCount = 0;
            this.apsWindowStart = now;
        }
    }

    private void updateSuffix() {
        StringBuilder suffix = new StringBuilder();

        if (!this.autoBlock.is("Off")) {
            suffix.append(this.autoBlock.getValue());
            if (this.blocking) {
                suffix.append(" · Block");
            }
        }

        if (this.aps > 0) {
            if (suffix.length() > 0) suffix.append(" · ");
            suffix.append(this.aps).append(" APS");
        }

        setSuffix(suffix.toString());
    }

    private void reset() {
        stopAutoBlock();
        this.target = null;
        this.aimRotation = null;
        clearRequest();
    }

    private void clearRequest() {
        if (instance != null && instance.getRotationManager() != null) {
            instance.getRotationManager().clearRequest(this);
        }
    }

    public LivingEntity getTarget() {
        return this.target;
    }

    public float[] getAimRotation() {
        return this.aimRotation;
    }

    public long getNextAttackAt() {
        return this.nextAttackAt;
    }
}
