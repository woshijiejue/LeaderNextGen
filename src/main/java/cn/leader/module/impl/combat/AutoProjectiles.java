package cn.leader.module.impl.combat;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.autoprojectiles.ProjectileIntercept;
import cn.leader.module.impl.combat.autoprojectiles.ProjectilePrediction;
import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.player.AntiBot;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.player.RotationUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

public final class AutoProjectiles extends Module {
    // ThrowableProjectile applies air drag before its first move.
    private static final double THROW_DRAG = 0.99D;
    private static final ProjectileIntercept.Flight THROWN =
            new ProjectileIntercept.Flight(1.5D * THROW_DRAG, THROW_DRAG, 0.03D * THROW_DRAG, 0D);
    private static final ProjectileIntercept.Flight HOOK = new ProjectileIntercept.Flight(0.6D, 0.92D, 0.03D, 0.30D, 0.5D);
    private static final ProjectileIntercept.Flight LEGACY_THROWN = ProjectileIntercept.Flight.legacy(false);
    private static final ProjectileIntercept.Flight LEGACY_HOOK = ProjectileIntercept.Flight.legacy(true);
    private static final double[] AIM_HEIGHTS = {0.5D, 0.78D, 0.25D};

    private final NumberValue minRange = new NumberValue("Min Range", 5F, 3F, 20F, 0.5F);
    private final NumberValue maxRange = new NumberValue("Max Range", 8F, 3F, 20F, 0.5F);
    private final ModeValue targetMode = new ModeValue("Target", "Nearest", "Nearest", "KillAura", "Health", "FOV");
    private final BoolValue auraFallback = new BoolValue("KillAura Fallback", true, () -> targetMode.is("KillAura"));
    private final NumberValue fov = new NumberValue("FOV", 90F, 10F, 180F, 5F);
    private final BoolValue teams = new BoolValue("Teams", true);
    private final BoolValue botCheck = new BoolValue("Bot Check", true);
    private final BoolValue prediction = new BoolValue("Prediction", true);
    private final BoolValue latencyCompensation = new BoolValue("Latency Compensation", true, prediction::getValue);
    private final NumberValue maxLatency = new NumberValue("Max Latency Ms", 1000F, 0F, 1500F, 50F,
            () -> prediction.getValue() && latencyCompensation.getValue());
    private final NumberValue pingOverride = new NumberValue("Ping Override Ms", 0F, 0F, 1500F, 10F,
            () -> prediction.getValue() && latencyCompensation.getValue());
    private final BoolValue accurate = new BoolValue("Accuracy Check", true, prediction::getValue);
    private final BoolValue legacy = new BoolValue("Via 1.8.9", true);
    private final NumberValue predictionFactor = new NumberValue("Prediction Factor", 1F, 0F, 3F, 0.1F, prediction::getValue);
    private final BoolValue useRotations = new BoolValue("Use Rotations", true);
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", useRotations::getValue,
            "Silent", "Strict", "None");
    private final BoolValue smartDelay = new BoolValue("Smart Delay", false);
    private final NumberValue throwDelay = new NumberValue("Throw Delay Ticks", 3F, 1F, 20F, 1F, () -> !smartDelay.getValue());
    private final BoolValue rod = new BoolValue("Rod", true);
    private final BoolValue rodCombo = new BoolValue("Rod Combo", true, () -> rod.getValue() && legacy.getValue());
    private final NumberValue rodMinRange = new NumberValue("Rod Min Range", 3.5F, 3F, 8F, 0.1F, this::comboEnabled);

    private Cast pending;
    private RodCast castRod;
    private Player tracked;
    private Player meleeTarget;
    private int followUpUntil;
    private final ProjectileIntercept.Track track = new ProjectileIntercept.Track();
    private final ProjectilePrediction.Latency latency = new ProjectilePrediction.Latency();
    private int nextThrowTick;
    private int nextRodTick;
    private LocalPlayer sampledShooter;
    private Vec3 lastShooterPosition = Vec3.ZERO;
    private int lastShooterTick;

    private record Launch(Vec3 origin, Vec3 inherited) {}

    private record Cast(Player target, int slot, boolean rod, ProjectileIntercept.Aim shot,
                        ProjectileIntercept.Aim look, boolean rotate) {}

    private static final class RodCast {
        final LocalPlayer player;
        final Player target;
        final int slot, previousSlot;
        final Vec3 forward;
        final boolean swapBack;
        final int expires;
        final int started;
        final double flightTicks, roundTripTicks, jitterTicks;
        FishingHook hook;
        int missedFor;
        boolean reelRequested;

        RodCast(LocalPlayer player, Cast cast, int previousSlot, boolean swapBack,
                double roundTripTicks, double jitterTicks) {
            this.player = player;
            target = cast.target();
            slot = cast.slot();
            this.previousSlot = previousSlot;
            forward = Vec3.directionFromRotation(0F, cast.shot().yaw());
            this.swapBack = swapBack;
            started = player.tickCount;
            flightTicks = cast.shot().ticks();
            this.roundTripTicks = roundTripTicks;
            this.jitterTicks = jitterTicks;
            // Only a watchdog for missing entity updates, not a flight timer.
            expires = started + Math.max(40, (int) Math.ceil(flightTicks + roundTripTicks + jitterTicks + 12D));
        }

        boolean ownsSlot(LocalPlayer current) {
            return player == current && player.getInventory().getSelectedSlot() == slot
                    && player.getMainHandItem().is(Items.FISHING_ROD);
        }
    }

    public AutoProjectiles() {
        super("AutoProjectiles", Category.Combat);
        setDescription("Throw eggs, snowballs or a fishing hook at a predicted position");
    }

    // Restore a borrowed weapon before KillAura evaluates its weapon and range.
    @EventTarget
    @EventPriority(5)
    public void onRodReturn(UpdateEvent event) {
        RodCast active = castRod;
        LocalPlayer player = mc.player;
        if (active == null || player == null || event.isCancelled() || Velocity.ownsActions()) return;
        if (!active.ownsSlot(player) || !rod.getValue()) {
            finishRod();
            return;
        }
        FishingHook hook = player.fishing;
        if (active.hook != null && (hook == null || hook.isRemoved())) {
            nextRodTick = player.tickCount + 1;
            finishRod();
            return;
        }
        if (!active.swapBack) return;
        int elapsed = player.tickCount - active.started;
        boolean hooked = hook != null && hook.getPlayerOwner() == player && hook.getHookedIn() != null;
        // If the gap closed earlier than predicted, give the sword back on
        // the first melee tick even if that means abandoning this cast.
        boolean melee = active.target.isAlive() && active.target.level() == mc.level
                && inMeleeReach(player, active.target);
        if (!hooked && !melee && elapsed < ProjectilePrediction.swapTicks(active.flightTicks, active.jitterTicks)) return;
        // A delayed spawn can still arrive after switching away. Do not mistake
        // that old bobber for the next cast, or toggle the rod before it arrives.
        nextRodTick = player.tickCount + 1;
        if (hook == null) {
            int expectedSpawn = active.started + (int) Math.ceil(active.roundTripTicks + active.jitterTicks);
            nextRodTick = Math.max(nextRodTick, expectedSpawn + 1);
        }
        finishRod();
        if (mc.gameMode != null) ((MultiPlayerGameModeAccessor) mc.gameMode).callSyncSelectedSlot();
    }

    @EventTarget
    @EventPriority(90)
    public void onUpdate(UpdateEvent event) {
        if (Velocity.ownsActions()) {
            pending = null;
            stopTracking();
            return;
        }
        if (getModule(Scaffold.class).isEnabled() || auraBlocking()) {
            pauseForScaffold();
            return;
        }
        pending = null;
        var rotations = instance.getRotationManager();
        LocalPlayer player = mc.player;
        if (event.isCancelled() || player == null || mc.level == null || !canUse(player)) {
            stopTracking();
            return;
        }
        Vec3 movement = sampleShooterMovement(player);
        sampleLatency(player);
        Inventory inventory = player.getInventory();
        int slot = projectileSlot(player, inventory);
        if (slot < 0 && (!rod.getValue() || player.fishing == null && player.tickCount >= nextRodTick)) {
            stopTracking();
            return;
        }

        boolean combo = comboEnabled() && (castRod != null || slot < 0 || inventory.getItem(slot).is(Items.FISHING_ROD));
        Player target = pickTarget(combo);
        if (target == null) {
            // Collect a speed estimate on approach, without aiming or using an
            // item until all configured range, FOV and target checks pass.
            Player nearby = prediction.getValue() ? observationTarget(player) : null;
            if (nearby != null) {
                track(nearby, player.tickCount);
                rotations.clearRequest(this);
            } else stopTracking();
            return;
        }
        boolean acquiring = tracked != target;
        track(target, player.tickCount);
        if (slot < 0 || castRod != null || combo && keepWeapon(player, target, movement)) {
            rotations.clearRequest(this);
            return;
        }
        ItemStack stack = inventory.getItem(slot);
        boolean castingRod = stack.is(Items.FISHING_ROD);
        boolean rotate = useRotations.getValue();
        boolean sampling = acquiring && prediction.getValue() && predictionFactor.getValue() > 0F
                && track.position().subtract(target.position()).horizontalDistanceSqr() > 0.01D;
        boolean ready = !sampling && (castingRod || player.tickCount >= nextThrowTick)
                && usableProjectile(player, stack) && !ActionWindow.attackedThisWindow()
                && !ActionWindow.releasedThisWindow();
        if (!rotate) {
            rotations.clearRequest(this);
            if (!ready) return;
        }
        Launch launch = legacy.getValue() ? legacyLaunch(player.getEyePosition())
                : new Launch(player.getEyePosition().add(0D, castingRod ? 0D : -0.10D, 0D),
                castingRod ? Vec3.ZERO : movement.multiply(1D, player.onGround() ? 0D : 1D, 1D).scale(THROW_DRAG));
        boolean precise = prediction.getValue() && predictionFactor.getValue() > 0F && accurate.getValue();
        // One round trip spans reception of the target position and arrival of the throw.
        double rtt = compensatedTicks();
        double lead = ProjectilePrediction.leadTicks(rtt, track.age(), legacy.getValue());
        var offsets = predictOffsets(target, prediction.getValue() ? predictionFactor.getValue() : 0D);
        var aim = findAim(player, target, castingRod, launch, offsets, lead);
        if (precise && aim != null && (!track.predictable(launch.origin(), (aim.ticks() + lead) * predictionFactor.getValue())
                || !track.confident((aim.ticks() + lead) * predictionFactor.getValue(),
                rtt > 0D ? latency.jitterTicks() : 0D, target.getBbWidth() * 0.5D)
                || target.isInWater() || target.isInLava() || target.isFallFlying() || target.isPassenger()
                || target.onClimbable() || target.hasEffect(MobEffects.LEVITATION))) {
            ready = false;
        }
        // Legacy zero-damage impacts during hurt resistance do not interrupt a combo.
        if ((smartDelay.getValue() || combo) && legacy.getValue() && aim != null
                && target.hurtTime > aim.ticks() + rtt + 1D) ready = false;
        // Prepare the look for the next tick without replacing this tick's flight estimate.
        boolean prime = legacy.getValue() && rotate && prediction.getValue() && predictionFactor.getValue() > 0F
                && (movement.lengthSqr() > 1.0E-6D || !track.stationary());
        var look = prime ? findAim(player, target, castingRod,
                legacyLaunch(player.getEyePosition().add(movement)), offsets, lead + 1D) : aim;
        if (look == null) look = aim;
        if (rotate) {
            // Refresh before keyboard input even on cooldown. A blocked arc permits tracking only.
            float[] angles = look == null ? RotationUtil.getRotations(target.getBoundingBox().getCenter())
                    : new float[]{look.yaw(), look.pitch()};
            rotations.request(this, angles, 180F, correction(), SmoothMode.LINEAR, ready && aim != null ? Priority.PROJECTILE : Priority.LOW);
        }
        if (!ready || aim == null || look == null || (!rotate && !aligned(player.getYRot(), player.getXRot(), aim, 2F))) return;
        var shot = legacy.getValue() ? legacyShot(player, target, castingRod, launch, aim, precise, offsets, lead) : aim;
        if (shot != null) pending = new Cast(target, slot, castingRod, shot, look, rotate);
    }

    private void stopTracking() {
        tracked = null;
        instance.getRotationManager().clearRequest(this);
    }

    public void pauseForScaffold() {
        pending = null;
        sampledShooter = null;
        stopTracking();
        // Return a borrowed rod slot only if it is still selected. Never reel in here.
        finishRod();
    }

    private MovementCorrection correction() {
        return switch (moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

    private static Launch legacyLaunch(Vec3 eye) {
        return new Launch(eye.add(0D, -0.1D, 0D), Vec3.ZERO);
    }

    @EventTarget
    @EventPriority(1002)
    public void onMotion(MotionEvent event) {
        if (Velocity.ownsActions()) return;
        if (event.isPre()) handleCast(event);
    }

    private void handleCast(MotionEvent event) {
        Cast cast = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled()) return;
        if (auraBlocking() || getModule(Scaffold.class).isEnabled()) {
            pauseForScaffold();
            return;
        }
        if (castRod != null) {
            updateRod(player, event.getYaw(), event.getPitch());
            return;
        }
        if (cast == null || !canUse(player) || !canThrowAt(cast)) return;
        var rotations = instance.getRotationManager();
        if (cast.rotate() ? !rotations.isActiveFor(this) : rotations.isActive()) return;
        if (!aligned(event.getYaw(), event.getPitch(), cast.look(), cast.rotate() ? 0.6F : 2F)) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (!ActionWindow.tryUse()) return;
        throwCast(event, cast);
    }

    // The legacy use packet carries no angles. Check where the last movement
    // rotation actually lands, measured in blocks rather than a fixed angle.
    private ProjectileIntercept.Aim legacyShot(LocalPlayer player, Player target, boolean rod, Launch launch,
                                                ProjectileIntercept.Aim aim, boolean precise, Vec3[] offsets, double lead) {
        float[] sent = instance.getRotationManager().getServerRotation();
        var flight = rod ? LEGACY_HOOK : LEGACY_THROWN;
        Vec3 forward = Vec3.directionFromRotation(0F, sent[0]);
        Vec3 start = launch.origin().add(-forward.z * flight.sideOffset(), 0D, forward.x * flight.sideOffset());
        Vec3 velocity = Vec3.directionFromRotation(sent[1], sent[0]).scale(flight.speed());
        Vec3 expected = flight.position(aim.start(), aim.launch(), aim.ticks());
        Vec3 miss = flight.position(start, velocity, aim.ticks()).subtract(expected);
        double tolerance = precise ? 0.28D : 0.52D;
        if (miss.horizontalDistanceSqr() > tolerance * tolerance || Math.abs(miss.y) >= 0.65D) return null;
        var shot = new ProjectileIntercept.Aim(sent[0], sent[1], aim.ticks(), start, velocity);
        double factor = prediction.getValue() ? predictionFactor.getValue() : 0D;
        return clearPath(player, flight, shot) && clearEntities(player, target, flight, shot, offsets, lead, factor)
                ? shot : null;
    }

    private void throwCast(MotionEvent event, Cast cast) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled() || !canUse(player) || !canThrowAt(cast)
                || !aligned(event.getYaw(), event.getPitch(), cast.look(), cast.rotate() ? 0.6F : 2F)) return;
        Inventory inventory = player.getInventory();
        ItemStack stack = inventory.getItem(cast.slot());
        if (!usableProjectile(player, stack) || stack.is(Items.FISHING_ROD) != cast.rod()) return;
        int previous = inventory.getSelectedSlot();
        boolean swapBack = comboEnabled() && previous != cast.slot()
                && !inventory.getItem(previous).is(Items.FISHING_ROD);
        inventory.setSelectedSlot(cast.slot());
        try {
            if (!useItem(player, event.getYaw(), event.getPitch())) return;
            if (cast.rod()) {
                castRod = new RodCast(player, cast, previous, swapBack,
                        networkTicks(), latency.jitterTicks());
            } else {
                int delay = smartDelay.getValue() ? Math.clamp((int) Math.ceil(cast.shot().ticks() * 0.45D), 1, 12)
                        : throwDelay.getValue().intValue();
                nextThrowTick = player.tickCount + delay;
            }
        } finally {
            if (castRod == null && inventory.getSelectedSlot() == cast.slot()) inventory.setSelectedSlot(previous);
        }
    }

    private void updateRod(LocalPlayer player, float yaw, float pitch) {
        RodCast active = castRod;
        if (!active.ownsSlot(player) || !rod.getValue() || !canUse(player)) {
            finishRod();
            return;
        }

        var hook = player.fishing;
        if (hook == null || hook.isRemoved()) {
            if (player.tickCount >= active.expires) finishRod();
            return;
        }
        if (hook.getPlayerOwner() != player || active.hook != null && hook != active.hook) {
            finishRod();
            return;
        }
        active.hook = hook;
        if (active.swapBack) return;
        // Keep the original cast target even if the target selector changed.
        Vec3 targetPosition = active.target.isInterpolating() ? active.target.getInterpolation().position() : active.target.position();
        AABB targetBox = active.target.getBoundingBox().move(targetPosition.subtract(active.target.position()));
        boolean missed = hook.onGround() || hook.horizontalCollision || hook.isInWater()
                || ProjectileIntercept.pastTarget(active.forward, hook.position(), targetBox);
        active.missedFor = missed ? active.missedFor + 1 : 0;
        active.reelRequested |= ProjectilePrediction.reelReady(player.tickCount - active.started, active.flightTicks,
                active.roundTripTicks, active.jitterTicks, active.missedFor, hook.getHookedIn() != null,
                !active.target.isAlive() || active.target.isRemoved() || active.target.level() != mc.level,
                player.tickCount >= active.expires);
        if (!active.reelRequested || player.getCooldowns().isOnCooldown(player.getMainHandItem())) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (!ActionWindow.tryUse()) return;
        if (useItem(player, yaw, pitch)) finishRod();
    }

    private void finishRod() {
        RodCast active = castRod;
        castRod = null;
        if (active != null && active.ownsSlot(mc.player)) {
            active.player.getInventory().setSelectedSlot(active.previousSlot);
        }
    }

    private boolean canUse(LocalPlayer player) {
        return !getModule(Scaffold.class).isEnabled() && !ItemUtils.bowSelected(player)
                && player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isUsingItem()
                && mc.gameMode != null && mc.gui.screen() == null && !mc.options.keyUse.isDown() && !mc.gameMode.isDestroying()
                && !auraBlocking();
    }

    private boolean auraBlocking() {
        KillAura aura = getModule(KillAura.class);
        // The server may still be blocking after a buffered client release.
        return aura.hasBlockWindow() || aura.requiresBlockSlowdown();
    }

    private static boolean useItem(LocalPlayer player, float yaw, float pitch) {
        float previousYaw = player.getYRot();
        float previousPitch = player.getXRot();
        try {
            player.setYRot(yaw);
            player.setXRot(pitch);
            InteractionResult result = mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.CLIENT) {
                player.swing(InteractionHand.MAIN_HAND);
            }
            return result.consumesAction();
        } finally {
            player.setYRot(previousYaw);
            player.setXRot(previousPitch);
        }
    }

    private int projectileSlot(LocalPlayer player, Inventory inventory) {
        int selected = inventory.getSelectedSlot();
        if (castRod != null) {
            return castRod.ownsSlot(player) && rod.getValue() ? selected : -1;
        }
        ItemStack held = inventory.getItem(selected);
        if (usableProjectile(player, held)) return selected;
        int cooling = isProjectile(player, held) ? selected : -1;
        // When borrowing from a weapon, leave the gap between casts free for
        // melee. Do not fill it with snowballs while the old bobber despawns.
        if (comboEnabled()) {
            for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.is(Items.FISHING_ROD)) return isProjectile(player, stack) ? slot : -1;
            }
        }
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (slot == selected) continue;
            ItemStack stack = inventory.getItem(slot);
            if (!isProjectile(player, stack)) continue;
            if (!player.getCooldowns().isOnCooldown(stack)) return slot;
            if (cooling < 0) cooling = slot;
        }
        return cooling;
    }

    private boolean usableProjectile(LocalPlayer player, ItemStack stack) {
        return isProjectile(player, stack) && !player.getCooldowns().isOnCooldown(stack);
    }

    private boolean isProjectile(LocalPlayer player, ItemStack stack) {
        return stack.is(Items.SNOWBALL) || stack.is(Items.EGG)
                || rod.getValue() && stack.is(Items.FISHING_ROD)
                && player.fishing == null && player.tickCount >= nextRodTick;
    }

    private boolean comboEnabled() {
        return rod.getValue() && legacy.getValue() && rodCombo.getValue();
    }

    private static boolean inMeleeReach(LocalPlayer player, Player target) {
        return AimUtil.distanceToReachBox(player.getEyePosition(), target.getBoundingBox())
                <= player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
    }

    private boolean keepWeapon(LocalPlayer player, Player target, Vec3 movement) {
        KillAura aura = getModule(KillAura.class);
        if (aura.isEnabled() && aura.getTarget() != null) return true;
        if (player.distanceTo(target) < rodMinRange.getValue() || inMeleeReach(player, target)) return true;
        // Predict the local melee window, not the delayed projectile impact.
        // A closing sprint can cross the last block before a hook could arrive.
        Vec3 relative = track.velocity().subtract(movement).multiply(1D, 0D, 1D);
        return ProjectilePrediction.closingToMelee(player.getEyePosition(), target.getBoundingBox(), relative,
                player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE));
    }

    private boolean canThrowAt(Cast cast) {
        boolean combo = cast.rod() && comboEnabled();
        return eligible(cast.target(), combo ? rodMinRange.getValue() : minRange.getValue())
                && (!combo || !inMeleeReach(mc.player, cast.target()));
    }

    private Player pickTarget(boolean combo) {
        // Keep sampling the same opponent inside the rod minimum. They become
        // eligible for a follow-up as soon as knockback opens the gap again.
        float minimum = combo ? 0F : minRange.getValue();
        KillAura aura = getModule(KillAura.class);
        if (combo && aura.isEnabled()) {
            if (aura.getTarget() instanceof Player opponent && eligible(opponent, 0F)) {
                meleeTarget = opponent;
                followUpUntil = mc.player.tickCount + 10;
                return opponent;
            }
            // Aura drops its target just outside sword reach, precisely when
            // a follow-up rod becomes useful. Never switch to an unrelated player
            // during this short handoff if the original opponent is still valid.
            if (meleeTarget != null && mc.player.tickCount <= followUpUntil && eligible(meleeTarget, 0F)) {
                return meleeTarget;
            }
        }
        meleeTarget = null;
        if (targetMode.is("KillAura")) {
            if (aura.isEnabled() && aura.getTarget() instanceof Player player && eligible(player, minimum)) return player;
            if (!auraFallback.getValue()) return null;
        }
        Comparator<Player> byDistance = Comparator.comparingDouble(mc.player::distanceToSqr);
        Comparator<Player> order = switch (targetMode.getValue()) {
            case "Health" -> Comparator.comparingDouble((Player player) -> player.getHealth() + player.getAbsorptionAmount()).thenComparing(byDistance);
            case "FOV" -> Comparator.comparingDouble((Player player) -> yawDifference(player)).thenComparing(byDistance);
            default -> byDistance;
        };
        Player best = mc.level.players().stream().filter(player -> eligible(player, minimum)).min(order).orElse(null);
        // Small distance changes between two opponents should not constantly erase history.
        if (best != null && tracked != null && eligible(tracked, minimum) && targetMode.is("Nearest")
                && mc.player.distanceTo(tracked) <= mc.player.distanceTo(best) + 0.75F) return tracked;
        return best;
    }

    private Player observationTarget(LocalPlayer player) {
        double limit = maxRange.getValue() + 3.5D;
        if (tracked != null && player.distanceToSqr(tracked) <= limit * limit
                && validOpponent(tracked) && player.hasLineOfSight(tracked)) return tracked;
        return mc.level.players().stream().filter(other -> player.distanceToSqr(other) <= limit * limit
                && yawDifference(other) <= fov.getValue() * .5F && validOpponent(other) && player.hasLineOfSight(other))
                .min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
    }

    private boolean validOpponent(Player player) {
        return player != mc.player && !player.isRemoved() && player.isAlive() && !player.isSpectator()
                && player.level() == mc.level && !player.isInvisibleTo(mc.player)
                && (!teams.getValue() || !mc.player.isAlliedTo(player))
                && (!botCheck.getValue() || !getModule(AntiBot.class).isBot(player));
    }

    private boolean eligible(Player player, float min) {
        double distance = mc.player.distanceToSqr(player);
        float max = maxRange.getValue();
        return distance >= min * min && distance <= max * max && yawDifference(player) <= fov.getValue() * 0.5F
                && validOpponent(player) && mc.player.hasLineOfSight(player);
    }

    private float yawDifference(Player player) {
        Vec3 delta = player.position().subtract(mc.player.position());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        return Math.abs(Mth.wrapDegrees(yaw - mc.player.getYRot()));
    }

    private Vec3 sampleShooterMovement(LocalPlayer player) {
        Vec3 position = player.position();
        int tick = player.tickCount;
        // Modern throws use the previous completed movement step, before this tick's position packet.
        Vec3 movement = sampledShooter == player && tick - lastShooterTick == 1
                ? position.subtract(lastShooterPosition) : player.getKnownMovement();
        sampledShooter = player;
        lastShooterPosition = position;
        lastShooterTick = tick;
        return movement.lengthSqr() <= 2.25D ? movement : Vec3.ZERO;
    }

    private void track(Player target, int tick) {
        Vec3 latest = target.isInterpolating() ? target.getInterpolation().position() : target.position();
        Backtrack backtrack = getModule(Backtrack.class);
        if (backtrack.getTarget() == target) {
            AABB serverBox = backtrack.serverBox();
            if (serverBox != null) latest = serverBox.getBottomCenter();
        }
        Vec3 visibleStep = target.position().subtract(target.getPosition(0F));
        track.sample(latest, visibleStep, tick, tracked != target);
        tracked = target;
    }

    private ProjectileIntercept.Aim findAim(LocalPlayer player, Player target, boolean castingRod,
                                            Launch launch, Vec3[] offsets, double compensation) {
        var flight = legacy.getValue() ? (castingRod ? LEGACY_HOOK : LEGACY_THROWN) : (castingRod ? HOOK : THROWN);
        double factor = prediction.getValue() ? predictionFactor.getValue() : 0D;
        var box = target.getBoundingBox();
        if (factor > 0D) box = box.move(track.position().subtract(target.position()));
        Vec3 center = box.getCenter();
        ProjectileIntercept.Aim best = null;
        for (double height : AIM_HEIGHTS) {
            boolean torso = height == AIM_HEIGHTS[0] && accurate.getValue() && factor > 0D;
            Vec3 point = new Vec3(center.x, box.minY + box.getYsize() * (torso ? 0.72D : height), center.z);
            var solutions = ProjectileIntercept.solve(flight, launch.origin(), launch.inherited(),
                    ticks -> point.add(ProjectilePrediction.at(offsets, (ticks + compensation) * factor)));
            for (int i = 0; i < solutions.size(); i++) {
                var aim = solutions.get(i);
                if (best != null && aim.ticks() >= best.ticks()) break;
                if ((aim.ticks() + compensation) * factor > offsets.length - 1D) continue;
                if (!clearPath(player, flight, aim) || !clearEntities(player, target, flight, aim, offsets, compensation, factor)) continue;
                if (height == AIM_HEIGHTS[0] && i == 0) return aim;
                best = aim;
                break;
            }
        }
        return best;
    }

    private boolean clearPath(LocalPlayer player, ProjectileIntercept.Flight flight, ProjectileIntercept.Aim aim) {
        Vec3 from = aim.start();
        for (int tick = 1; tick <= Math.ceil(aim.ticks()); tick++) {
            Vec3 to = flight.position(aim.start(), aim.launch(), Math.min(tick, aim.ticks()));
            if (mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player))
                    .getType() != HitResult.Type.MISS) {
                return false;
            }
            from = to;
        }
        return true;
    }

    private Vec3[] predictOffsets(Player target, double factor) {
        if (factor == 0D) return new Vec3[]{Vec3.ZERO};
        Vec3 feet = track.position();
        Vec3 velocity = track.velocity();
        double rise = feet.y - track.recentFloor();
        // A batched update can contain several steps of a jump. Bound its remaining
        // upward speed using observed height; do not extrapolate another full jump.
        double gravity = target.isNoGravity() ? 0D : target.getAttributeValue(Attributes.GRAVITY);
        if (velocity.y <= 0D && target.hasEffect(MobEffects.SLOW_FALLING)) gravity = Math.min(gravity, 0.01D);
        double vertical = ProjectilePrediction.nextVertical(velocity.y, track.verticalSpan(), gravity, 0.98D);
        double jump = target.getAttributeValue(Attributes.JUMP_STRENGTH) + target.getJumpBoostPower();
        double apex = 0D;
        for (double speed = jump; speed > 0D && apex < 20D; speed = (speed - Math.max(.001D, gravity)) * .98D) apex += speed;
        if (rise > 0D && rise <= apex && vertical > 0D && accurate.getValue()) {
            vertical = Math.min(vertical, Math.max(0D, Math.sqrt(2D * gravity * (apex - rise)) - gravity * .5D));
        }
        // Recheck support even when a remote player reports onGround or stops sending positions.
        boolean grounded = (target.onGround() && velocity.y <= 0.05D) || track.stationary();
        AABB box = target.getBoundingBox().move(feet.subtract(target.position()));
        return ProjectilePrediction.offsets(box, new Vec3(velocity.x, vertical, velocity.z), grounded,
                gravity, 0.98D, target.maxUpStep(), (bounds, requested) ->
                        Entity.collideBoundingBox(target, requested, bounds, mc.level, List.of()));
    }

    private boolean clearEntities(LocalPlayer player, Player target, ProjectileIntercept.Flight flight,
                                  ProjectileIntercept.Aim aim, Vec3[] offsets, double lead, double factor) {
        // Broad phase once per candidate; do not query the world for every trajectory segment.
        Vec3 end = flight.position(aim.start(), aim.launch(), aim.ticks());
        AABB search = new AABB(aim.start(), end).inflate(2D);
        var obstacles = mc.level.getEntities(player, search, entity -> entity != target && entity.isPickable()
                && !entity.isSpectator() && entity.isAlive());
        Vec3 from = aim.start();
        AABB targetBox = target.getBoundingBox();
        if (factor > 0D) targetBox = targetBox.move(track.position().subtract(target.position()));
        for (int tick = 1; tick <= Math.ceil(aim.ticks()); tick++) {
            double time = Math.min(tick, aim.ticks());
            Vec3 to = flight.position(aim.start(), aim.launch(), time);
            double margin = legacy.getValue() ? 0.3D : Math.clamp((tick - 3D) / 20D, 0D, 0.3D);
            AABB predicted = targetBox.move(ProjectilePrediction.at(offsets, (time + lead) * factor)).inflate(margin);
            var hitTarget = predicted.clip(from, to);
            double targetDistance = predicted.contains(from) ? 0D
                    : hitTarget.map(from::distanceToSqr).orElse(Double.POSITIVE_INFINITY);
            for (Entity entity : obstacles) {
                AABB bounds = entity.getBoundingBox().inflate(margin);
                var hit = bounds.clip(from, to);
                if (bounds.contains(from) || hit.isPresent() && from.distanceToSqr(hit.get()) < targetDistance) return false;
            }
            if (targetDistance != Double.POSITIVE_INFINITY) return true;
            from = to;
        }
        return false;
    }

    private void sampleLatency(LocalPlayer player) {
        var connection = mc.getConnection();
        var entry = connection == null ? null : connection.getPlayerInfo(player.getUUID());
        if (entry != null) latency.sample(entry.getLatency(), player.tickCount);
    }

    private double networkTicks() {
        return prediction.getValue() && latencyCompensation.getValue() && pingOverride.getValue() > 0F
                ? pingOverride.getValue() / 50D : latency.roundTripTicks(1500D);
    }

    private double compensatedTicks() {
        return prediction.getValue() && latencyCompensation.getValue()
                ? Math.min(networkTicks(), maxLatency.getValue() / 50D) : 0D;
    }

    private static boolean aligned(float yaw, float pitch, ProjectileIntercept.Aim aim, float tolerance) {
        return Math.abs(Mth.wrapDegrees(yaw - aim.yaw())) <= tolerance && Math.abs(pitch - aim.pitch()) <= tolerance;
    }

    @Override
    public void onDisable() {
        finishRod();
        clearState();
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        finishRod();
        clearState();
    }

    private void clearState() {
        pending = null;
        stopTracking();
        sampledShooter = null;
        meleeTarget = null;
        nextThrowTick = nextRodTick = 0;
        latency.reset();
    }
}
