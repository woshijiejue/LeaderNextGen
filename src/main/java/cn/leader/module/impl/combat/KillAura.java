package cn.leader.module.impl.combat;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.killaura.AuraAim;
import cn.leader.module.impl.combat.killaura.AuraTeams;
import cn.leader.module.impl.combat.killaura.FullGuard;
import cn.leader.module.impl.combat.shared.SprintRecovery;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.impl.player.Blink;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.player.RotationUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.component.UseEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static cn.leader.module.impl.combat.velocity.Velocity.ownsActions;
import static cn.leader.module.impl.combat.velocity.Velocity.withinReducePause;

public class KillAura extends Module {
    private static final long ATTACK_EPSILON = 15L;
    private static final int PREDICT_BLOCK_TICKS = 3;
    private static final int BLOCK_GAP_TICKS = 2;
    private static final double MARK_RANGE = 20.0D;

    private final NumberValue range = new NumberValue("Range", 3.0F, 1.0F, 6.0F, 0.1F);
    private final NumberValue rotationRange = new NumberValue("Rotation Range", 4.5F, 1.0F, 8.0F, 0.1F);
    private final BoolValue throughWalls = new BoolValue("Through Walls", false);
    private final NumberValue wallsRange = new NumberValue("Walls Range", 3.0F, 0.10F, 6.0F, 0.01F,
            this.throughWalls::getValue);
    private final BoolValue exposedHitbox = new BoolValue("Exposed Hitbox", false);
    private final BoolValue weaponsOnly = new BoolValue("Weapons Only", false);
    private final BoolValue teams = new BoolValue("Teams", true);
    private final AuraTeams allies = new AuraTeams();
    private final ModeValue sort = new ModeValue("Sort", "Distance", "Distance", "Health", "Hurt Time");
    private final BoolValue playersOnly = new BoolValue("Players Only", true);

    private final ModeValue rotation = new ModeValue("Rotation", "Snap", "Snap", "Smooth", "None");
    private final NumberValue rotationSpeed = new NumberValue("Rotation Speed", 180, 20, 180, 10,
            () -> this.rotation.is("Smooth"));
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", "Silent", "Strict", "None");

    private final NumberValue cpsMin = new NumberValue("CPS Min", 10, 1, 20, 1);
    private final NumberValue cpsMax = new NumberValue("CPS Max", 14, 1, 20, 1);
    private final ModeValue keepSprintMode = new ModeValue("Keep Sprint Mode", "Grim", "Off", "Legit", "Grim");
    private final BoolValue pauseOnKnockback = new BoolValue("Pause on Knockback", false,
            () -> this.keepSprintMode.is("Grim"));
    private final NumberValue knockbackPauseTicks = new NumberValue("Pause Ticks", 5, 1, 20, 1,
            this::knockbackPauseEnabled);
    private final BoolValue swing = new BoolValue("Swing", true);

    private final ModeValue autoBlock = new ModeValue("Auto Block", "Off", "Off", "Prediction")
            .withAlias("Split Blink", "Prediction")
            .withAlias("Modern Watchdog", "Off").withAlias("Modern Watchdog Post", "Off")
            .withAlias("Blink", "Off").withAlias("Without NoSlow", "Off")
            .withAlias("Full Guard Blink", "Off").withAlias("Full Guard", "Off");
    private final BoolValue sprintWhileUsing = new BoolValue("Sprint While Using Items", true);
    private final BoolValue requireRightClick = new BoolValue("Require Right Click", false, this::autoBlockMode);
    private final BoolValue prioritizeBlocking = new BoolValue("Block Before First Hit", true, this::autoBlockMode);
    private final BoolValue waitForHit = new BoolValue("Wait For Hit", false, this::autoBlockMode);
    private final BoolValue predictIncomingHit = new BoolValue("Predict Incoming Hit", false, this::autoBlockMode);
    private final NumberValue blockRange = new NumberValue("Block Range", 4.0F, 0.0F, 6.0F, 0.1F,
            this::autoBlockMode);

    private LivingEntity target;
    private LivingEntity lastTarget;
    private float[] aimRotation;
    private long nextAttackAt;
    private boolean sprintPaused;
    private boolean keepSprintSuspended;
    private boolean sprintArmed;
    private int sprintTries;
    private final SprintRecovery sprintRecovery = new SprintRecovery();
    private LocalPlayer recoveryPlayer;
    private boolean resumeInterruptedSprint;
    private boolean keepSprintInput;
    private boolean restoreSprint;
    private boolean recoveringAtCombat;
    private boolean firstHit;

    private final FullGuard guard = new FullGuard();
    private boolean blockWindowUsed;
    private boolean openedForTarget;
    private boolean trackingAttack;
    private boolean attackPacketAccepted;
    private boolean combatPrepared;
    private boolean resumeBlockSprint;
    private int blockUntil;
    private int nextBlockTick;
    private Player predictedAttacker;
    // Entity identity prevents a respawn or a recycled network ID from inheriting a mark.
    private final Set<LivingEntity> markedAttackers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final java.util.Map<Integer, Integer> lastPlayerSwingTicks = new java.util.HashMap<>();

    public KillAura() {
        super("KillAura", Category.Combat);
        setDescription("Automatically attacks the closest valid target");
    }

    @Override
    public void onEnable() {
        resetBlockState();
        this.target = null;
        this.lastTarget = null;
        this.aimRotation = null;
        this.nextAttackAt = 0;
        resetSprint();
        this.firstHit = true;
    }

    @Override
    public void onDisable() {
        guard.scheduleStop();
        resetSprint();
        target = lastTarget = null;
        aimRotation = null;
        clearRequest();
        resetBlockState();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (!autoBlockMode() || !waitForHit.getValue() || mc.player == null || mc.level == null || !mc.player.isAlive()) {
            markedAttackers.clear();
        } else {
            markedAttackers.removeIf(attacker -> !keepMark(attacker));
        }
        this.combatPrepared = false;
        this.resumeBlockSprint = false;
        this.recoveringAtCombat = false;
        this.restoreSprint = this.sprintPaused && this.keepSprintMode.is("Grim");
        if (event.isCancelled() || mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null) {
            reset();
            return;
        }
        if (mc.player.isDeadOrDying() || mc.gui.screen() != null || !weaponReady()) {
            reset();
            return;
        }
        // Sample before LocalPlayer increments tickCount. Combat and input must
        // agree on the last paused tick, including a turn handed back by Velocity.
        boolean pause = knockbackPauseEnabled()
                && withinReducePause(knockbackPauseTicks.getValue().intValue());
        if (pause) beforeReduce();
        else keepSprintSuspended = false;
        if (ownsActions()) {
            // RotationManager consumes requests every tick, including ticks spent buffering.
            updateAim(true);
            return;
        }
        if (!autoBlockMode()) {
            guard.stop();
            resetPrediction();
            openedForTarget = false;
        }
        if (this.recoveryPlayer != null && (this.recoveryPlayer != mc.player || !knockbackPauseEnabled())) {
            resetSprint();
        }
        if (!recoveringSprint()) {
            this.keepSprintInput = false;
            this.resumeInterruptedSprint = false;
        }
        this.sprintArmed = this.sprintPaused;
        this.sprintPaused = false;
        updateAim(false);
        this.combatPrepared = true;
    }

    private void updateAim(boolean aimOnly) {
        this.target = selectTarget(attackRange());
        if (this.target != this.lastTarget) {
            this.lastTarget = this.target;
            this.openedForTarget = false;
            this.firstHit = true;
        }
        if (rotation.is("None")) {
            aimRotation = null;
            clearRequest();
            return;
        }
        LivingEntity aimTarget = this.target != null ? this.target : selectTarget(rotationRange());
        if (aimTarget == null) {
            this.aimRotation = null;
            clearRequest();
        } else {
            this.aimRotation = anglesFor(aimTarget);
            boolean combatPriority = aimOnly || attackReady(autoBlockMode(), pendingExtraAttack());
            instance.getRotationManager().request(this, this.aimRotation, requestSpeed(), correction(),
                    rotation.is("Smooth") ? SmoothMode.VECTOR : SmoothMode.LINEAR,
                    combatPriority ? Priority.COMBAT : Priority.MEDIUM);
        }
    }

    @EventTarget
    @EventPriority(1100)
    public void onCombatUpdate(UpdateEvent event) {
        if (ownsActions()) return;
        if (event.isCancelled() || !this.combatPrepared) {
            guard.stop();
            return;
        }
        this.combatPrepared = false;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null
                || mc.player.isDeadOrDying() || mc.gui.screen() != null || !weaponReady()) {
            guard.stop();
            return;
        }
        this.sprintRecovery.combatTick(mc.player.tickCount);
        this.recoveringAtCombat = recoveringSprint();
        if (autoBlockMode()) {
            this.resumeBlockSprint = mc.player.isSprinting() && !scaffoldBusy() && (hasBlockWindow() || target != null);
            updatePrediction();
        } else tryAttack();
    }

    public boolean autoBlockMode() {
        return autoBlock.is("Prediction");
    }

    public boolean ownsFullAutoBlock() {
        return isEnabled() && autoBlockMode();
    }

    public boolean holdingGuard() {
        return guard.holding();
    }

    boolean hasBlockWindow() {
        return ownsFullAutoBlock() && (guard.holding() || guard.buffering());
    }

    // Read-only probe: wantsBlock() consumes new swings and changes the prediction window.
    public boolean needsGuardTurn() {
        if (!ownsFullAutoBlock() || mc.player == null || mc.level == null) return false;
        if (hasBlockWindow() || guard.moving()) return true;
        if (mc.gameMode == null || mc.gui.screen() != null || mc.player.isPassenger()
                || mc.gameMode.isDestroying() || scaffoldBusy() || getModule(Blink.class).isEnabled()
                || !eligibleToBlock()) return false;
        if (!predictIncomingHit.getValue()) return hasBlockTarget(waitForHit.getValue());
        if (!canTakeIncomingDamage()) return false;
        if (waitForHit.getValue()) {
            if (hasBlockTarget(true)) return true;
        } else {
            if (predictedAttacker != null) return mc.player.tickCount < blockUntil
                    && isNearbyThreat(predictedAttacker) && isLookingAtLocalPlayer(predictedAttacker);
            if (mc.player.tickCount < nextBlockTick) return false;
        }
        for (Player other : mc.level.players()) {
            if (other != mc.player && other.swinging && isNewSwing(other.swingTime, lastPlayerSwingTicks.get(other.getId()))
                    && isNearbyThreat(other) && isLookingAtLocalPlayer(other)) return true;
        }
        return false;
    }

    public boolean shouldRenderSwordBlock() {
        return hasBlockWindow() && mc.gui.screen() == null && mc.player != null
                && mc.player.isAlive() && !mc.player.isPassenger() && !scaffoldBusy()
                && (!requireRightClick.getValue() || mc.options.keyUse.isDown());
    }

    public boolean appliesSwordSlowdown() {
        return guard.holding() && (!mc.player.isUsingItem() || guard.retainsInput());
    }

    public boolean requiresBlockSlowdown() {
        return guard.retainsInput();
    }

    public boolean controlsBlockInput() {
        return guard.retainsInput();
    }

    public boolean shouldCancelUseInput() {
        if (!ownsFullAutoBlock() || mc.player == null || mc.level == null || mc.gameMode == null
                || mc.gui.screen() != null || !mc.player.getMainHandItem().is(ItemTags.SWORDS)) return false;
        // Keep a held activation key from starting vanilla sword use while waiting for the first hit.
        return hasBlockWindow() || guard.moving() || (requireRightClick.getValue() && mc.options.keyUse.isDown()
                && !scaffoldBusy() && !mc.gameMode.isDestroying() && hasBlockTarget(false));
    }

    public float blockSlowdownMultiplier() {
        return swordUseEffects().speedMultiplier();
    }

    public boolean allowsItemSprint() {
        return isEnabled() && sprintWhileUsing.getValue();
    }

    public boolean swordAllowsNativeSprint() {
        return swordUseEffects().canSprint();
    }

    private UseEffects swordUseEffects() {
        return mc.player.getMainHandItem().getOrDefault(DataComponents.USE_EFFECTS, UseEffects.DEFAULT);
    }

    private boolean eligibleToBlock() {
        return mc.player.getMainHandItem().is(ItemTags.SWORDS)
                && !mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem())
                && (!requireRightClick.getValue() || mc.options.keyUse.isDown())
                && (!mc.player.isUsingItem() || guard.retainsInput());
    }

    private boolean guardBlocked() {
        return getModule(Blink.class).isEnabled() || BlinkUtils.blinking() || mc.player.isSpectator()
                || mc.player.isPassenger() || scaffoldBusy() || mc.gameMode.isDestroying();
    }

    private boolean keepMark(LivingEntity attacker) {
        return attacker != mc.player && attacker.isAlive() && attacker.level() == mc.level
                && mc.level.getEntity(attacker.getId()) == attacker
                && mc.player.distanceToSqr(attacker) <= MARK_RANGE * MARK_RANGE;
    }

    // Called after vanilla sets hurtTime. Try the first use immediately, without running an extra attack.
    public void onLocalDamage(DamageSource source) {
        if (!ownsFullAutoBlock() || !waitForHit.getValue() || mc.level == null || !canTakeIncomingDamage()) return;
        var cause = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        if (!(cause instanceof LivingEntity attacker) || !keepMark(attacker)
                || (playersOnly.getValue() && !(attacker instanceof Player))
                || !EntityUtil.isSelected(attacker) || friendly(attacker) || !markedAttackers.add(attacker)) return;
        if (mc.gameMode == null || mc.getConnection() == null || mc.gui.screen() != null
                || hasBlockWindow() || guard.moving() || blockWindowUsed || guardBlocked()
                || !eligibleToBlock() || !inBlockRange(attacker) || !ActionWindow.tryUse()) return;
        guard.update(() -> null, 0, false, false, false);
        if (guard.holding()) openedForTarget = true;
    }

    private void updatePrediction() {
        NoSlow noSlow = getModule(NoSlow.class);
        noSlow.yieldForAutoBlock();
        if (guardBlocked()) {
            stopPrediction();
            return;
        }

        boolean eligible = eligibleToBlock();
        if (!eligible) resetPrediction();
        if (!eligible || !wantsBlock()) {
            stopPrediction();
            if (!guard.holding()) tryAttack();
            return;
        }

        if (blockWindowUsed || !ActionWindow.tryUse()) {
            guard.flush();
            return;
        }

        boolean firstBlock = !openedForTarget && (waitForHit.getValue() || prioritizeBlocking.getValue() && firstHit);
        Velocity extra = pendingExtraAttack();
        Velocity velocity = getModule(Velocity.class);
        boolean sync = velocity.syncGuard();
        boolean recovery = velocity.blinkRecoveryEnabled();
        // On ascent, avoid spending the next sprint hit on an invulnerable
        // target just before the opponent can hit us again.
        boolean climbing = recovery && !mc.player.onGround() && mc.player.getDeltaMovement().y > 0
                && (!sync || mc.player.hurtTime <= 2);
        int gap = sync ? velocity.guardRecoveryTicks(target, guard.moving(), recovery)
                : climbing ? 0 : noSlow.mobileGuardGap();
        // During a predicted landing, keep the buffered release until the
        // ground step. FullGuard enforces the same slot and buffer limit.
        boolean blink = sync ? recovery && velocity.approachingGround() && (guard.holding() || guard.buffering())
                : noSlow.blinkGuard();
        boolean saveHit = (sync && velocity.saveCounterHit(guard.holding()))
                || (climbing && guard.holding() && target != null && target.hurtTime > 0 && !firstHit);
        guard.update(() -> {
            if (firstBlock || saveHit || target == null || !rotationReady() || !attackReady(true, extra)) return null;
            if (rotation.is("None")) return hit(extra) ? FullGuard.Attack.DIRECT : null;
            HitResult ray = blockUseHitResult(RotationManager.currentRotations[0], RotationManager.currentRotations[1]);
            if (!(ray instanceof EntityHitResult contact) || contact.getEntity() != target) return null;
            return hit(extra) ? new FullGuard.Attack(contact) : null;
        }, gap, blink, sync || (recovery && gap == 0), recovery);
        if (guard.holding()) openedForTarget = true;
    }

    private void stopPrediction() {
        guard.stop();
        openedForTarget = false;
    }

    private HitResult blockUseHitResult(float yaw, float pitch) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 direction = Vec3.directionFromRotation(pitch, yaw);
        BlockHitResult block = clip(eye, eye.add(direction.scale(mc.player.blockInteractionRange())),
                ClipContext.Block.OUTLINE, target.getBoundingBox());
        double nearest = block.getType() == HitResult.Type.BLOCK ? eye.distanceToSqr(block.getLocation()) : Double.POSITIVE_INFINITY;
        HitResult result = block;
        double reach = attackRange();
        Vec3 end = eye.add(direction.scale(reach));
        AABB area = mc.player.getBoundingBox().expandTowards(direction.scale(reach)).inflate(1.0D);
        for (LivingEntity entity : mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player && entity.isAlive() && !entity.isSpectator())) {
            Vec3 point = entity.getBoundingBox().contains(eye) ? eye : entity.getBoundingBox().clip(eye, end).orElse(null);
            if (point != null && eye.distanceToSqr(point) < nearest) {
                nearest = eye.distanceToSqr(point);
                result = new EntityHitResult(entity, point);
            }
        }
        return result;
    }

    private void resetBlockState() {
        markedAttackers.clear();
        openedForTarget = blockWindowUsed = trackingAttack = attackPacketAccepted = false;
        combatPrepared = resumeBlockSprint = false;
        resetPrediction();
    }

    private void resetPrediction() {
        this.blockUntil = 0;
        this.nextBlockTick = 0;
        this.predictedAttacker = null;
        this.lastPlayerSwingTicks.clear();
    }

    private boolean wantsBlock() {
        if (!predictIncomingHit.getValue()) {
            resetPrediction();
            return hasBlockTarget(waitForHit.getValue());
        }
        int tick = mc.player.tickCount;
        boolean canTakeDamage = canTakeIncomingDamage();
        Player swing = newIncomingSwing(waitForHit.getValue() && canTakeDamage);
        if (!canTakeDamage) return false;
        if (waitForHit.getValue()) {
            predictedAttacker = null;
            nextBlockTick = 0;
            return hasBlockTarget(true);
        }
        if (predictedAttacker != null) {
            if (tick < blockUntil && isNearbyThreat(predictedAttacker) && isLookingAtLocalPlayer(predictedAttacker)) return true;
            predictedAttacker = null;
            nextBlockTick = tick + BLOCK_GAP_TICKS;
        }
        if (swing == null || tick < nextBlockTick) return false;
        predictedAttacker = swing;
        blockUntil = tick + PREDICT_BLOCK_TICKS;
        return true;
    }

    private boolean inBlockRange(LivingEntity entity) {
        return mc.player.hasLineOfSight(entity)
                && AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox()) <= blockRange.getValue();
    }

    private boolean hasBlockTarget(boolean markedOnly) {
        if (markedOnly && markedAttackers.isEmpty()) return false;
        double maxDistance = this.blockRange.getValue().doubleValue();
        AABB area = mc.player.getBoundingBox().inflate(maxDistance);
        for (LivingEntity entity : mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player && (!markedOnly || markedAttackers.contains(entity)) && EntityUtil.isSelected(entity)
                        && (!this.playersOnly.getValue() || entity instanceof Player))) {
            if (!friendly(entity) && inBlockRange(entity)) return true;
        }
        return false;
    }

    private boolean isNearbyThreat(Player player) {
        return player != mc.player && player.level() == mc.level && !player.isRemoved()
                && EntityUtil.isSelected(player) && !friendly(player)
                && AimUtil.distanceToReachBox(player.getEyePosition(), mc.player.getBoundingBox()) <= this.blockRange.getValue()
                && player.hasLineOfSight(mc.player);
    }

    private Player newIncomingSwing(boolean markAttackers) {
        Player predicted = null;
        java.util.Set<Integer> presentPlayers = new java.util.HashSet<>();
        for (Player player : mc.level.players()) {
            if (player == mc.player) continue;
            int id = player.getId();
            presentPlayers.add(id);
            int swingTick = player.swinging ? player.swingTime : -1;
            Integer previous = this.lastPlayerSwingTicks.put(id, swingTick);

            if (isNewSwing(swingTick, previous) && isNearbyThreat(player) && isLookingAtLocalPlayer(player)) {
                predicted = player;
                if (markAttackers) markedAttackers.add(player);
            }
        }
        this.lastPlayerSwingTicks.keySet().retainAll(presentPlayers);

        return predicted;
    }

    private static boolean isNewSwing(int swingTick, Integer previousSwingTick) {
        return swingTick >= 0 && (previousSwingTick == null ? swingTick <= 1
                : previousSwingTick < 0 || swingTick < previousSwingTick);
    }

    private boolean canTakeIncomingDamage() {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.isCreative() && !mc.player.isInvulnerable();
    }

    private boolean isLookingAtLocalPlayer(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F).normalize();
        Vec3 end = eye.add(look.scale(this.blockRange.getValue() + 0.5D));
        AABB box = mc.player.getBoundingBox().inflate(0.3D);
        return box.contains(eye) || box.clip(eye, end).isPresent();
    }

    private boolean scaffoldBusy() {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && instance.getRotationManager().isActiveFor(scaffold);
    }

    private Velocity pendingExtraAttack() {
        Velocity velocity = getModule(Velocity.class);
        return velocity != null && velocity.canExtraAttack(this.target) ? velocity : null;
    }

    private boolean attackReady(boolean autoBlocking, Velocity extra) {
        if (mc.player == null || !weaponReady()
                || this.target == null || !this.target.isAlive() || !inRange(this.target)) return false;
        if (!guard.canAttack()) return false;
        if (mc.player.isUsingItem() && !guard.retainsInput()) return false;
        // When Grim already stopped sprint on the previous tick, let vanilla process one
        // forward input before spending the attack. Normal attacks and cooldowns stay unchanged.
        if (!keepSprintSuspended && this.resumeInterruptedSprint && recoveringSprint() && !mc.player.isSprinting()
                && mc.player.input.hasForwardImpulse() && !mc.player.isCrouching() && !mc.player.horizontalCollision
                && !scaffoldBusy()) return false;
        if (autoBlocking || extra != null || getModule(Velocity.class).wantsCounterHit(target)) return true;
        if (!attackDue(System.currentTimeMillis())) return false;
        if (mc.player.getAttackStrengthScale(0.5F) < 1.0F) return false;
        return this.firstHit || !this.keepSprintMode.is("Legit") || this.target.hurtTime <= 2;
    }

    private boolean attackDue(long now) {
        return now + ATTACK_EPSILON >= this.nextAttackAt;
    }

    private void scheduleNextAttack(long now, long interval) {
        long base = this.nextAttackAt > 0L && now - this.nextAttackAt <= 50L ? this.nextAttackAt : now;
        this.nextAttackAt = base + interval;
    }

    private boolean rotationReady() {
        return rotation.is("None") || instance.getRotationManager().isActiveFor(this);
    }

    private void tryAttack() {
        if (!rotationReady()) return;
        Velocity extra = pendingExtraAttack();
        if (this.blockWindowUsed || !attackReady(false, extra)) return;
        if (postponeForSprint(extra)) return;
        if (!ActionWindow.tryUse()) return;
        hit(extra);
    }

    @EventTarget
    @EventPriority(1000)
    public void onMoveInput(MoveInputEvent event) {
        if (ownsActions()) return;
        // LocalPlayer increments tickCount between the combat update and keyboard input.
        boolean recovering = this.recoveringAtCombat || recoveringSprint();
        if (event.isSneaking() || event.getForward() <= 0F) this.keepSprintInput = false;
        boolean resume = !keepSprintSuspended && (this.restoreSprint || recovering && this.keepSprintInput) && !scaffoldBusy();
        this.resumeInterruptedSprint = false;
        this.restoreSprint = false;
        if ((resume || this.resumeBlockSprint && autoBlockMode()) && mc.player != null && mc.gui.screen() == null
                && event.getForward() > 0F && !event.isSneaking() && !mc.player.horizontalCollision
                && (allowsItemSprint() || (!mc.player.isUsingItem() && !appliesSwordSlowdown()))) event.setSprint(true);
        if (!keepSprintSuspended && this.sprintPaused && this.keepSprintMode.is("Grim") && !recovering) event.setSprint(false);
    }

    private boolean knockbackPauseEnabled() {
        return this.keepSprintMode.is("Grim") && this.pauseOnKnockback.getValue();
    }

    private boolean recoveringSprint() {
        return knockbackPauseEnabled() && mc.player != null && mc.player == this.recoveryPlayer
                && this.sprintRecovery.active(mc.player.tickCount, this.knockbackPauseTicks.getValue().intValue());
    }

    public void beforeReduce() {
        if (!isEnabled() || !knockbackPauseEnabled() || keepSprintSuspended) return;
        clearSprintControls();
        keepSprintSuspended = true;
    }

    private void resetSprint() {
        keepSprintSuspended = false;
        clearSprintControls();
    }

    private void clearSprintControls() {
        this.sprintRecovery.clear();
        this.recoveryPlayer = null;
        this.restoreSprint = false;
        this.recoveringAtCombat = false;
        this.resumeInterruptedSprint = false;
        this.keepSprintInput = false;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onKnockback(PacketEvent event) {
        if (ownsActions() || keepSprintSuspended) return;
        if (event.getType() != PacketEvent.Type.Received || event.isCancelled() || !knockbackPauseEnabled()) return;
        var packet = event.getPacket();
        LocalPlayer player = mc.player;
        if (packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundRespawnPacket
                || player == null || player.isDeadOrDying()) {
            resetSprint();
            return;
        }
        if (this.recoveryPlayer != null && this.recoveryPlayer != player) resetSprint();
        int tick = player.tickCount;
        boolean started;
        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId()
                && motion.movement().horizontalDistanceSqr() > 1.0E-6D) {
            started = this.sprintRecovery.motion(tick, player.hurtTime);
        } else if (packet instanceof ClientboundDamageEventPacket damage && damage.entityId() == player.getId()
                && (damage.sourceCauseId() >= 0 || damage.sourceDirectId() >= 0)) {
            started = this.sprintRecovery.damage(tick);
        } else if (packet instanceof ClientboundExplodePacket blast
                && blast.playerKnockback().filter(v -> v.horizontalDistanceSqr() > 1.0E-6D).isPresent()) {
            this.sprintRecovery.begin(tick);
            started = true;
        } else return;
        this.recoveryPlayer = player;
        if (!started) return;
        // Keep the original sprint intent if the impulse arrived between the pause and the hit.
        boolean requested = this.sprintPaused || this.sprintArmed || this.restoreSprint || mc.options.keySprint.isDown();
        this.resumeInterruptedSprint |= requested && !player.isSprinting();
        this.keepSprintInput |= player.isSprinting() || requested;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        resetSprint();
        resetBlockState();
        this.target = null;
        this.lastTarget = null;
        this.aimRotation = null;
        this.nextAttackAt = 0;
        clearRequest();
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onFullBlockPacket(PacketEvent event) {
        if (event.getType() != PacketEvent.Type.Send || event.isCancelled()) return;
        var packet = event.getPacket();
        if (trackingAttack && packet instanceof ServerboundAttackPacket) attackPacketAccepted = true;
        if (packet instanceof ServerboundClientTickEndPacket) {
            blockWindowUsed = false;
        } else if (autoBlockMode() && (packet instanceof ServerboundAttackPacket
                || packet instanceof ServerboundInteractPacket || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundPlayerActionPacket
                || packet instanceof ServerboundSetCarriedItemPacket)) {
            blockWindowUsed = true;
        }
    }

    public void yieldForVelocity() {
        combatPrepared = resumeBlockSprint = false;
        stopPrediction();
        resetPrediction();
        // Action ownership can change during a pause without restarting its timer.
        clearSprintControls();
    }

    private void reset() {
        yieldForVelocity();
        keepSprintSuspended = false;
        target = null;
        aimRotation = null;
        clearRequest();
    }

    private boolean hit(Velocity extra) {
        if (mc.player == null || mc.gameMode == null || mc.getConnection() == null || this.target == null) return false;
        if (!ActionWindow.tryClaimAttack()) return false;
        if (!keepSprintSuspended && this.keepSprintMode.is("Grim") && mc.player.isSprinting()) this.restoreSprint = true;
        this.trackingAttack = true;
        this.attackPacketAccepted = false;
        try {
            if (rotation.is("None")) {
                mc.player.connection.send(new ServerboundAttackPacket(this.target.getId()));
            } else {
                mc.gameMode.attack(mc.player, this.target);
            }
        } finally {
            this.trackingAttack = false;
        }
        if (!this.attackPacketAccepted) return false;
        if (extra != null) extra.onExtraAttackAccepted();
        if (this.swing.getValue()) mc.player.swing(InteractionHand.MAIN_HAND);
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = false;
        if (extra == null) scheduleNextAttack(System.currentTimeMillis(), clickInterval());
        return true;
    }

    private boolean postponeForSprint(Velocity extra) {
        if (keepSprintSuspended || extra != null || this.firstHit || !this.keepSprintMode.is("Grim") || mc.player == null
                || getModule(Velocity.class).wantsCounterHit(target)
                || recoveringSprint()) return false;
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
                        && AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox()) <= reach));

        candidates.removeIf(entity -> friendly(entity) || !withinReach(entity, reach));
        if (candidates.isEmpty()) return null;

        candidates.sort(comparator());
        return candidates.get(0);
    }

    private Comparator<LivingEntity> comparator() {
        return switch (this.sort.getValue()) {
            case "Health" -> Comparator.comparingDouble(LivingEntity::getHealth);
            case "Hurt Time" -> Comparator.comparingInt((LivingEntity entity) -> -entity.hurtTime);
            default -> Comparator.comparingDouble(entity ->
                    AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox()));
        };
    }

    private boolean inRange(LivingEntity entity) {
        return !friendly(entity) && withinReach(entity, attackRange());
    }

    private boolean friendly(LivingEntity entity) {
        return teams.getValue() && allies.friendly(entity);
    }

    private boolean weaponReady() {
        if (ItemUtils.bowSelected(mc.player)) return false;
        var held = mc.player.getMainHandItem();
        return !weaponsOnly.getValue() || held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES)
                || held.is(ItemTags.SPEARS) || held.is(Items.MACE) || held.is(Items.TRIDENT);
    }

    private boolean withinReach(LivingEntity entity, double reach) {
        double distance = AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox());
        if (rotation.is("None")) return distance <= reach;
        return distance <= reach && AimUtil.withinReach(distance, reach, visiblePoint(entity, reach) != null,
                this.throughWalls.getValue(), this.wallsRange.getValue().doubleValue());
    }

    private double attackRange() {
        return this.range.getValue().doubleValue();
    }

    private double rotationRange() {
        return Math.max(attackRange(), this.rotationRange.getValue().doubleValue());
    }

    // Only refine the direction for the already selected target. A failed probe
    // must not change target order, attack eligibility or the block interaction.
    private float[] anglesFor(LivingEntity entity) {
        double reach = entity == target ? attackRange() : rotationRange();
        double wallReach = throughWalls.getValue() ? wallsRange.getValue() : 0D;
        float[] angles = new AuraAim(mc.player, entity, reach, wallReach)
                .find(exposedHitbox.getValue(), RotationManager.currentRotations);
        return angles != null ? angles : RotationUtil.getRotations(aimPoint(entity));
    }

    private Vec3 aimPoint(LivingEntity entity) {
        if (exposedHitbox.getValue()) {
            Vec3 point = visiblePoint(entity, entity == target ? attackRange() : rotationRange());
            if (point != null) return point;
        }
        return AimUtil.aimPoint(entity);
    }

    private Vec3 visiblePoint(LivingEntity entity, double reach) {
        Vec3 eye = mc.player.getEyePosition();
        AABB box = entity.getBoundingBox();
        Vec3 nearest = AimUtil.aimPoint(entity);
        if (clip(eye, nearest, ClipContext.Block.COLLIDER, box).getType() == HitResult.Type.MISS) return nearest;
        if (!exposedHitbox.getValue()) return null;
        return exposedPoint(eye, box, reach, point ->
                clip(eye, point, ClipContext.Block.COLLIDER, box).getType() == HitResult.Type.MISS);
    }

    public static Vec3 exposedPoint(Vec3 eye, AABB box, double reach, java.util.function.Predicate<Vec3> visible) {
        AABB inner = box.deflate(0.001D);
        Vec3 center = inner.getCenter();
        Vec3 best = null;
        double limit = reach * reach;
        double[] heights = {Math.clamp(eye.y, inner.minY, inner.maxY), center.y, inner.minY, inner.maxY};
        double[] depths = {center.z, inner.minZ, inner.maxZ};
        for (double x : new double[]{center.x, inner.minX, inner.maxX}) {
            for (double z : depths) {
                for (double y : heights) {
                    Vec3 point = new Vec3(x, y, z);
                    double distance = eye.distanceToSqr(point);
                    if (distance <= limit && visible.test(point)) {
                        limit = distance;
                        best = point;
                    }
                }
            }
        }
        return best;
    }

    private BlockHitResult clip(Vec3 eye, Vec3 end, ClipContext.Block mode, AABB targetBox) {
        if (!exposedHitbox.getValue()) return mc.level.clip(new ClipContext(eye, end, mode, ClipContext.Fluid.NONE, mc.player));
        return mc.level.clip(new ClipContext(eye, end, mode, ClipContext.Fluid.NONE, mc.player) {
            @Override
            public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
                // The opt-in path is only for a collision box that physically
                // crosses the block. A wall behind the entity remains opaque.
                if (targetBox.intersects(new AABB(pos))) return Shapes.empty();
                return super.getBlockShape(state, level, pos);
            }
        });
    }

    private float requestSpeed() {
        return this.rotation.is("Smooth") ? this.rotationSpeed.getValue() : 180.0F;
    }

    MovementCorrection correction() {
        return switch (this.moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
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
