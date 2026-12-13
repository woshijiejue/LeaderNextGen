package cn.leader.module.impl.combat;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.player.AntiBot;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.player.RotationUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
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
    private final BoolValue legacy = new BoolValue("Via 1.8.9", true);
    private final NumberValue predictionFactor = new NumberValue("Prediction Factor", 1F, 0F, 3F, 0.1F, prediction::getValue);
    private final BoolValue useRotations = new BoolValue("Use Rotations", true);
    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", useRotations::getValue,
            "Silent", "Strict", "None");
    private final BoolValue smartDelay = new BoolValue("Smart Delay", false);
    private final NumberValue throwDelay = new NumberValue("Throw Delay Ticks", 3F, 1F, 20F, 1F, () -> !smartDelay.getValue());
    private final BoolValue rod = new BoolValue("Rod", false);
    private final NumberValue rodDelay = new NumberValue("Rod Recast Delay", 2F, 1F, 12F, 1F, rod::getValue);

    private Cast pending;
    private RodCast castRod;
    private Player tracked;
    private final ProjectileIntercept.Track track = new ProjectileIntercept.Track();
    private int nextAction;
    private LocalPlayer sampledShooter;
    private Vec3 lastShooterPosition = Vec3.ZERO;
    private int lastShooterTick;

    private record Launch(Vec3 origin, Vec3 inherited) {}

    private record Cast(Player target, int slot, boolean rod, ProjectileIntercept.Aim aim, boolean rotate) {}

    private record RodCast(LocalPlayer player, int slot, int previousSlot, int timeout, int expires, boolean hookSeen) {}

    public AutoProjectiles() {
        super("AutoProjectiles", Category.Combat);
        setDescription("Throw eggs, snowballs or a fishing hook at a predicted position");
    }

    @EventTarget
    @EventPriority(90)
    public void onUpdate(UpdateEvent event) {
        pending = null;
        var rotations = instance.getRotationManager();
        LocalPlayer player = mc.player;
        if (event.isCancelled() || player == null || mc.level == null || !canUse(player)) {
            stopTracking();
            return;
        }
        Vec3 movement = legacy.getValue() ? Vec3.ZERO : sampleShooterMovement(player);
        Inventory inventory = player.getInventory();
        int slot = projectileSlot(player, inventory);
        if (slot < 0) {
            stopTracking();
            return;
        }

        Player target = pickTarget();
        if (target == null) {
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
        boolean ready = !sampling && castRod == null && player.tickCount >= nextAction
                && usableProjectile(player, stack) && !ActionWindow.attackedThisWindow()
                && !ActionWindow.releasedThisWindow();
        if (!rotate) {
            rotations.clearRequest(this);
            if (!ready) return;
        }
        Launch launch = legacy.getValue() ? legacyLaunch(player.getEyePosition())
                : new Launch(player.getEyePosition().add(0D, castingRod ? 0D : -0.10D, 0D),
                castingRod ? Vec3.ZERO : movement.multiply(1D, player.onGround() ? 0D : 1D, 1D).scale(THROW_DRAG));
        var aim = findAim(player, target, castingRod, launch);
        if (rotate) {
            // Refresh before keyboard input even on cooldown. A blocked arc permits tracking only.
            float[] angles = aim == null ? RotationUtil.getRotations(target.getBoundingBox().getCenter())
                    : new float[]{aim.yaw(), aim.pitch()};
            rotations.request(this, angles, 180F, correction(), SmoothMode.LINEAR, ready && aim != null ? Priority.PROJECTILE : Priority.LOW);
        }
        if (!ready || aim == null || (!rotate && !aligned(player.getYRot(), player.getXRot(), aim, 2F))) return;
        pending = new Cast(target, slot, castingRod, aim, rotate);
    }

    private void stopTracking() {
        tracked = null;
        instance.getRotationManager().clearRequest(this);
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
        if (event.isPre()) handleCast(event);
    }

    private void handleCast(MotionEvent event) {
        Cast cast = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled()) return;
        if (castRod != null) {
            updateRod(player, event.getYaw(), event.getPitch());
            return;
        }
        if (cast == null || !canUse(player) || !eligible(cast.target())) return;
        var rotations = instance.getRotationManager();
        if (cast.rotate() ? !rotations.isActiveFor(this) : rotations.isActive()) return;
        if (!aligned(event.getYaw(), event.getPitch(), cast.aim(), cast.rotate() ? 0.6F : 2F)) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (legacy.getValue() && !rotationAlreadySent(cast)) return;
        if (!ActionWindow.tryUse()) return;
        throwCast(event, cast);
    }

    private static final float LEGACY_AIM_TOLERANCE = 10.0F;

    private boolean rotationAlreadySent(Cast cast) {
        // 1.8 的 use-item 包不带朝向，服务端用的是上一个移动包里的 yaw；
        // 所以只有确认上一拍已经把 aim 发出去，才能在这一拍的移动包之前投，否则会朝旧方向飞
        float[] last = RotationManager.lastRotations;
        return aligned(last[0], last[1], cast.aim(), LEGACY_AIM_TOLERANCE);
    }

    private void throwCast(MotionEvent event, Cast cast) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled() || !canUse(player) || !eligible(cast.target())
                || !aligned(event.getYaw(), event.getPitch(), cast.aim(), cast.rotate() ? 0.6F : 2F)) return;
        Inventory inventory = player.getInventory();
        ItemStack stack = inventory.getItem(cast.slot());
        if (!usableProjectile(player, stack) || stack.is(Items.FISHING_ROD) != cast.rod()) return;
        int previous = inventory.getSelectedSlot();
        inventory.setSelectedSlot(cast.slot());
        try {
            if (!useItem(player, event.getYaw(), event.getPitch())) return;
            if (cast.rod()) {
                int timeout = player.tickCount + (int) Math.ceil(cast.aim().ticks() + latencyTicks(player) * 2D + 2D);
                castRod = new RodCast(player, cast.slot(), previous, timeout, timeout + 4, false);
            } else {
                int delay = smartDelay.getValue() ? Math.clamp((int) Math.ceil(cast.aim().ticks() * 0.45D), 1, 12)
                        : throwDelay.getValue().intValue();
                nextAction = player.tickCount + delay;
            }
        } finally {
            if (castRod == null && inventory.getSelectedSlot() == cast.slot()) inventory.setSelectedSlot(previous);
        }
    }

    private void updateRod(LocalPlayer player, float yaw, float pitch) {
        RodCast active = castRod;
        Inventory inventory = player.getInventory();
        if (player != active.player() || inventory.getSelectedSlot() != active.slot()
                || !inventory.getItem(active.slot()).is(Items.FISHING_ROD)) {
            finishRod();
            return;
        }
        if (!rod.getValue() || !canUse(player) || player.tickCount >= active.expires()) {
            finishRod();
            return;
        }

        var hook = player.fishing;
        if (hook == null || hook.isRemoved() || hook.getPlayerOwner() != player) {
            if (active.hookSeen()) finishRod();
            return;
        }
        if (!active.hookSeen()) {
            castRod = new RodCast(player, active.slot(), active.previousSlot(), active.timeout(), active.expires(), true);
        }
        if (hook.getHookedIn() == null && !hook.onGround() && player.tickCount < active.timeout()) return;
        if (player.getCooldowns().isOnCooldown(inventory.getItem(active.slot()))) return;
        if (ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return;
        if (!ActionWindow.tryUse()) return;
        if (useItem(player, yaw, pitch)) finishRod();
    }

    private void finishRod() {
        RodCast active = castRod;
        castRod = null;
        if (active == null || active.player() != mc.player) return;
        Inventory inventory = active.player().getInventory();
        if (inventory.getSelectedSlot() == active.slot()) inventory.setSelectedSlot(active.previousSlot());
        nextAction = active.player().tickCount + rodDelay.getValue().intValue();
    }

    private boolean canUse(LocalPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isUsingItem()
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
            return castRod.player() == player && castRod.slot() == selected && rod.getValue()
                    && inventory.getItem(selected).is(Items.FISHING_ROD) ? selected : -1;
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
                || rod.getValue() && stack.is(Items.FISHING_ROD) && player.fishing == null;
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

    private ProjectileIntercept.Aim findAim(LocalPlayer player, Player target, boolean castingRod, Launch launch) {
        var flight = legacy.getValue() ? (castingRod ? LEGACY_HOOK : LEGACY_THROWN) : (castingRod ? HOOK : THROWN);
        // From a received remote position to our throw arriving is roughly one round trip.
        double compensation = latencyTicks(player) * 2D + track.age();
        double factor = prediction.getValue() ? predictionFactor.getValue() : 0D;
        var box = target.getBoundingBox();
        if (factor > 0D) box = box.move(track.position().subtract(target.position()));
        Vec3 center = box.getCenter();
        Vec3[] offsets = predictOffsets(target, factor);
        ProjectileIntercept.Aim best = null;
        for (double height : AIM_HEIGHTS) {
            Vec3 point = new Vec3(center.x, box.minY + box.getYsize() * height, center.z);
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
        double vertical = velocity.y;
        boolean grounded = target.onGround();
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
        nextAction = 0;
    }
}
