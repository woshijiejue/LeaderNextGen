package cn.leader.module.impl.combat;

import cn.leader.Client;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.IncomingPacketGate;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class Velocity extends Module implements IncomingPacketGate.Interceptor {
    private static final int INPUT_RECOVERY_TICKS = 3;
    private static final double MIN_INPUT_KNOCKBACK = 0.085D;
    private static final double MIN_REMAINING_KNOCKBACK = 0.055D;

    private final ModeValue mode = new ModeValue("Mode", "Jump Reset", "Modify", "Jump Reset", "Hypixel", "Delay");

    private final NumberValue horizontal = new NumberValue("Horizontal", 0, 0, 100, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue vertical = new NumberValue("Vertical", 0, 0, 100, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue delayApply = new NumberValue("Delay", 0, 0, 20, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue chance = new NumberValue("Chance", 100, 0, 100, 1,
            () -> this.mode.is("Modify"));

    private final NumberValue pauseOnFlag = new NumberValue("Pause On Flag", 0, 0, 20, 1);
    private final BoolValue onlySprinting = new BoolValue("Only Sprinting", true,
            () -> this.mode.is("Jump Reset"));
    private final BoolValue counterMove = new BoolValue("Counter Move", true,
            () -> this.mode.is("Jump Reset"));

    private final BoolValue delay = new BoolValue("Delay", true, () -> this.mode.is("Hypixel"));
    private final BoolValue airPush = new BoolValue("Air Push", false,
            () -> this.mode.is("Hypixel"));
    private final NumberValue delayTicks = new NumberValue("DelayTicks", 3, 0, 20, 1,
            () -> this.mode.is("Hypixel") && delay.getValue());
    private final BoolValue pushForward = new BoolValue("Push Forward", false,
            () -> this.mode.is("Hypixel"));
    private final NumberValue pushTicks = new NumberValue("Push Ticks", 3, 1, 5, 1,
            () -> this.mode.is("Hypixel") && pushForward.getValue());
    private final BoolValue extraAttack = new BoolValue("Extra Attack", false,
            () -> this.mode.is("Hypixel"));
    private final NumberValue attackCounts = new NumberValue("Attack Counts", 1, 1, 5, 1,
            () -> this.mode.is("Hypixel") && extraAttack.getValue());

    private final NumberValue delayModeTicks = new NumberValue("Delay Ticks", 3, 1, 5, 1,
            () -> this.mode.is("Delay"));
    private final BoolValue delayModeJump = new BoolValue("Jump Reset", false,
            () -> this.mode.is("Delay"));
    private final BoolValue releaseOnGround = new BoolValue("Release On Ground", true,
            () -> this.mode.is("Delay") || this.mode.is("Hypixel"));

    private final ArrayDeque<Packet<ClientGamePacketListener>> heldPackets = new ArrayDeque<>();
    private final Object holdLock = new Object();

    private volatile Vec3 pendingVelocity;
    private volatile int pendingTicks;
    private volatile int pause;
    private volatile long localDamageAt;
    private volatile boolean environmentalDamage;

    private boolean holding;
    private long holdUntil;
    private long lagTime;
    private float knockbackYaw;
    private volatile int attackQueue;
    private int extraAttackDeadline;
    private volatile boolean extraAttackThisTick;
    private int airPushTicks;
    private boolean wasSprinting;
    private boolean sprintAtUpdate;
    private int sprintQueue;
    private boolean jumpPending;
    private int hypixelJumpUntil = -1;
    private boolean replaying;
    private InputKnockback inputKnockback;

    private record InputKnockback(LocalPlayer player, int tick, Vec3 direction, int steps, boolean jumped) {}

    public Velocity() {
        super("Velocity", Category.Combat);
        setDescription("Reduces knockback");
    }

    @Override
    public void onEnable() {
        clearHold();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.pause = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        this.jumpPending = false;
        this.hypixelJumpUntil = -1;
        this.inputKnockback = null;
        this.replaying = false;
        IncomingPacketGate.add(this);
    }

    @Override
    public void onDisable() {
        IncomingPacketGate.remove(this);
        releaseHeld();
        clearExtraAttacks();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        this.jumpPending = false;
        this.hypixelJumpUntil = -1;
        this.inputKnockback = null;
        this.replaying = false;
        resetAirPush();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        LocalPlayer player = mc.player;
        if (player == null || this.replaying || event.getType() != PacketEvent.Type.Received
                || event.isCancelled() || !this.mode.is("Jump Reset")) return;

        Packet<?> packet = event.getPacket();
        if (isPositionReset(packet) || isSessionReset(packet)) {
            this.inputKnockback = null;
            return;
        }
        if (!(packet instanceof ClientboundSetEntityMotionPacket motion) || motion.id() != player.getId()) return;

        Vec3 movement = motion.movement();
        double speed = Math.hypot(movement.x, movement.z);
        if (this.pause > 0 || speed < MIN_INPUT_KNOCKBACK
                || (this.onlySprinting.getValue() && !player.isSprinting() && !this.sprintAtUpdate)) {
            this.inputKnockback = null;
            return;
        }
        Vec3 direction = new Vec3(movement.x / speed, 0D, movement.z / speed);
        this.inputKnockback = new InputKnockback(player, player.tickCount, direction, 0, false);
    }

    @Override
    public boolean shouldHold(Packet<?> packet) {
        if (mc.player == null || mc.player.isDeadOrDying()) return false;

        if (packet instanceof ClientboundDamageEventPacket damage
                && damage.entityId() == mc.player.getId()) {
            this.localDamageAt = System.currentTimeMillis();
            this.environmentalDamage = isEnvironmentalDamage(damage);
        }

        if (packet instanceof ClientboundPlayerPositionPacket) {
            this.pause = this.pauseOnFlag.getValue().intValue();
            this.lagTime = System.currentTimeMillis();
        }
        if (this.pause > 0) return false;

        if (this.mode.is("Delay")) return holdDelay(packet);
        if (this.mode.is("Hypixel")) return holdBuffer(packet);
        if (this.mode.is("Modify")) return dropModified(packet);
        return false;
    }

    private boolean holdDelay(Packet<?> packet) {
        synchronized (this.holdLock) {
            if (isSessionReset(packet)) {
                clearHold();
                return false;
            }

            if (this.holding) {
                if (isPositionReset(packet) && this.pauseOnFlag.getValue().intValue() > 0) {
                    releaseNextTick();
                } else if (isKnockback(packet)) {
                    startHold(this.delayModeTicks.getValue().intValue());
                }
                return hold(packet);
            }

            if (isKnockback(packet)) {
                startHold(this.delayModeTicks.getValue().intValue());
                return hold(packet);
            }
            return false;
        }
    }

    private boolean holdBuffer(Packet<?> packet) {
        synchronized (this.holdLock) {
            if (isSessionReset(packet)) {
                clearHold();
                return false;
            }

            if (packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundExplodePacket) {
                this.lagTime = System.currentTimeMillis();
            }

            if (this.holding) {
                if (isPositionReset(packet) && this.pauseOnFlag.getValue().intValue() > 0) {
                    releaseNextTick();
                }
                return hold(packet);
            }

            if (isKnockback(packet)) {
                if (packet instanceof ClientboundSetEntityMotionPacket motion) {
                    Vec3 movement = motion.movement();
                    this.knockbackYaw = Mth.wrapDegrees(
                            (float) Math.toDegrees(Math.atan2(movement.z, movement.x)) + 90.0F);
                }
                startHold(this.delay.getValue() ? this.delayTicks.getValue().intValue() : 0);
                return hold(packet);
            }
            return false;
        }
    }

    private boolean dropModified(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityMotionPacket motion)) return false;
        if (!isKnockback(motion)) return false;
        if (!rollChance()) return false;

        Vec3 movement = motion.movement();
        this.pendingVelocity = new Vec3(
                movement.x * percent(this.horizontal),
                movement.y * percent(this.vertical),
                movement.z * percent(this.horizontal));
        this.pendingTicks = Math.max(1, this.delayApply.getValue().intValue());
        return true;
    }

    @SuppressWarnings("unchecked")
    private boolean hold(Packet<?> packet) {
        this.heldPackets.add((Packet<ClientGamePacketListener>) packet);
        if (this.heldPackets.size() > 256) {
            releaseNextTick();
        }
        return true;
    }

    private void startHold(int ticks) {
        long deadline = System.currentTimeMillis() + Math.max(0, ticks) * 50L;
        this.holding = true;
        if (deadline > this.holdUntil) {
            this.holdUntil = deadline;
        }
    }

    private void releaseNextTick() {
        this.holdUntil = System.currentTimeMillis();
    }

    @EventTarget
    @EventPriority(20)
    public void onUpdate(UpdateEvent event) {
        beginExtraAttackTick();
        if (!this.mode.is("Hypixel")) this.hypixelJumpUntil = -1;
        if (mc.player == null) {
            clearExtraAttacks();
            resetAirPush();
            this.inputKnockback = null;
            this.hypixelJumpUntil = -1;
            return;
        }

        this.wasSprinting = this.sprintAtUpdate;
        this.sprintAtUpdate = mc.player.isSprinting();
        if (this.pause > 0) this.pause--;
        if (!this.mode.is("Hypixel") || !this.airPush.getValue() || this.pause > 0) this.airPushTicks = 0;
        else if (this.airPushTicks > 0) this.airPushTicks--;

        if (this.mode.is("Jump Reset")) {
            releaseHeld();
            this.pendingVelocity = null;
            this.pendingTicks = 0;
            this.jumpPending = false;
            this.sprintQueue = 0;
            return;
        }

        this.inputKnockback = null;
        releaseHold();

        if (this.mode.is("Hypixel")) {
            if (this.attackQueue > 0 && !withinExtraAttackRange(killAuraTarget())) clearExtraAttacks();
            applyPushRotation();
        }

        if (this.pendingVelocity != null) {
            if (--this.pendingTicks <= 0) {
                apply(this.pendingVelocity);
                this.pendingVelocity = null;
            }
        }
    }

    private void releaseHold() {
        List<Packet<ClientGamePacketListener>> release = null;
        boolean jump = false;
        int push = 0;
        int attacks = 0;
        long now = System.currentTimeMillis();

        synchronized (this.holdLock) {
            if (!this.holding) return;

            boolean grounded = this.releaseOnGround.getValue() && mc.player.onGround();
            if (!grounded && now < this.holdUntil) return;

            this.holding = false;
            if (!this.heldPackets.isEmpty()) {
                release = new ArrayList<>(this.heldPackets);
                this.heldPackets.clear();
            }
            jump = this.mode.is("Hypixel") ? mc.player.onGround() : this.delayModeJump.getValue();

            if (this.mode.is("Hypixel") && now - this.lagTime >= 100L) {
                if (this.pushForward.getValue()) push = this.pushTicks.getValue().intValue();
                if (this.extraAttack.getValue()) attacks = this.attackCounts.getValue().intValue();
            }
        }

        if (release != null) {
            replay(release);
            if (this.mode.is("Hypixel")) armHypixelResponse(release);
        }
        if (jump) this.jumpPending = true;
        if (push > 0) this.sprintQueue = push;
        if (attacks > 0) {
            this.attackQueue = attacks;
            // Allow a short wait for block/release actions, never replay a stale hit much later.
            this.extraAttackDeadline = mc.player.tickCount + attacks * 2 + 3;
        }
    }

    public boolean isExtraAttackActive() {
        return isEnabled() && (this.extraAttackThisTick
                || this.mode.is("Hypixel") && this.extraAttack.getValue() && this.attackQueue > 0);
    }

    private void beginExtraAttackTick() {
        this.extraAttackThisTick = false;
        if (!isEnabled() || !this.mode.is("Hypixel") || !this.extraAttack.getValue()
                || mc.player == null || mc.player.tickCount >= this.extraAttackDeadline) this.attackQueue = 0;
    }

    private void clearExtraAttacks() {
        this.attackQueue = 0;
        this.extraAttackThisTick = false;
    }

    boolean canExtraAttack(LivingEntity target) {
        return isExtraAttackActive() && !this.extraAttackThisTick && withinExtraAttackRange(target);
    }

    // KillAura owns the attack, including unblocking, swing and reblocking.
    void onExtraAttackAccepted() {
        if (this.extraAttackThisTick || this.attackQueue <= 0) return;
        this.extraAttackThisTick = true;
        this.attackQueue--;
    }

    private boolean withinExtraAttackRange(LivingEntity target) {
        return mc.player != null && mc.gameMode != null && target != null
                && target.isAlive() && AimUtil.distanceToReachBox(mc.player.getEyePosition(), target.getBoundingBox()) <= 3.0D;
    }

    private void resetAirPush() {
        this.airPushTicks = 0;
        this.wasSprinting = false;
        this.sprintAtUpdate = false;
    }

    // AmunixNext computes the duration from velocity measured in 1/8000 blocks per tick.
    static int airPushDuration(Vec3 motion) {
        double speed = motion.horizontalDistance();
        if (motion.y <= 0D || speed < 0.1D) return 0;
        return Math.clamp(Math.round(0.000408163D * 8000D * speed + 0.7142857D), 1, 5);
    }

    private boolean airPushActive() {
        LocalPlayer player = mc.player;
        return this.airPushTicks > 0 && this.mode.is("Hypixel") && this.airPush.getValue()
                && player != null && mc.level != null && mc.gameMode != null && mc.gui.screen() == null
                && player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.onClimbable()
                && !player.isInWater() && !player.isInLava() && !isScaffoldEnabled() && !busyUsingItem(player);
    }

    @EventTarget
    @EventPriority(1150)
    public void processAirPush(UpdateEvent event) {
        if (event.isCancelled() || !airPushActive() || ActionWindow.isUsed() || ActionWindow.attackedThisWindow()
                || ActionWindow.releasedThisWindow() || this.extraAttackThisTick
                || !(mc.player.isSprinting() || this.wasSprinting || this.sprintAtUpdate)) return;
        KillAura aura = getModule(KillAura.class);
        if (aura != null && (aura.requiresBlockSlowdown() || aura.shouldRenderSwordBlock())) return;

        float[] view = instance.getRotationManager().isActive() ? RotationManager.currentRotations
                : new float[]{mc.player.getYRot(), mc.player.getXRot()};
        Player nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || player.isRemoved()) continue;
            double distance = AimUtil.distanceToBox(player);
            if (distance <= 3D) {
                double reach = AimUtil.reach(player, view);
                if (reach >= 0D && reach <= 3D) return;
            }
            if (distance >= 11D && distance < nearestDistance && EntityUtil.isSelected(player)) {
                nearestDistance = distance;
                nearest = player;
            }
        }
        if (nearest == null || mc.getConnection() == null || !ActionWindow.tryClaimAttack() || !ActionWindow.tryUse()) return;
        // Match AirPush without running the local melee attack that also cancels sprint.
        mc.getConnection().send(new ServerboundAttackPacket(nearest.getId()));
        mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        mc.player.setDeltaMovement(mc.player.getDeltaMovement().multiply(0.6D, 1D, 0.6D));
    }

    private void applyPushRotation() {
        if (this.sprintQueue < 1) return;

        instance.getRotationManager().request(this,
                new float[]{this.knockbackYaw, RotationManager.currentRotations[1]},
                180.0F, MovementCorrection.Strict, SmoothMode.LINEAR, Priority.VELOCITY);
    }

    private void releaseHeld() {
        List<Packet<ClientGamePacketListener>> release = null;

        synchronized (this.holdLock) {
            this.holding = false;
            if (!this.heldPackets.isEmpty()) {
                release = new ArrayList<>(this.heldPackets);
                this.heldPackets.clear();
            }
        }

        if (release != null) replay(release);
    }

    private void clearHold() {
        synchronized (this.holdLock) {
            this.heldPackets.clear();
            this.holding = false;
            this.holdUntil = 0L;
            this.lagTime = 0L;
            this.knockbackYaw = 0.0F;
            resetAirPush();
            clearExtraAttacks();
            this.sprintQueue = 0;
        }
    }

    private void replay(List<Packet<ClientGamePacketListener>> packets) {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return;

        this.replaying = true;
        try {
            for (Packet<ClientGamePacketListener> packet : packets) {
                try {
                    packet.handle(connection);
                } catch (Exception exception) {
                    Client.logger.debug("Failed to replay {}: {}",
                            packet.getClass().getSimpleName(), exception.getMessage());
                }
            }
        } finally {
            this.replaying = false;
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        clearHold();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        this.jumpPending = false;
        this.hypixelJumpUntil = -1;
        this.inputKnockback = null;
    }

    // Forward overrides are raw key inputs. Apply them before RotationManager corrects the vector at 999.
    @EventTarget
    @EventPriority(998)
    public void onHypixelInput(MoveInputEvent event) {
        if (mc.player == null || !this.mode.is("Hypixel")) return;
        bufferInput(event);
        if (airPushActive() && !event.isSneaking()) {
            event.setForward(1F);
            if (this.wasSprinting || this.sprintAtUpdate) event.setSprint(true);
        }
    }

    @EventTarget
    @EventPriority(1000)
    public void onMoveInput(MoveInputEvent event) {
        if (mc.player == null || this.mode.is("Hypixel")) return;
        if (this.mode.is("Jump Reset")) {
            recoverWithInput(event);
            return;
        }
        if (!this.jumpPending) return;

        this.jumpPending = false;
        if (!mc.player.onGround()) return;
        if (this.mode.is("Delay") && !mc.player.isSprinting()) return;

        event.setJumping(true);
    }

    private void bufferInput(MoveInputEvent event) {
        boolean settled = System.currentTimeMillis() - this.lagTime >= 100L;

        if (this.jumpPending && mc.player.onGround() && this.pushForward.getValue() && settled) {
            event.setForward(1.0F);
            event.setStrafe(0.0F);
        }

        if (this.sprintQueue > 0) {
            if (settled && instance.getRotationManager().isActiveFor(this)) {
                event.setForward(1.0F);
                event.setStrafe(0.0F);
            }
            this.sprintQueue--;
        }
    }

    @EventTarget
    @EventPriority(1001)
    public void onHypixelJumpReset(MoveInputEvent event) {
        if (!this.mode.is("Hypixel")) return;
        this.jumpPending = false;

        LocalPlayer player = mc.player;
        if (this.hypixelJumpUntil < 0) return;
        if (player == null || player.tickCount > this.hypixelJumpUntil || this.pause > 0
                || event.isJumping() || event.isSneaking()
                || !player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isFallFlying()
                || player.isInWater() || player.isInLava() || player.onClimbable()
                || busyUsingItem(player) || mc.gui.screen() != null) {
            this.hypixelJumpUntil = -1;
            return;
        }
        if (!player.onGround()) return;

        this.hypixelJumpUntil = -1;
        event.setJumping(true);
    }

    private void armHypixelResponse(List<Packet<ClientGamePacketListener>> released) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        this.airPushTicks = 0;

        for (Packet<ClientGamePacketListener> packet : released.reversed()) {
            if (isPositionReset(packet)) break;
            if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId()) {
                if (this.airPush.getValue() && this.pause == 0) this.airPushTicks = airPushDuration(motion.movement());
                this.hypixelJumpUntil = motion.movement().horizontalDistanceSqr() > 0D ? player.tickCount + 2 : -1;
                return;
            }
            if (packet instanceof ClientboundExplodePacket explosion && explosion.playerKnockback().isPresent()) {
                this.hypixelJumpUntil = explosion.playerKnockback().orElseThrow().horizontalDistanceSqr() > 0D
                        ? player.tickCount + 2 : -1;
                return;
            }
        }
        this.hypixelJumpUntil = -1;
    }

    private boolean busyUsingItem(LocalPlayer player) {
        if (!player.isUsingItem()) return false;
        KillAura aura = getModule(KillAura.class);
        return aura == null || !aura.requiresBlockSlowdown();
    }

    private void recoverWithInput(MoveInputEvent event) {
        InputKnockback hit = this.inputKnockback;
        if (hit == null) return;

        LocalPlayer player = mc.player;
        int age = player.tickCount - hit.tick();
        if (player != hit.player() || age < 0 || age > INPUT_RECOVERY_TICKS || this.pause > 0
                || !player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isFallFlying() || player.isInWater() || player.isInLava() || player.onClimbable()
                || busyUsingItem(player) || event.isSneaking() || mc.gui.screen() != null || isScaffoldEnabled()) {
            this.inputKnockback = null;
            return;
        }

        long damageAge = System.currentTimeMillis() - this.localDamageAt;
        boolean recentDamage = this.localDamageAt > 0L && damageAge >= 0L && damageAge <= 250L;
        if (recentDamage && this.environmentalDamage) {
            this.inputKnockback = null;
            return;
        }
        if (!recentDamage && player.hurtTime <= 0) return;

        Vec3 motion = player.getDeltaMovement();
        if (KnockbackInput.horizontalDot(motion, hit.direction()) < MIN_REMAINING_KNOCKBACK) {
            this.inputKnockback = null;
            return;
        }
        boolean jumped = hit.jumped() || event.isJumping();
        if (!event.isJumping()) {
            boolean grounded = player.onGround();
            boolean sprinting = player.isSprinting();
            float groundAcceleration = grounded ? groundAcceleration(player) : 0F;
            float walkAcceleration = grounded ? groundAcceleration / (sprinting ? 1.30F : 1F) : 0.02F;
            float sprintAcceleration = sprinting ? (grounded ? groundAcceleration : 0.026F) : walkAcceleration;
            boolean canJump = !jumped && grounded && sprinting && motion.y > 0.12D;
            var input = KnockbackInput.choose(motion, new Vec2(event.getStrafe(), event.getForward()),
                    instance.getRotationManager().getMovementYaw(player.getYRot()),
                    walkAcceleration, sprintAcceleration, this.counterMove.getValue(), canJump);
            event.setForward(input.movement().y);
            event.setStrafe(input.movement().x);
            if (input.jump()) {
                event.setJumping(true);
                jumped = true;
            }
        }

        int steps = hit.steps() + 1;
        this.inputKnockback = steps >= INPUT_RECOVERY_TICKS ? null
                : new InputKnockback(player, hit.tick(), hit.direction(), steps, jumped);
    }

    private static float groundAcceleration(LocalPlayer player) {
        float friction = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement())
                .getBlock().getFriction();
        return player.getSpeed() * (friction > 0.6F ? 0.21600002F / (friction * friction * friction) : 1F);
    }

    private void apply(Vec3 velocity) {
        if (mc.player == null) return;
        mc.player.setDeltaMovement(velocity);
    }

    private LivingEntity killAuraTarget() {
        KillAura aura = getModule(KillAura.class);
        return aura != null && aura.isEnabled() ? aura.getTarget() : null;
    }

    private boolean isScaffoldEnabled() {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && scaffold.isEnabled();
    }

    private boolean isKnockback(Packet<?> packet) {
        if (mc.player == null) return false;
        if (!this.mode.is("Hypixel") && !hasNearbyPlayer()) {
            this.localDamageAt = 0L;
            this.environmentalDamage = false;
            return false;
        }

        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (motion.id() != mc.player.getId()) return false;

            long damageAge = System.currentTimeMillis() - this.localDamageAt;
            boolean fromEnvironment = this.localDamageAt > 0L && damageAge <= 250L && this.environmentalDamage;
            this.localDamageAt = 0L;
            this.environmentalDamage = false;
            return motion.movement().lengthSqr() > 0.0D && !fromEnvironment;
        }
        if (packet instanceof ClientboundExplodePacket explode) {
            return explode.playerKnockback().isPresent();
        }
        return false;
    }

    private boolean hasNearbyPlayer() {
        if (mc.player == null || mc.level == null) return false;

        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (isWithinPlayerRange(mc.player.distanceToSqr(player))) return true;
        }
        return false;
    }

    private static boolean isWithinPlayerRange(double distanceSquared) {
        return distanceSquared <= 16.0D;
    }

    private boolean isEnvironmentalDamage(ClientboundDamageEventPacket damage) {
        return damage.sourceType().is(DamageTypes.IN_FIRE)
                || damage.sourceType().is(DamageTypes.ON_FIRE)
                || damage.sourceType().is(DamageTypes.CAMPFIRE)
                || damage.sourceType().is(DamageTypes.LAVA)
                || damage.sourceType().is(DamageTypes.HOT_FLOOR)
                || damage.sourceType().is(DamageTypes.FALL)
                || damage.sourceType().is(DamageTypes.FLY_INTO_WALL)
                || damage.sourceType().is(DamageTypes.FELL_OUT_OF_WORLD)
                || damage.sourceType().is(DamageTypes.STALAGMITE)
                || damage.sourceType().is(DamageTypes.FALLING_BLOCK)
                || damage.sourceType().is(DamageTypes.FALLING_ANVIL)
                || damage.sourceType().is(DamageTypes.FALLING_STALACTITE);
    }

    private boolean isPositionReset(Packet<?> packet) {
        return packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket;
    }

    private boolean isSessionReset(Packet<?> packet) {
        return packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundStartConfigurationPacket;
    }

    private static double percent(NumberValue value) {
        return value.getValue().doubleValue() / 100.0D;
    }

    private boolean rollChance() {
        float value = this.chance.getValue();
        return value >= 100.0F || ThreadLocalRandom.current().nextFloat() * 100.0F < value;
    }
}
