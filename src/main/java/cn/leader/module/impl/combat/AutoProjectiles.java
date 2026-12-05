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
import cn.leader.util.player.MovementUtil;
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
    private static final ProjectileIntercept.Flight HOOK = new ProjectileIntercept.Flight(1.1D, 0.92D, 0.03D, 0.30D);

    private final NumberValue minRange = new NumberValue("Min Range", 5F, 3F, 20F, 0.5F);
    private final NumberValue maxRange = new NumberValue("Max Range", 8F, 3F, 20F, 0.5F);
    private final ModeValue targetMode = new ModeValue("Target", "Nearest", "Nearest", "KillAura", "Health", "FOV");
    private final BoolValue auraFallback = new BoolValue("KillAura Fallback", true, () -> targetMode.is("KillAura"));
    private final NumberValue fov = new NumberValue("FOV", 90F, 10F, 180F, 5F);
    private final BoolValue teams = new BoolValue("Teams", true);
    private final BoolValue botCheck = new BoolValue("Bot Check", true);
    private final BoolValue prediction = new BoolValue("Prediction", true);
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
    private Vec3 lastPosition = Vec3.ZERO;
    private Vec3 velocity = Vec3.ZERO;
    private int lastSample;
    private int nextAction;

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
        rotations.clearRequest(this);
        if (scaffoldEnabled()) {
            tracked = null;
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) return;
        if (castRod != null) return;
        if (!canUse(player)) return;

        Player target = pickTarget();
        if (target == null) {
            tracked = null;
            return;
        }
        track(target, player.tickCount);
        if (player.tickCount < nextAction) return;

        Inventory inventory = player.getInventory();
        int slot = projectileSlot(player, inventory);
        if (slot < 0) return;
        boolean castingRod = inventory.getItem(slot).is(Items.FISHING_ROD);
        var aim = findAim(player, target, castingRod);
        boolean rotate = useRotations.getValue();
        if (aim == null || (!rotate && !aligned(player.getYRot(), player.getXRot(), aim, 2F))) return;

        pending = new Cast(target, slot, castingRod, aim, rotate);
        if (rotate) {
            rotations.request(this, new float[]{aim.yaw(), aim.pitch()}, 180F,
                    correction(), SmoothMode.LINEAR, Priority.LOW);
        }
    }

    private MovementCorrection correction() {
        return switch (moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

    @EventTarget
    @EventPriority(998)
    public void prepareCast(MotionEvent event) {
        if (!event.isPre() || pending == null) return;

        Cast cast = pending;
        pending = null;
        if (scaffoldEnabled()) {
            instance.getRotationManager().clearRequest(this);
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null || event.isCancelled() || !canUse(player) || !eligible(cast.target())) return;

        if (!cast.rotate() || !stillThisTick(player)) {
            pending = cast;
            return;
        }

        ProjectileIntercept.Aim aim = findAim(player, cast.target(), cast.rod());
        if (aim == null) return;
        if (!instance.getRotationManager().refineInstantRequest(this, aim.yaw(), aim.pitch())) return;

        pending = new Cast(cast.target(), cast.slot(), cast.rod(), aim, cast.rotate());
    }

    private static boolean stillThisTick(LocalPlayer player) {
        return player.getDeltaMovement().horizontalDistanceSqr() < 1.0E-6D && !MovementUtil.isMoving();
    }

    @EventTarget
    @EventPriority(1002)
    public void onMotion(MotionEvent event) {
        if (!event.isPre()) return;
        Cast cast = pending;
        pending = null;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.isCancelled()) return;
        if (castRod != null) {
            updateRod(player);
            return;
        }
        if (cast == null || !canUse(player) || !eligible(cast.target())) return;
        if (!aligned(event.getYaw(), event.getPitch(), cast.aim(), cast.rotate() ? 0.6F : 2F)) return;

        Inventory inventory = player.getInventory();
        ItemStack stack = inventory.getItem(cast.slot());
        if (!usableProjectile(player, stack) || stack.is(Items.FISHING_ROD) != cast.rod() || !ActionWindow.tryUse()) return;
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

    private void updateRod(LocalPlayer player) {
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
        if (player.getCooldowns().isOnCooldown(inventory.getItem(active.slot())) || !ActionWindow.tryUse()) return;
        if (useItem(player, player.getYRot(), player.getXRot())) finishRod();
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
                && !scaffoldEnabled() && !getModule(KillAura.class).requiresBlockSlowdown();
    }

    private boolean scaffoldEnabled() {
        return getModule(Scaffold.class).isEnabled();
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
        if (usableProjectile(player, inventory.getItem(selected))) return selected;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (usableProjectile(player, inventory.getItem(slot))) return slot;
        }
        return -1;
    }

    private boolean usableProjectile(LocalPlayer player, ItemStack stack) {
        return (stack.is(Items.SNOWBALL) || stack.is(Items.EGG) || rod.getValue() && stack.is(Items.FISHING_ROD)
                && player.fishing == null) && !player.getCooldowns().isOnCooldown(stack);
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

    private void track(Player target, int tick) {
        Vec3 position = target.position();
        int elapsed = tick - lastSample;
        if (tracked == target && elapsed == 0) return;
        Vec3 step = tracked == target && elapsed > 0 && elapsed <= 3
                ? position.subtract(lastPosition).scale(1D / elapsed) : Vec3.ZERO;
        if (step.lengthSqr() > 2.25D) step = Vec3.ZERO;
        double speedSquared = step.horizontalDistanceSqr();
        double oldSpeedSquared = velocity.horizontalDistanceSqr();
        double alignment = step.x * velocity.x + step.z * velocity.z;
        boolean steady = tracked == target && speedSquared > 0.0001D
                && speedSquared >= oldSpeedSquared * 0.80D && speedSquared <= oldSpeedSquared * 1.25D
                && alignment >= 0.96D * Math.sqrt(speedSquared * oldSpeedSquared);
        Vec3 horizontal = steady ? velocity.lerp(step, 0.75D) : step;
        velocity = new Vec3(horizontal.x, target.onGround() ? 0D : step.y, horizontal.z);
        tracked = target;
        lastPosition = position;
        lastSample = tick;
    }

    private ProjectileIntercept.Aim findAim(LocalPlayer player, Player target, boolean castingRod) {
        var flight = castingRod ? HOOK : THROWN;
        Vec3 origin = player.getEyePosition().add(0D, castingRod ? 0D : -0.10D, 0D);
        Vec3 inherited = castingRod ? Vec3.ZERO : player.getDeltaMovement()
                .multiply(1D, player.onGround() ? 0D : 1D, 1D).scale(THROW_DRAG);
        double compensation = latencyTicks(player);
        double factor = prediction.getValue() ? predictionFactor.getValue() : 0D;
        Vec3 center = target.getBoundingBox().getCenter();
        Vec3[] offsets = predictOffsets(target, factor);
        for (var aim : ProjectileIntercept.solve(flight, origin, inherited,
                ticks -> center.add(interpolateOffset(offsets, (ticks + compensation) * factor)))) {
            Vec3 from = aim.start();
            boolean blocked = false;
            for (int tick = 1; tick <= Math.ceil(aim.ticks()); tick++) {
                Vec3 to = flight.position(aim.start(), aim.launch(), Math.min(tick, aim.ticks()));
                if (mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player))
                        .getType() != HitResult.Type.MISS) {
                    blocked = true;
                    break;
                }
                from = to;
            }
            if (!blocked) return aim;
        }
        return null;
    }

    private Vec3[] predictOffsets(Player target, double factor) {
        if (factor == 0D) return new Vec3[]{Vec3.ZERO};

        Vec3[] offsets = new Vec3[25];
        offsets[0] = Vec3.ZERO;
        Vec3 feet = target.position();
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
        tracked = null;
        velocity = Vec3.ZERO;
        nextAction = 0;
        instance.getRotationManager().clearRequest(this);
    }
}
