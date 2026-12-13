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
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.player.RotationUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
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
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

public class KillAura extends Module {
    private static final long ATTACK_EPSILON = 15L;
    private static final int PREDICT_BLOCK_TICKS = 3;
    private static final int BLOCK_GAP_TICKS = 2;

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

    private final ModeValue autoBlock = new ModeValue("Auto Block", "Off", "Off", "Prediction")
            .withAlias("FullAB", "Prediction").withAlias("AB", "Prediction")
            .withAlias("LiquidBounce", "Prediction").withAlias("Grim FullAB", "Prediction");
    private final BoolValue requireRightClick = new BoolValue("Require Right Click", false, this::autoBlockMode);
    private final BoolValue prioritizeBlocking = new BoolValue("Block Before First Hit", true, this::autoBlockMode);
    private final BoolValue predictIncomingHit = new BoolValue("Predict Incoming Hit", false, this::autoBlockMode);
    private final NumberValue blockRange = new NumberValue("Block Range", 4.0F, 0.0F, 6.0F, 0.1F,
            this::autoBlockMode);

    private enum BlockAction {
        NONE, USE, RELEASE, ATTACK, ATTACK_USE
    }

    private LivingEntity target;
    private LivingEntity lastTarget;
    private float[] aimRotation;
    private long nextAttackAt;
    private boolean sprintPaused;
    private boolean sprintArmed;
    private int sprintTries;
    private boolean firstHit;

    private boolean blocking;
    private boolean hasBlockedSinceAttack;
    private boolean blockRecoveryPending;
    private boolean blockWindowUsed;
    private boolean blockWanted;
    private String fullMode;
    private LocalPlayer fullPlayer;
    private ClientLevel fullLevel;
    private InteractionHand fullHand;
    private ItemStack fullStack = ItemStack.EMPTY;
    private int fullSlot = -1;
    private boolean releasePacketAccepted;
    private boolean sendingFullAction;
    private boolean fullActionRejected;
    private boolean trackingAttack;
    private boolean attackPacketAccepted;
    private boolean combatPrepared;
    private boolean resumeBlockSprint;
    private int blockUntil;
    private int nextBlockTick;
    private Player predictedAttacker;
    private final java.util.Map<Integer, Integer> lastPlayerSwingTicks = new java.util.HashMap<>();

    public KillAura() {
        super("KillAura", Category.Combat);
        setDescription("Automatically attacks the closest valid target");
    }

    @Override
    public void onEnable() {
        clearFullBlock();
        this.target = null;
        this.lastTarget = null;
        this.aimRotation = null;
        this.nextAttackAt = 0;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = true;
    }

    @Override
    public void onDisable() {
        reset();
        clearFullBlock();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        this.combatPrepared = false;
        this.resumeBlockSprint = false;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null) {
            reset();
            return;
        }
        if (mc.player.isDeadOrDying() || mc.gui.screen() != null) {
            reset();
            return;
        }
        if (this.fullPlayer != null && (this.fullPlayer != mc.player || this.fullLevel != mc.level)) clearFullBlock();
        if (this.fullMode != null && !this.fullMode.equals(this.autoBlock.getValue())) {
            boolean wasBlocking = this.blocking;
            resetPrediction();
            stopAutoBlock();
            if (this.blocking) return;
            this.fullMode = null;
            if (wasBlocking) return;
        }

        this.sprintArmed = this.sprintPaused;
        this.sprintPaused = false;
        this.target = selectTarget(attackRange());
        if (this.target != this.lastTarget) {
            this.lastTarget = this.target;
            this.firstHit = true;
        }
        LivingEntity aimTarget = this.target != null ? this.target : selectTarget(rotationRange());
        if (aimTarget == null) {
            this.aimRotation = null;
            clearRequest();
        } else {
            this.aimRotation = RotationUtil.getRotations(AimUtil.aimPoint(aimTarget));
            boolean ready = attackReady(autoBlockMode(), pendingExtraAttack());
            instance.getRotationManager().request(this, this.aimRotation, requestSpeed(), correction(),
                    SmoothMode.LINEAR, ready ? Priority.COMBAT : Priority.MEDIUM);
        }
        this.combatPrepared = true;
    }

    @EventTarget
    @EventPriority(1100)
    public void onCombatUpdate(UpdateEvent event) {
        if (event.isCancelled() || !this.combatPrepared) return;
        this.combatPrepared = false;
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null
                || mc.player.isDeadOrDying() || mc.gui.screen() != null) return;
        if (!autoBlockMode() && this.blocking) return;
        if (autoBlockMode()) {
            this.resumeBlockSprint = mc.player.isSprinting() && !scaffoldBusy() && (this.blocking || this.target != null);
            updateFullAutoBlock();
        } else tryAttack();
    }

    public boolean autoBlockMode() {
        return this.autoBlock.is("Prediction");
    }

    public boolean ownsFullAutoBlock() {
        return isEnabled() && autoBlockMode();
    }

    public boolean shouldRenderSwordBlock() {
        return ownsFullAutoBlock() && this.blockWanted && mc.player != null && mc.level != null
                && mc.player.tickCount < this.blockUntil
                && mc.gui.screen() == null && mc.player.isAlive() && !mc.player.isPassenger()
                && (!this.requireRightClick.getValue() || mc.options.keyUse.isDown())
                && (!mc.player.isUsingItem() || mc.player.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK);
    }

    public boolean requiresBlockSlowdown() {
        return ownsFullAutoBlock() && this.blocking && this.fullPlayer == mc.player && this.fullLevel == mc.level
                && validFullBlockItem() && mc.player.isUsingItem() && mc.player.getUsedItemHand() == this.fullHand;
    }

    public boolean controlsBlockInput() {
        return requiresBlockSlowdown() && this.blockWanted && mc.player.tickCount < this.blockUntil
                && mc.gui.screen() == null && !mc.player.isDeadOrDying()
                && (!this.requireRightClick.getValue() || mc.options.keyUse.isDown());
    }

    public boolean shouldCancelUseInput() {
        if (!ownsFullAutoBlock() || mc.player == null || mc.level == null || mc.gui.screen() != null
                || mc.player.isDeadOrDying()) return false;
        if (this.requireRightClick.getValue() && !mc.options.keyUse.isDown()) return false;
        if (mc.player.isPassenger() || scaffoldBusy() || fullBlockHand() == null) return false;
        return this.blocking || this.blockWanted && mc.player.tickCount < this.blockUntil
                || this.requireRightClick.getValue() && canTakeIncomingDamage() && hasBlockTarget();
    }

    public float blockSlowdownMultiplier() {
        return this.fullStack.getOrDefault(DataComponents.USE_EFFECTS, UseEffects.DEFAULT).speedMultiplier();
    }

    private void updateFullAutoBlock() {
        this.fullMode = this.autoBlock.getValue();
        boolean wantsInput = !this.requireRightClick.getValue() || mc.options.keyUse.isDown();
        InteractionHand hand = fullBlockHand();
        boolean wanted = shouldAutoBlock(wantsInput && !mc.player.isPassenger());
        this.blockWanted = wanted;
        if (!wanted) this.blockRecoveryPending = false;
        NoSlow noSlow = getModule(NoSlow.class);
        if (noSlow != null && !noSlow.yieldForAutoBlock()) return;
        if (this.blocking && !validFullBlockItem()) {
            if (mc.player.isUsingItem() && mc.player.getUseItem().getUseAnimation() != ItemUseAnimation.BLOCK) forgetFullBlockUse();
            else stopAutoBlock();
            return;
        }
        if (this.blocking && !mc.player.isUsingItem()) forgetFullBlockUse();
        boolean nativeUsing = mc.player.isUsingItem() && mc.player.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK;
        boolean ownedUse = nativeUsing && hand != null && hand == mc.player.getUsedItemHand()
                && sameFullBlockItem(mc.player.getItemInHand(hand), mc.player.getUseItem());
        if (wanted && ownedUse && !this.blocking && (this.requireRightClick.getValue() || !mc.options.keyUse.isDown())) {
            rememberFullBlock(hand, mc.player.getItemInHand(hand));
            this.blocking = true;
            this.hasBlockedSinceAttack = true;
        }
        boolean otherItemInUse = mc.player.isUsingItem() && !this.blocking;
        wanted &= !otherItemInUse;
        this.blockWanted = wanted;
        if (!wanted && this.blocking) {
            if (!this.blockWindowUsed && !BlinkUtils.blinking) performFullAction(BlockAction.RELEASE, hand, () -> false);
            return;
        }
        Velocity extra = pendingExtraAttack();
        boolean ready = !otherItemInUse && ownsRotation() && attackReady(true, extra);
        if (!BlinkUtils.blinking && !ActionWindow.isUsed() && !mc.gameMode.isDestroying()) {
            BlockAction action = nextBlockAction(wanted, ready, hand != null, ownedUse);
            performFullAction(action, hand, () -> hit(extra));
        }
    }

    private BlockAction nextBlockAction(boolean wanted, boolean ready, boolean canBlock, boolean nativeUsing) {
        this.blockWanted = wanted;
        if (nativeUsing) this.hasBlockedSinceAttack = true;
        if (this.blockWindowUsed) return BlockAction.NONE;
        if (!wanted) {
            this.blockRecoveryPending = false;
            return this.blocking ? BlockAction.RELEASE : ready ? BlockAction.ATTACK : BlockAction.NONE;
        }
        if (canBlock && (this.blockRecoveryPending || this.prioritizeBlocking.getValue() && !this.hasBlockedSinceAttack)) return BlockAction.USE;
        if (ready) return canBlock ? BlockAction.ATTACK_USE : BlockAction.ATTACK;
        return canBlock && !this.blocking ? BlockAction.USE : BlockAction.NONE;
    }

    private void completeBlockAction(BlockAction action) {
        if (action == BlockAction.NONE) return;
        this.blockWindowUsed = true;
        switch (action) {
            case USE, ATTACK_USE -> {
                this.blocking = true;
                this.hasBlockedSinceAttack = true;
                this.blockRecoveryPending = false;
            }
            case RELEASE -> invalidateBlock();
            case ATTACK -> this.hasBlockedSinceAttack = false;
            default -> {
            }
        }
    }

    private void endBlockTick() {
        this.blockWindowUsed = false;
    }

    private void invalidateBlock() {
        this.blocking = false;
        this.hasBlockedSinceAttack = false;
        this.blockRecoveryPending = false;
    }

    private void performFullAction(BlockAction action, InteractionHand hand, BooleanSupplier attack) {
        if (action == BlockAction.NONE || !ActionWindow.tryUse()) return;
        boolean resume = (action == BlockAction.ATTACK_USE && this.blocking) || this.blockRecoveryPending;
        InteractionHand blockHand = resume && this.fullHand != null ? this.fullHand : hand;
        this.sendingFullAction = true;
        this.fullActionRejected = false;
        this.attackPacketAccepted = false;
        try {
            if (executeFullAction(action, () -> useFullBlock(blockHand, resume),
                    () -> releaseForAction(action), attack) && !this.fullActionRejected) {
                completeBlockAction(action);
            }
        } finally {
            this.sendingFullAction = false;
        }
    }

    private boolean releaseForAction(BlockAction action) {
        if (action != BlockAction.RELEASE) return releaseFullBlock();
        stopAutoBlock();
        return !this.blocking;
    }

    private boolean executeFullAction(BlockAction action, BooleanSupplier use, BooleanSupplier release, BooleanSupplier attack) {
        return switch (action) {
            case USE -> use.getAsBoolean();
            case RELEASE -> release.getAsBoolean();
            case ATTACK -> attack.getAsBoolean();
            case ATTACK_USE -> {
                if (this.blocking && !release.getAsBoolean()) yield false;
                if (attack.getAsBoolean()) this.hasBlockedSinceAttack = false;
                this.fullActionRejected = false;
                if (!use.getAsBoolean()) {
                    if (!this.blocking) invalidateBlock();
                    this.blockRecoveryPending = this.blockWanted;
                    yield false;
                }
                yield true;
            }
            default -> false;
        };
    }

    private InteractionHand fullBlockHand() {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (!stack.isEmpty() && stack.getUseAnimation() == ItemUseAnimation.BLOCK
                    && stack.isItemEnabled(mc.level.enabledFeatures())
                    && !mc.player.getCooldowns().isOnCooldown(stack)) return hand;
        }
        return null;
    }

    private boolean useFullBlock(InteractionHand expected, boolean resume) {
        if (expected == null || mc.getConnection() == null) return false;
        this.fullActionRejected = false;
        if (mc.player.isUsingItem()) return rememberNativeBlockUse(expected);
        RotationManager rotations = instance.getRotationManager();
        float yaw = RotationManager.toSentYaw(rotations.isActive() ? RotationManager.currentRotations[0] : mc.player.getYRot());
        float pitch = rotations.isActive() ? RotationManager.currentRotations[1] : mc.player.getXRot();
        if (resume) {
            // Resume the blocking hand directly so the crosshair cannot redirect use to an entity or block.
            ItemStack stack = mc.player.getItemInHand(expected);
            if (stack.getUseAnimation() != ItemUseAnimation.BLOCK || mc.player.getCooldowns().isOnCooldown(stack)
                    || !stack.isItemEnabled(mc.level.enabledFeatures())) return false;
            useBlockItem(expected, yaw, pitch);
            return !this.fullActionRejected && rememberNativeBlockUse(expected);
        }
        if (useBlockPath(expected, yaw, pitch, blockUseHitResult(yaw, pitch))) return true;
        if (this.fullActionRejected) return false;
        if (mc.player.isUsingItem()) return rememberNativeBlockUse(expected);
        return false;
    }

    private HitResult blockUseHitResult(float yaw, float pitch) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 direction = Vec3.directionFromRotation(pitch, yaw);
        BlockHitResult block = mc.level.clip(new ClipContext(eye, eye.add(direction.scale(mc.player.blockInteractionRange())),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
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

    private boolean useBlockPath(InteractionHand expected, float yaw, float pitch, HitResult hit) {
        InteractionHand[] hands = InteractionHand.values();
        for (InteractionHand hand : hands) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (!stack.isItemEnabled(mc.level.enabledFeatures())) return false;
            if (hit instanceof EntityHitResult entityHit) {
                if (!mc.level.getWorldBorder().isWithinBounds(entityHit.getEntity().blockPosition())) return false;
                var result = mc.gameMode.interact(mc.player, entityHit.getEntity(), entityHit, hand);
                if (this.fullActionRejected || result instanceof InteractionResult.Success) return false;
            } else if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
                var result = mc.gameMode.useItemOn(mc.player, hand, blockHit);
                if (this.fullActionRejected || result instanceof InteractionResult.Success || result instanceof InteractionResult.Fail) return false;
            }
            var result = useBlockItem(hand, yaw, pitch);
            if (this.fullActionRejected) return false;
            if (result instanceof InteractionResult.Success) {
                if (acceptsBlockUse(result, hand, expected, mc.player.isUsingItem()) && rememberNativeBlockUse(expected)) return true;
                return false;
            }
        }
        return false;
    }

    private InteractionResult useBlockItem(InteractionHand hand, float yaw, float pitch) {
        float previousYaw = mc.player.getYRot();
        float previousPitch = mc.player.getXRot();
        try {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            InteractionResult result = EntityUtil.interactItem(mc.player, hand, yaw, pitch);
            if (!this.fullActionRejected && result instanceof InteractionResult.Success) mc.gameRenderer.itemInHandRenderer.itemUsed(hand);
            return result;
        } finally {
            mc.player.setYRot(previousYaw);
            mc.player.setXRot(previousPitch);
        }
    }

    private static boolean acceptsBlockUse(InteractionResult result, InteractionHand attempted, InteractionHand expected, boolean using) {
        return result instanceof InteractionResult.Success && attempted == expected && using;
    }

    private boolean rememberNativeBlockUse(InteractionHand expected) {
        if (!mc.player.isUsingItem() || mc.player.getUsedItemHand() != expected
                || mc.player.getUseItem().getUseAnimation() != ItemUseAnimation.BLOCK) return false;
        rememberFullBlock(expected, mc.player.getItemInHand(expected));
        this.hasBlockedSinceAttack = true;
        return true;
    }

    private void rememberFullBlock(InteractionHand hand, ItemStack stack) {
        this.fullPlayer = mc.player;
        this.fullLevel = mc.level;
        this.fullHand = hand;
        this.fullStack = stack.copy();
        this.fullSlot = mc.player.getInventory().getSelectedSlot();
    }

    private static boolean sameFullBlockItem(ItemStack current, ItemStack previous) {
        if (current.isEmpty() || previous.isEmpty() || !ItemStack.isSameItem(current, previous)) return false;
        ItemStack left = current.copy();
        ItemStack right = previous.copy();
        left.remove(DataComponents.DAMAGE);
        right.remove(DataComponents.DAMAGE);
        return ItemStack.isSameItemSameComponents(left, right);
    }

    private boolean validFullBlockItem() {
        if (mc.player == null || this.fullHand == null) return false;
        ItemStack stack = mc.player.getItemInHand(this.fullHand);
        return (this.fullHand == InteractionHand.OFF_HAND || mc.player.getInventory().getSelectedSlot() == this.fullSlot)
                && sameFullBlockItem(stack, this.fullStack) && stack.getUseAnimation() == ItemUseAnimation.BLOCK
                && !mc.player.getCooldowns().isOnCooldown(stack)
                && (!mc.player.isUsingItem() || mc.player.getUsedItemHand() == this.fullHand);
    }

    private boolean releaseFullBlock() {
        boolean wasSending = this.sendingFullAction;
        this.sendingFullAction = true;
        this.fullActionRejected = false;
        this.releasePacketAccepted = false;
        try {
            if (this.blocking && this.fullPlayer == mc.player && this.fullLevel == mc.level
                    && mc.getConnection() != null && mc.gameMode != null) {
                mc.gameMode.releaseUsingItem(mc.player);
                if (isEnabled() && !this.releasePacketAccepted) {
                    if (!mc.player.isUsingItem() && this.fullHand != null
                            && sameFullBlockItem(mc.player.getItemInHand(this.fullHand), this.fullStack)) mc.player.startUsingItem(this.fullHand);
                    this.fullActionRejected = true;
                    return false;
                }
            }
            this.fullActionRejected = false;
            forgetFullBlockUse();
            return true;
        } finally {
            this.sendingFullAction = wasSending;
        }
    }

    private void forgetFullBlockUse() {
        invalidateBlock();
        this.fullHand = null;
        this.fullStack = ItemStack.EMPTY;
        this.fullSlot = -1;
    }

    private void stopAutoBlock() {
        if (!this.requireRightClick.getValue() && mc.player != null && mc.options.keyUse.isDown() && mc.player.isUsingItem()
                && mc.player.getUsedItemHand() == this.fullHand) {
            forgetFullBlockUse();
        } else if (!releaseFullBlock()) return;
        this.blockWanted = false;
    }

    private void clearFullBlock() {
        this.resumeBlockSprint = false;
        forgetFullBlockUse();
        this.blockWindowUsed = false;
        this.blockWanted = false;
        this.fullMode = null;
        this.fullPlayer = null;
        this.fullLevel = null;
        this.sendingFullAction = false;
        this.fullActionRejected = false;
        this.releasePacketAccepted = false;
        this.trackingAttack = false;
        this.attackPacketAccepted = false;
        this.combatPrepared = false;
        resetPrediction();
    }

    private void resetPrediction() {
        this.blockUntil = 0;
        this.nextBlockTick = 0;
        this.predictedAttacker = null;
        this.blockWanted = false;
        this.blockRecoveryPending = false;
        this.lastPlayerSwingTicks.clear();
    }

    private boolean shouldAutoBlock(boolean allowed) {
        int tick = mc.player.tickCount;
        boolean predict = this.predictIncomingHit.getValue();
        Player swing = predict ? newIncomingSwing() : null;
        if (!predict) this.lastPlayerSwingTicks.clear();
        boolean eligible = allowed && !scaffoldBusy() && canTakeIncomingDamage();
        boolean threat = eligible && (predict ? this.predictedAttacker != null && isNearbyThreat(this.predictedAttacker)
                && isLookingAtLocalPlayer(this.predictedAttacker) : hasBlockTarget());
        if (this.blockUntil != 0) {
            // A second swing must not extend a running window, even with several opponents.
            if (tick < this.blockUntil && threat && predict == (this.predictedAttacker != null)) return true;
            this.blockUntil = 0;
            this.predictedAttacker = null;
            this.nextBlockTick = tick + BLOCK_GAP_TICKS;
            return false;
        }
        if (!eligible || tick < this.nextBlockTick || this.blocking || (predict ? swing == null : !threat)) return false;
        this.predictedAttacker = swing;
        this.blockUntil = tick + PREDICT_BLOCK_TICKS;
        return true;
    }

    private boolean hasBlockTarget() {
        double maxDistance = this.blockRange.getValue().doubleValue();
        AABB area = mc.player.getBoundingBox().inflate(maxDistance);
        for (LivingEntity entity : mc.level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != mc.player && EntityUtil.isSelected(entity)
                        && (!this.playersOnly.getValue() || entity instanceof Player))) {
            if (!mc.player.isAlliedTo(entity) && mc.player.hasLineOfSight(entity)
                    && AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox()) <= maxDistance) return true;
        }
        return false;
    }

    private boolean isNearbyThreat(Player player) {
        return player != mc.player && player.level() == mc.level && !player.isRemoved()
                && EntityUtil.isSelected(player) && !mc.player.isAlliedTo(player)
                && AimUtil.distanceToReachBox(player.getEyePosition(), mc.player.getBoundingBox()) <= this.blockRange.getValue()
                && player.hasLineOfSight(mc.player);
    }

    private Player newIncomingSwing() {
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
        if (mc.player == null || this.target == null || !this.target.isAlive() || !inRange(this.target)) return false;
        if (mc.player.isUsingItem() && !this.blocking) return false;
        // A queued hit only overrides the normal attack cadence.
        if (extra != null) return true;
        if (!attackDue(System.currentTimeMillis())) return false;
        if (!autoBlocking && mc.player.getAttackStrengthScale(0.5F) < 1.0F) return false;
        return this.firstHit || !this.keepSprintMode.is("Legit") || this.target.hurtTime <= 2;
    }

    private boolean attackDue(long now) {
        return now + ATTACK_EPSILON >= this.nextAttackAt;
    }

    private void scheduleNextAttack(long now, long interval) {
        long base = this.nextAttackAt > 0L && now - this.nextAttackAt <= 50L ? this.nextAttackAt : now;
        this.nextAttackAt = base + interval;
    }

    private boolean ownsRotation() {
        return instance.getRotationManager().isActiveFor(this);
    }

    private void tryAttack() {
        if (!ownsRotation()) return;
        Velocity extra = pendingExtraAttack();
        if (this.blockWindowUsed || !attackReady(false, extra)) return;
        if (extra == null && !this.firstHit && pauseSprint()) return;
        if (!ActionWindow.tryUse()) return;
        hit(extra);
    }

    @EventTarget
    @EventPriority(1000)
    public void onMoveInput(MoveInputEvent event) {
        if (this.resumeBlockSprint && autoBlockMode() && mc.player != null && mc.gui.screen() == null
                && event.getForward() > 0F && !event.isSneaking() && !mc.player.horizontalCollision
                && (!mc.player.isUsingItem() || requiresBlockSlowdown())) event.setSprint(true);
        if (this.sprintPaused && this.keepSprintMode.is("Grim")) event.setSprint(false);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        clearFullBlock();
        this.target = null;
        this.lastTarget = null;
        this.aimRotation = null;
        this.nextAttackAt = 0;
        clearRequest();
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onFullBlockPacket(PacketEvent event) {
        if (event.getType() != PacketEvent.Type.Send) return;
        if (this.trackingAttack && event.getPacket() instanceof ServerboundAttackPacket) {
            this.attackPacketAccepted = !event.isCancelled();
        }
        if (this.sendingFullAction && event.getPacket() instanceof ServerboundPlayerActionPacket action
                && action.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
            this.releasePacketAccepted = !event.isCancelled();
        }
        if (event.isCancelled()) {
            if (this.sendingFullAction && (event.getPacket() instanceof ServerboundAttackPacket
                    || event.getPacket() instanceof ServerboundInteractPacket
                    || event.getPacket() instanceof ServerboundUseItemPacket
                    || event.getPacket() instanceof ServerboundUseItemOnPacket
                    || event.getPacket() instanceof ServerboundPlayerActionPacket
                    || event.getPacket() instanceof ServerboundSetCarriedItemPacket)) this.fullActionRejected = true;
            return;
        }
        var packet = event.getPacket();
        if (packet instanceof ServerboundClientTickEndPacket) {
            endBlockTick();
            return;
        }
        if (!autoBlockMode() && this.fullMode == null) return;
        if (packet instanceof ServerboundAttackPacket || packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundPlayerActionPacket || packet instanceof ServerboundSetCarriedItemPacket) {
            this.blockWindowUsed = true;
        }
        if (this.sendingFullAction) return;
        boolean released = packet instanceof ServerboundPlayerActionPacket action
                && action.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM;
        boolean swapped = packet instanceof ServerboundSetCarriedItemPacket && this.fullHand == InteractionHand.MAIN_HAND;
        boolean swappedHands = packet instanceof ServerboundPlayerActionPacket action
                && action.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND;
        if (released || swapped || swappedHands) {
            if (this.fullPlayer != null && this.fullPlayer == mc.player && mc.player != null && mc.player.isUsingItem()
                    && mc.player.getUsedItemHand() == this.fullHand) mc.player.stopUsingItem();
            forgetFullBlockUse();
        }
    }

    private void reset() {
        resetPrediction();
        stopAutoBlock();
        if (!this.blocking) this.fullMode = null;
        this.target = null;
        this.aimRotation = null;
        this.sprintPaused = false;
        this.sprintArmed = false;
        this.sprintTries = 0;
        clearRequest();
    }

    private boolean hit(Velocity extra) {
        if (mc.player == null || mc.gameMode == null || mc.getConnection() == null || this.target == null) return false;
        if (!ActionWindow.tryClaimAttack()) return false;
        this.trackingAttack = true;
        this.attackPacketAccepted = false;
        try {
            mc.gameMode.attack(mc.player, this.target);
        } finally {
            this.trackingAttack = false;
        }
        if (!this.attackPacketAccepted) return false;
        if (extra != null) extra.onExtraAttackAccepted();
        if (this.swing.getValue()) mc.player.swing(InteractionHand.MAIN_HAND);
        this.sprintArmed = false;
        this.sprintTries = 0;
        this.firstHit = false;
        this.hasBlockedSinceAttack = false;
        if (extra == null) scheduleNextAttack(System.currentTimeMillis(), clickInterval());
        return true;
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

        candidates.removeIf(entity -> !withinReach(entity, reach));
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
        return withinReach(entity, attackRange());
    }

    private boolean withinReach(LivingEntity entity, double reach) {
        double distance = AimUtil.distanceToReachBox(mc.player.getEyePosition(), entity.getBoundingBox());
        return distance <= reach && AimUtil.withinReach(distance, reach, visible(entity),
                this.throughWalls.getValue(), this.wallsRange.getValue().doubleValue());
    }

    private double attackRange() {
        return this.range.getValue().doubleValue();
    }

    private double rotationRange() {
        return Math.max(attackRange(), this.rotationRange.getValue().doubleValue());
    }

    private boolean visible(LivingEntity entity) {
        Vec3 eye = mc.player != null ? mc.player.getEyePosition() : null;
        Vec3 point = AimUtil.aimPoint(entity);

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.MISS;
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
