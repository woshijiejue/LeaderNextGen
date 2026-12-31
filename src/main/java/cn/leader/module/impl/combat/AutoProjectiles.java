package cn.leader.module.impl.combat;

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
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.player.AntiBot;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.player.RotationUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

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
    private final BoolValue accurate = new BoolValue("Accuracy Check", true, prediction::getValue);
    private final BoolValue legacy = new BoolValue("Via 1.8.9", true);
    private final NumberValue predictionFactor = new NumberValue("Prediction Factor", 1F, 0F, 3F, 0.1F, prediction::getValue);
    private final BoolValue useRotations = new BoolValue("Use Rotations", true);
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", useRotations::getValue,
            "Silent", "Strict", "None");
    private final BoolValue smartDelay = new BoolValue("Smart Delay", false);
    private final NumberValue throwDelay = new NumberValue("Throw Delay Ticks", 3F, 1F, 20F, 1F, () -> !smartDelay.getValue());
    private final BoolValue rod = new BoolValue("Rod", false);

    private Cast pending;
    private RodCast castRod;
    private Player tracked;
    private final ProjectileIntercept.Track track = new ProjectileIntercept.Track();
    private int nextThrowTick;
    private LocalPlayer sampledShooter;
    private Vec3 lastShooterPosition = Vec3.ZERO;
    private int lastShooterTick;

    private record Launch(Vec3 origin, Vec3 inherited) {}

    private record Cast(Player target, int slot, boolean rod, ProjectileIntercept.Aim aim, boolean rotate) {}

    private static final class RodCast {
        final LocalPlayer player;
        final Player target;
        final int slot, previousSlot;
        final Vec3 forward;
        final FishingHook previousHook;
        final int expires;
        FishingHook hook;
        boolean reelRequested, reelSent;

        RodCast(LocalPlayer player, Cast cast, int previousSlot, float yaw) {
            this.player = player;
            target = cast.target();
            slot = cast.slot();
            this.previousSlot = previousSlot;
            forward = Vec3.directionFromRotation(0F, yaw);
            previousHook = player.fishing;
            // Only a watchdog for missing entity updates, not a flight timer.
            expires = player.tickCount + 40;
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

    @EventTarget
    @EventPriority(90)
    public void onUpdate(UpdateEvent event) {
        if (AmunixVelocity.ownsActions()) {
            pending = null;
            stopTracking();
            return;
        }
        if (getModule(Scaffold.class).isEnabled()) {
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
        Inventory inventory = player.getInventory();
        // Some servers remove the hook on impact without a client reel.
        if (castRod != null && castRod.hook != null && player.fishing == null) castRod.reelSent = true;
        int slot = projectileSlot(player, inventory);
        if (slot < 0) {
            stopTracking();
            return;
        }

        Player target = pickTarget();
        if (target == null) {
            // Keep observing a visible opponent briefly crossing the range or FOV
            // boundary. Never aim at or throw at an ineligible player.
            if (tracked != null && tracked.isAlive() && !tracked.isRemoved() && tracked.level() == mc.level
                    && player.distanceTo(tracked) <= maxRange.getValue() + 2F && player.hasLineOfSight(tracked)) {
                track(tracked, player.tickCount);
                rotations.clearRequest(this);
                return;
            }
            stopTracking();
            return;
        }
        boolean acquiring = tracked != target;
        track(target, player.tickCount);
        ItemStack stack = inventory.getItem(slot);
        boolean castingRod = stack.is(Items.FISHING_ROD);
        boolean rotate = useRotations.getValue();
        boolean sampling = acquiring && prediction.getValue() && predictionFactor.getValue() > 0F
                && track.position().subtract(target.position()).horizontalDistanceSqr() > 0.01D;
        boolean ready = !sampling && (castRod == null || castRod.reelSent) && (castingRod || player.tickCount >= nextThrowTick)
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
        double lead = latencyTicks(player) * 2D + track.age() + (legacy.getValue() ? 0.65D : 0D);
        var offsets = predictOffsets(target, prediction.getValue() ? predictionFactor.getValue() : 0D);
        var aim = findAim(player, target, castingRod, launch, offsets, lead);
        if (precise && aim != null && !track.predictable(launch.origin(), (aim.ticks() + lead) * predictionFactor.getValue())) {
            ready = false;
        }
        // Prepare the look for the next tick without replacing this tick's flight estimate.
        boolean prime = legacy.getValue() && rotate && precise;
        var look = prime ? findAim(player, target, castingRod,
                legacyLaunch(player.getEyePosition().add(movement)), offsets, lead + 1D) : aim;
        if (rotate) {
            // Refresh before keyboard input even on cooldown. A blocked arc permits tracking only.
            float[] angles = look == null ? RotationUtil.getRotations(target.getBoundingBox().getCenter())
                    : new float[]{look.yaw(), look.pitch()};
            rotations.request(this, angles, 180F, correction(), SmoothMode.LINEAR, ready && aim != null ? Priority.PROJECTILE : Priority.LOW);
        }
        if (!ready || aim == null || look == null || (!rotate && !aligned(player.getYRot(), player.getXRot(), aim, 2F))) return;
        if (legacy.getValue() && !canLaunch(player, castingRod, launch, aim, precise)) return;
        pending = new Cast(target, slot, castingRod, look, rotate);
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
        if (AmunixVelocity.ownsActions()) return;
        if (event.isPre()) handleCast(event);
    }

    private void handleCast(MotionEvent event) {
        Cast cast = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled()) return;
        if (castRod != null && !castRod.reelSent) {
            updateRod(player, event.getYaw(), event.getPitch());
            return;
        }
        if (castRod != null && (cast == null || !castRod.ownsSlot(player))) {
            finishRod();
            return;
        }
        if (cast == null || !canUse(player) || !eligible(cast.target())) return;
        var rotations = instance.getRotationManager();
        if (cast.rotate() ? !rotations.isActiveFor(this) : rotations.isActive()) return;
        if (!aligned(event.getYaw(), event.getPitch(), cast.aim(), cast.rotate() ? 0.6F : 2F)) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (!ActionWindow.tryUse()) return;
        throwCast(event, cast);
    }

    // The legacy use packet carries no angles. Check where the last movement
    // rotation actually lands, measured in blocks rather than a fixed angle.
    private boolean canLaunch(LocalPlayer player, boolean rod, Launch launch, ProjectileIntercept.Aim aim, boolean precise) {
        float[] sent = instance.getRotationManager().getServerRotation();
        var flight = rod ? LEGACY_HOOK : LEGACY_THROWN;
        Vec3 forward = Vec3.directionFromRotation(0F, sent[0]);
        Vec3 start = launch.origin().add(-forward.z * flight.sideOffset(), 0D, forward.x * flight.sideOffset());
        Vec3 velocity = Vec3.directionFromRotation(sent[1], sent[0]).scale(flight.speed());
        Vec3 expected = flight.position(aim.start(), aim.launch(), aim.ticks());
        Vec3 miss = flight.position(start, velocity, aim.ticks()).subtract(expected);
        double tolerance = precise ? 0.28D : 0.52D;
        return miss.horizontalDistanceSqr() <= tolerance * tolerance && Math.abs(miss.y) < 0.65D
                && clearPath(player, flight, new ProjectileIntercept.Aim(sent[0], sent[1], aim.ticks(), start, velocity));
    }

    private void throwCast(MotionEvent event, Cast cast) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled() || !canUse(player) || !eligible(cast.target())
                || !aligned(event.getYaw(), event.getPitch(), cast.aim(), cast.rotate() ? 0.6F : 2F)) return;
        Inventory inventory = player.getInventory();
        ItemStack stack = inventory.getItem(cast.slot());
        if (!usableProjectile(player, stack) || stack.is(Items.FISHING_ROD) != cast.rod()) return;
        int previous = castRod == null ? inventory.getSelectedSlot() : castRod.previousSlot;
        inventory.setSelectedSlot(cast.slot());
        try {
            if (!useItem(player, event.getYaw(), event.getPitch())) return;
            if (cast.rod()) {
                castRod = new RodCast(player, cast, previous, event.getYaw());
            } else {
                int delay = smartDelay.getValue() ? Math.clamp((int) Math.ceil(cast.aim().ticks() * 0.45D), 1, 12)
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
        // The new cast may already be sent while the old hook is still rendered.
        // Never adopt or reel the old entity a second time.
        if (hook == null || hook.isRemoved() || hook == active.previousHook) {
            if (player.tickCount >= active.expires) finishRod();
            return;
        }
        if (hook.getPlayerOwner() != player || active.hook != null && hook != active.hook) {
            finishRod();
            return;
        }
        active.hook = hook;
        // Keep the original cast target even if the target selector changed.
        active.reelRequested |= hook.getHookedIn() != null || hook.onGround()
                || !active.target.isAlive() || active.target.isRemoved() || active.target.level() != mc.level
                || ProjectileIntercept.pastTarget(active.forward, hook.position(), active.target.getBoundingBox())
                || player.tickCount >= active.expires;
        if (!active.reelRequested || player.getCooldowns().isOnCooldown(player.getMainHandItem())) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (!ActionWindow.tryUse()) return;
        if (useItem(player, yaw, pitch)) active.reelSent = true;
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
                && !getModule(KillAura.class).requiresBlockSlowdown();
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
                && (player.fishing == null || castRod != null && castRod.reelSent && player.fishing == castRod.hook);
    }

    private Player pickTarget() {
        if (targetMode.is("KillAura")) {
            KillAura aura = getModule(KillAura.class);
            if (aura.isEnabled() && aura.getTarget() instanceof Player player && eligible(player)) return player;
            if (!auraFallback.getValue()) return null;
        }
        Comparator<Player> byDistance = Comparator.comparingDouble(mc.player::distanceToSqr);
        Comparator<Player> order = switch (targetMode.getValue()) {
            case "Health" -> Comparator.comparingDouble((Player player) -> player.getHealth() + player.getAbsorptionAmount()).thenComparing(byDistance);
            case "FOV" -> Comparator.comparingDouble((Player player) -> yawDifference(player)).thenComparing(byDistance);
            default -> byDistance;
        };
        return mc.level.players().stream().filter(this::eligible).min(order).orElse(null);
    }

    private boolean eligible(Player player) {
        if (player == mc.player || !player.isAlive() || player.isSpectator() || player.level() != mc.level
                || player.isInvisibleTo(mc.player) || (teams.getValue() && mc.player.isAlliedTo(player))) return false;
        double distance = mc.player.distanceToSqr(player);
        float min = minRange.getValue();
        float max = maxRange.getValue();
        return distance >= min * min && distance <= max * max && yawDifference(player) <= fov.getValue() * 0.5F
                && (!botCheck.getValue() || !getModule(AntiBot.class).isBot(player))
                && mc.player.hasLineOfSight(player);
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
                    ticks -> point.add(interpolateOffset(offsets, (ticks + compensation) * factor)));
            for (int i = 0; i < solutions.size(); i++) {
                var aim = solutions.get(i);
                if (best != null && aim.ticks() >= best.ticks()) break;
                if (!clearPath(player, flight, aim)) continue;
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

        Vec3[] offsets = new Vec3[25];
        offsets[0] = Vec3.ZERO;
        Vec3 feet = track.position();
        Vec3 velocity = track.velocity();
        Vec3 offset = Vec3.ZERO;
        double rise = feet.y - track.recentFloor();
        // A batched update can contain several steps of a jump. Bound its remaining
        // upward speed using observed height; do not extrapolate another full jump.
        double vertical = (velocity.y - 0.08D) * 0.98D;
        if (rise > 0D && rise <= 1.3D && vertical > 0D && accurate.getValue()) {
            vertical = Math.min(vertical, Math.sqrt(0.16D * (1.3D - rise)) - 0.04D);
        }
        // A stationary remote player can lack an on-ground update (e.g. hovering).
        boolean grounded = target.onGround() || track.stationary();
        for (int tick = 1; tick < offsets.length; tick++) {
            Vec3 next = offset.add(velocity.x, grounded ? 0D : vertical, velocity.z);
            if (!grounded && vertical < 0D) {
                Vec3 from = feet.add(next.x, offset.y + 0.04D, next.z);
                Vec3 to = feet.add(next);
                var floor = mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target));
                if (floor.getType() == HitResult.Type.BLOCK && floor.getDirection() == net.minecraft.core.Direction.UP) {
                    next = new Vec3(next.x, floor.getLocation().y - feet.y, next.z);
                    grounded = true;
                }
            }
            offset = next;
            offsets[tick] = new Vec3(next.x, Math.clamp(next.y, -4D, 4D), next.z);
            vertical = (vertical - 0.08D) * 0.98D;
        }
        return offsets;
    }

    private static Vec3 interpolateOffset(Vec3[] offsets, double ticks) {
        double time = Math.clamp(ticks, 0D, offsets.length - 1D);
        int whole = (int) time;
        if (whole == offsets.length - 1) return offsets[whole];
        return offsets[whole].lerp(offsets[whole + 1], time - whole);
    }

    private static double latencyTicks(LocalPlayer player) {
        var connection = mc.getConnection();
        var entry = connection == null ? null : connection.getPlayerInfo(player.getUUID());
        return entry == null ? 0D : Math.clamp(entry.getLatency() / 100D, 0D, 4D);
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
        nextThrowTick = 0;
    }
}
