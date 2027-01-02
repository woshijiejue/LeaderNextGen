package cn.leader.module.impl.movement.antivoid;

import cn.injection.accessor.ClientInputAccessor;
import cn.injection.accessor.LivingEntityAccessor;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.MoveEvent;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.TickEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.velocity.AmunixVelocity;
import cn.leader.module.impl.combat.backtrack.Backtrack;
import cn.leader.module.impl.movement.scaffold.Scaffold;
import cn.leader.module.impl.movement.speed.DashSession;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.OutboundBuffer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;

public final class AntiVoid extends Module {
    public record SentMovement(Vec3 position, float yaw, float pitch, boolean ground, boolean collision,
                               boolean sprint, Input input) {}

    public interface MovementSync {
        SentMovement leader$movement();
        void leader$restore(SentMovement state);
    }

    private record Anchor(SentMovement sent, Vec3 motion, AABB bounds, Pose pose, float speed,
                          boolean vertical, boolean below, boolean minor, double fall, Input input,
                          Vec2 impulse, InteractionHand hand, ItemStack item) {}
    private record Arc(double rise, int ticks) {}

    private final BoolValue voidOnly = new BoolValue("Void", true);
    private final NumberValue fallDistance = new NumberValue("Fall Distance", 8, 2, 15, 0.5F);
    private final ArrayDeque<Runnable> outbound = new ArrayDeque<>();
    private final ArrayDeque<Runnable> inbound = new ArrayDeque<>();
    private static AntiVoid enabled;
    private LocalPlayer player;
    private ClientLevel level;
    private Connection connection;
    private Anchor anchor;
    private AntiVoidPrediction prediction;
    private Vec3 recoveryTarget;
    private int recoverySince;
    private int startedAt;
    private double peakY;
    private boolean airborne;
    private boolean staged;
    private boolean rejected;

    public AntiVoid() {
        super("AntiVoid", Category.Movement);
        setSuffix("Hypixel");
        setDescription("Return to the last safe position before falling into the void");
    }

    @Override
    public void onEnable() {
        reset();
        enabled = this;
    }

    @Override
    public void onDisable() {
        try {
            if (holding() && current()) finish();
        } finally {
            enabled = null;
            reset();
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        reset();
    }

    private boolean holding() {
        return prediction != null;
    }

    private boolean current() {
        return player != null && player == mc.player && level == mc.level && mc.gameMode != null
                && mc.getConnection() == player.connection && player.connection.getConnection() == connection
                && connection.isConnected();
    }

    private boolean synchronize() {
        if (!current()) {
            reset();
            if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null
                    || !mc.getConnection().getConnection().isConnected()) return false;
            player = mc.player;
            level = mc.level;
            connection = mc.getConnection().getConnection();
        }
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isFallFlying() || player.isInWater() || player.isInLava()) {
            if (holding()) {
                if (player.isAlive()) release();
                else reset();
            }
            anchor = null;
            recoveryTarget = null;
            return false;
        }
        return true;
    }

    @EventTarget
    @EventPriority(-1000)
    public void onTick(TickEvent event) {
        if (!synchronize() || !holding()) return;
        peakY = Math.max(peakY, player.getY());
        boolean danger = dangerousColumn(player.getBoundingBox());
        if (rejected || threshold(danger)) {
            rollback();
            return;
        }
        boolean ground = grounded();
        boolean landed = ground && player.tickCount > startedAt && (airborne || player.tickCount - startedAt >= 2);
        if (bridgeFrame(player.getBoundingBox()) || (landed || !danger) && !futureRisk(player.getDeltaMovement())) {
            release();
            return;
        }
        airborne |= !ground;
        if (player.getY() < level.getMinY() + 1 || player.tickCount - startedAt >= 40
                || outbound.size() >= 1024 || inbound.size() >= 4000) {
            if (danger) rollback();
            else release();
        }
    }

    private boolean threshold(boolean danger) {
        return peakY - player.getY() >= fallDistance.getValue() - 1.0E-7D && (!voidOnly.getValue() || danger);
    }

    @EventTarget
    @EventPriority(-1000)
    public void beforeInput(UpdateEvent event) {
        if (synchronize() && !holding()) rememberAnchor();
    }

    @EventTarget
    @EventPriority(2000)
    public void move(MoveEvent event) {
        if (event.isCancelled() || !synchronize() || holding() || anchor == null) return;
        Vec3 motion = new Vec3(event.getX(), event.getY(), event.getZ());
        AABB next = player.getBoundingBox().move(motion.x, 0, motion.z);
        if (bridgeFrame(next)) return;
        if ((motion.y > 0 || !fullySupported(next)) && futureRisk(motion)) begin();
    }

    @EventTarget
    @EventPriority(2000)
    public void afterMovement(MotionEvent event) {
        if (event.isPre() || !synchronize() || !holding()) return;
        peakY = Math.max(peakY, player.getY());
        boolean danger = dangerousColumn(player.getBoundingBox());
        if (rejected || (event.isCancelled() && staged) || threshold(danger)) {
            rollback();
        } else if (bridgeFrame(player.getBoundingBox()) || staged && !danger && !futureRisk(player.getDeltaMovement())) {
            release();
        }
        staged = false;
    }

    @EventTarget
    @EventPriority(2000)
    public void input(MoveInputEvent event) {
        if (recoveryTarget == null || !current()) return;
        if (player.tickCount > recoverySince + 12) {
            recoveryTarget = null;
            return;
        }
        Vec3 offset = recoveryTarget.subtract(player.position()).multiply(1, 0, 1);
        Vec3 motion = player.getDeltaMovement().multiply(1, 0, 1);
        if (player.tickCount > recoverySince + 1 && grounded() && motion.lengthSqr() < 0.01D
                && (motion.lengthSqr() < 0.001D || offset.lengthSqr() > 1.0E-4D && motion.dot(offset) >= 0)) {
            recoveryTarget = null;
            return;
        }
        Vec3 direction = offset.lengthSqr() > 0.0025D ? offset : motion.scale(-1);
        float forward = 0;
        float strafe = 0;
        if (direction.horizontalDistanceSqr() > 1.0E-4D) {
            double yaw = Math.toRadians(instance.getRotationManager().getMovementYaw(player.getYRot()));
            double angle = Math.atan2(direction.z, direction.x) - Math.PI / 2 - yaw;
            double snapped = Math.round(angle / (Math.PI / 4)) * (Math.PI / 4);
            forward = (float) Math.cos(snapped);
            strafe = (float) -Math.sin(snapped);
        }
        event.setForward(Math.abs(forward) < 1.0E-5F ? 0 : forward);
        event.setStrafe(Math.abs(strafe) < 1.0E-5F ? 0 : strafe);
        event.setJumping(false);
        event.setSneaking(true);
        event.setSprint(false);
    }

    private void rememberAnchor() {
        AABB box = player.getBoundingBox();
        if (!returnSupport(box, player.fallDistance) || !level.noCollision(player, box.deflate(1.0E-4D))) return;
        SentMovement sent = ((MovementSync) player).leader$movement();
        if (sent.position().distanceToSqr(player.position()) > 9.0E-4D) return;
        InteractionHand hand = player.isUsingItem() ? player.getUsedItemHand() : null;
        anchor = new Anchor(sent, player.getDeltaMovement(), box.move(sent.position().subtract(player.position())),
                player.getPose(), ((LivingEntityAccessor) player).leader$movementSpeed(), player.verticalCollision,
                player.verticalCollisionBelow, player.minorHorizontalCollision, player.fallDistance, player.input.keyPresses,
                player.input.getMoveVector(), hand, hand == null ? ItemStack.EMPTY : player.getUseItem().copy());
    }

    private boolean canBegin() {
        if (anchor == null || holding() || !current()) return false;
        SentMovement sent = ((MovementSync) player).leader$movement();
        return sent.ground() == anchor.sent().ground()
                && sent.position().distanceToSqr(anchor.sent().position()) <= 9.0E-4D && safe(anchor);
    }

    private void begin() {
        if (!canBegin()) return;
        Connection target = connection;
        if (!OutboundBuffer.beginAntiVoid(target)) return;
        try {
            DashSession.yieldForAntiVoid(player);
            Backtrack.yieldInbound();
            AmunixVelocity.yieldForAntiVoid();
            // A pending position correction can invalidate the anchor during handoff.
            if (connection != target || !canBegin()) return;
            peakY = Math.max(player.getY(), anchor.sent().position().y + anchor.fall());
            startedAt = player.tickCount;
            airborne = !grounded();
            prediction = new AntiVoidPrediction(player, mc.gameMode);
        } finally {
            if (!holding()) OutboundBuffer.endAntiVoid(target);
        }
    }

    private boolean bridgeFrame(AABB box) {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && scaffold.isEnabled() && returnSupport(box, player.fallDistance)
                && level.noCollision(player, box.deflate(1.0E-4D));
    }

    private boolean grounded() {
        return player.onGround() && supported(player.getBoundingBox())
                && level.noCollision(player, player.getBoundingBox().deflate(1.0E-4D));
    }

    private boolean hasChunkAt(double x, double z) {
        return level.hasChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
    }

    private boolean supported(AABB box) {
        return hasChunkAt(box.getCenter().x, box.getCenter().z)
                && !level.noCollision(player, box.move(0.0D, -0.05D, 0.0D).deflate(1.0E-7D));
    }

    private boolean fullySupported(AABB box) {
        double inset = 0.02D;
        for (double x : new double[] {box.minX + inset, box.maxX - inset}) {
            for (double z : new double[] {box.minZ + inset, box.maxZ - inset}) {
                AABB foot = new AABB(x - 0.01D, box.minY - 0.05D, z - 0.01D,
                        x + 0.01D, box.minY - 1.0E-4D, z + 0.01D);
                if (!hasChunkAt(x, z) || level.noCollision(player, foot)) return false;
            }
        }
        return true;
    }

    private boolean safe(Anchor saved) {
        AABB box = saved.bounds();
        return saved.sent().position().y >= level.getMinY() && returnSupport(box, saved.fall())
                && (!saved.sent().ground() || supported(box))
                && level.noCollision(player, box.deflate(1.0E-4D));
    }

    private boolean returnSupport(AABB box, double fallen) {
        if (supported(box)) return true;
        double remaining = Math.min(2.0D, fallDistance.getValue() - fallen);
        if (remaining <= 1.0E-4D || !hasChunkAt(box.getCenter().x, box.getCenter().z)) return false;
        AABB below = new AABB(box.minX + 1.0E-7D, box.minY - remaining + 1.0E-4D, box.minZ + 1.0E-7D,
                box.maxX - 1.0E-7D, box.minY, box.maxZ - 1.0E-7D);
        return !level.noCollision(player, below);
    }

    private boolean futureRisk(Vec3 motion) {
        Arc flight = flight(motion.y);
        if (!voidOnly.getValue() && flight.rise() >= fallDistance.getValue()) return true;
        double ticks = motion.y > 0 ? Math.max(3, flight.ticks()) : 3;
        double length = motion.horizontalDistance();
        boolean protectedStep = motion.y <= 0 && player.input != null && player.input.keyPresses.shift()
                && supported(player.getBoundingBox().move(motion.x, 0, motion.z));
        if (grounded() && (length < 1.0E-5D || protectedStep)) {
            return false;
        }
        double lead = player.getBoundingBox().getXsize() * 0.5D + 0.05D;
        double extraX = length > 1.0E-5D ? motion.x / length * lead : 0;
        double extraZ = length > 1.0E-5D ? motion.z / length * lead : 0;
        double highest = Math.max(holding() ? peakY : player.getY(), player.getY() + flight.rise());
        AABB next = player.getBoundingBox().move(motion.x, 0, motion.z);
        if (motion.y <= 0 && !supported(next) && dangerousColumn(next, highest)) return true;
        AABB future = player.getBoundingBox().move(motion.x * ticks + extraX, 0, motion.z * ticks + extraZ);
        Vec3 point = future.getBottomCenter();
        double halfX = Math.max(0.02D, future.getXsize() * 0.5D * (length > 1.0E-5D ? 1 - Math.abs(motion.x) / length : 1));
        double halfZ = Math.max(0.02D, future.getZsize() * 0.5D * (length > 1.0E-5D ? 1 - Math.abs(motion.z) / length : 1));
        return dangerousColumn(new AABB(point.x - halfX, point.y, point.z - halfZ,
                point.x + halfX, point.y + 0.01D, point.z + halfZ), highest);
    }

    private Arc flight(double velocity) {
        if (velocity <= 0) return new Arc(0, 0);
        double gravity = player.getGravity();
        if (gravity <= 0) return new Arc(0, 0);
        double height = 0;
        double rise = 0;
        int ticks = 0;
        do {
            height += velocity;
            rise = Math.max(rise, height);
            velocity = (velocity - gravity) * 0.98D;
            ticks++;
        } while (height > 0 && ticks < 80);
        return new Arc(rise, ticks);
    }

    private boolean dangerousColumn(AABB box) {
        double highest = holding() ? Math.max(peakY, box.minY) : box.minY;
        return dangerousColumn(box, highest);
    }

    private boolean dangerousColumn(AABB box, double highest) {
        Vec3 center = box.getBottomCenter();
        if (!hasChunkAt(center.x, center.z)) return true;
        double bottom = voidOnly.getValue() ? level.getMinY() : highest - fallDistance.getValue();
        if (center.y < level.getMinY() + 1) return true;
        if (bottom >= center.y - 1.0E-7D) return true;
        AABB column = new AABB(box.minX + 1.0E-7D, bottom, box.minZ + 1.0E-7D,
                box.maxX - 1.0E-7D, center.y, box.maxZ - 1.0E-7D);
        return level.noCollision(player, column);
    }

    private void rollback() {
        Connection target = connection;
        try {
            restorePrediction();
        } finally {
            OutboundBuffer.endAntiVoid(target);
        }
    }

    private void restorePrediction() {
        var saved = anchor;
        var changes = prediction;
        prediction = null;
        outbound.clear();
        changes.restore(level, player, player.tickCount - startedAt);
        SentMovement sent = saved.sent();
        player.setPose(saved.pose());
        player.setPos(sent.position());
        player.setDeltaMovement(saved.motion());
        player.setOnGround(sent.ground());
        player.horizontalCollision = sent.collision();
        player.verticalCollision = saved.vertical();
        player.verticalCollisionBelow = saved.below();
        player.minorHorizontalCollision = saved.minor();
        player.fallDistance = saved.fall();
        player.input.keyPresses = saved.input();
        ((ClientInputAccessor) player.input).leader$moveVector(saved.impulse());
        player.stopUsingItem();
        if (saved.hand() != null && ItemStack.isSameItem(player.getItemInHand(saved.hand()), saved.item())) {
            player.startUsingItem(saved.hand());
        }
        ((MovementSync) player).leader$restore(sent);
        RotationManager.restoreSentRotation(sent.yaw(), sent.pitch());
        player.setSprinting(sent.sprint());
        player.setSpeed(saved.speed());
        recoveryTarget = sent.position();
        recoverySince = player.tickCount;
        drain();
        if (current()) changes.syncSlot(player);
    }

    private void release() {
        Connection target = connection;
        prediction = null;
        try {
            while (!outbound.isEmpty() && current()) outbound.removeFirst().run();
        } finally {
            outbound.clear();
            try {
                if (current()) target.flushChannel();
            } finally {
                // A legitimate delayed hit replayed below can now open a fresh Amunix window.
                OutboundBuffer.endAntiVoid(target);
                drain();
            }
        }
    }

    private void drain() {
        anchor = null;
        staged = false;
        rejected = false;
        try {
            while (!inbound.isEmpty() && current()) inbound.removeFirst().run();
        } finally {
            inbound.clear();
        }
    }

    private void finish() {
        if (rejected || staged || dangerousColumn(player.getBoundingBox())) rollback();
        else release();
    }

    private void reset() {
        OutboundBuffer.endAntiVoid(connection);
        outbound.clear();
        inbound.clear();
        prediction = null;
        anchor = null;
        recoveryTarget = null;
        staged = false;
        rejected = false;
        player = null;
        level = null;
        connection = null;
    }

    public static boolean beforeBlockAction() {
        AntiVoid module = enabled;
        if (module == null || !module.synchronize()) return false;
        if (module.holding()) {
            module.peakY = Math.max(module.peakY, module.player.getY());
            if (module.rejected || module.threshold(module.dangerousColumn(module.player.getBoundingBox()))) {
                module.rollback();
                return true;
            }
        } else {
            module.rememberAnchor();
            module.begin();
            module.staged = module.holding();
        }
        return false;
    }

    public static void finishBeforeClose() {
        if (enabled != null && enabled.holding() && enabled.current()) enabled.finish();
    }

    public static boolean controlsMovement(LocalPlayer player) {
        AntiVoid module = enabled;
        return module != null && module.player == player && (module.holding() || module.recoveryTarget != null)
                && module.current();
    }

    public static boolean predicting(LocalPlayer player) {
        return enabled != null && enabled.player == player && enabled.holding();
    }

    public static void rememberBlock(BlockPos pos, BlockState previous, Runnable restoreSequence) {
        enabled.prediction.remember(pos, previous, restoreSequence);
    }

    public static boolean holding(Object connection) {
        return enabled != null && enabled.connection == connection && enabled.holding() && mc.isSameThread();
    }

    public static void cancelled(Packet<?> packet) {
        if (enabled != null && enabled.holding() && mc.isSameThread() && (packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundPlayerActionPacket || packet instanceof ServerboundContainerClickPacket
                || packet instanceof ServerboundUseItemPacket)) enabled.rejected = true;
    }

    public static boolean outgoing(Packet<?> packet, Runnable write) {
        if (!(packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundClientTickEndPacket
                || packet instanceof ServerboundPlayerInputPacket || packet instanceof ServerboundSwingPacket
                || packet instanceof ServerboundPlayerActionPacket || packet instanceof ServerboundAttackPacket
                || packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundInteractPacket || packet instanceof ServerboundPlayerCommandPacket
                || packet instanceof ServerboundSetCarriedItemPacket || packet instanceof ServerboundContainerClickPacket)) {
            return false;
        }
        enabled.outbound.addLast(write);
        return true;
    }

    public static boolean receiving(PacketListener listener) {
        return enabled != null && enabled.player != null && enabled.player.connection == listener && mc.isSameThread()
                && (enabled.holding() || enabled.recoveryTarget != null);
    }

    public static boolean incoming(Packet<?> packet, Runnable apply) {
        AntiVoid module = enabled;
        if (!module.current()) {
            module.reset();
            return false;
        }
        if (resets(packet)) {
            if (module.holding()) module.rollback();
            module.reset();
            return false;
        }
        if (!module.holding()) return false;
        if (module.inbound.size() >= 4096) {
            module.finish();
            return false;
        }
        module.inbound.addLast(apply);
        return true;
    }

    private static boolean resets(Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (var child : bundle.subPackets()) {
                if (resets(child)) return true;
            }
        }
        return packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundLoginPacket
                || packet instanceof ClientboundRespawnPacket || packet instanceof ClientboundDisconnectPacket;
    }
}
