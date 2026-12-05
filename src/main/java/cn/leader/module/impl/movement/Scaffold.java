package cn.leader.module.impl.movement;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.EarlyPlaceEvent;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.misc.TimerUtil;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.PacketOrderGuard;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.player.MovementUtil;
import cn.leader.util.player.PlaceInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

public final class Scaffold extends Module {

    private static final int NO_BLOCK = -1;
    private static final int OFFHAND = -2;

    private final ModeValue mode = new ModeValue("Mode", "Normal", "Normal", "Telly", "Snap");

    private final ModeValue rotationMode = new ModeValue("Rotation Mode", "Static", "Static", "Strict", "Hypixel", "Heypixel");
    private final NumberValue rotationSpeed = new NumberValue("Rotation Speed", 127, 10, 180, 1,
            () -> !this.rotationMode.is("Hypixel"));
    private final NumberValue rotationSpeed2 = new NumberValue("Rotation Speed 2", 36, 10, 180, 1,
            () -> this.rotationMode.is("Heypixel"));
    private final NumberValue rotationBackSpeed = new NumberValue("Rotation Back Speed", 180, 10, 180, 1,
            () -> this.mode.is("Telly"));
    private final NumberValue tellyTicks = new NumberValue("Telly Ticks", 1, 0, 6, 1,
            () -> this.mode.is("Telly"));
    private final BoolValue degrees45 = new BoolValue("45 Degrees", false,
            () -> this.mode.is("Snap") || this.mode.is("Telly"));

    private final ModeValue raycast = new ModeValue("Raycast", "Normal", "Off", "Normal", "Strict");
    private final BoolValue selfRescue = new BoolValue("Self Rescue", true,
            () -> !this.mode.is("Snap"));
    private final BoolValue toggleOnTeleport = new BoolValue("Toggle On Teleport", false);

    private final ModeValue swapMode = new ModeValue("Swap Mode", "Normal", "Normal", "Silent", "None");
    private final BoolValue swapBack = new BoolValue("Swap Back", true,
            () -> this.swapMode.is("Normal"));

    private final ModeValue switchMode = new ModeValue("Switch Block", "Biggest", "Normal", "Biggest", "Threshold");
    private final NumberValue switchThreshold = new NumberValue("Switch Threshold", 5, 0, 64, 1,
            () -> this.switchMode.is("Threshold"));

    private final NumberValue placeDelayMin = new NumberValue("Min Place Delay", 0, 0, 200, 1);
    private final NumberValue placeDelayMax = new NumberValue("Max Place Delay", 50, 0, 200, 1);

    private final NumberValue snapRange = new NumberValue("Search Range", 0.6F, 0.1F, 1.0F, 0.05F,
            () -> this.mode.is("Snap"));
    private final NumberValue snapPlaceDelay = new NumberValue("Snap Place Delay", 0, 0, 5, 1,
            () -> this.mode.is("Snap"));

    private final BoolValue keepY = new BoolValue("Keep Y", false);
    private final BoolValue autoSneak = new BoolValue("Auto Sneak", false);

    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", "Silent", "Strict", "None");
    private final ModeValue swingMode = new ModeValue("Swing", "Client", "Client", "Server", "Off");

    private final TimerUtil placeTimer = new TimerUtil();
    private final Random random = new Random();

    private int airTicks;
    private int yLevel;
    private BlockPos blockPos;
    private Direction direction;
    private float[] rotation;
    private int rotateCount;
    private float forwardInput;
    private float strafeInput;
    private float rawInputYaw;
    private double lengthSqr = 4.5D * 4.5D;

    private int blockSlot = NO_BLOCK;
    private int previousSlot = -1;
    private boolean restoreAfterPlace;
    private boolean restorePending;
    private boolean restoreOnDisable;
    private boolean emergencyPlacement;
    private boolean pearlSent;

    private static final double[] FACE_SAMPLES = {0.15D, 0.5D, 0.85D};
    private static final double[] EDGE_SAMPLES = {0.02D, 0.15D, 0.5D, 0.85D, 0.98D};
    private float snapPitch;
    private int snapDelay;

    private record SnapPlacement(BlockPos support, Direction face, float[] rotation) {}

    public Scaffold() {
        super("Scaffold", Category.Movement);
        setDescription("Automatic bridging");
    }

    @Override
    public void onEnable() {
        resetState();
        setSuffix(this.mode.getValue());
    }

    @Override
    public void onDisable() {
        if (this.restoreOnDisable || this.restoreAfterPlace || this.restorePending) {
            restoreSlot();
        }

        resetState();

        if (instance != null && instance.getRotationManager() != null) {
            instance.getRotationManager().clearRequest(this);
        }

        if (this.autoSneak.getValue() && mc.options != null) {
            mc.options.keyShift.setDown(false);
        }
    }

    private void resetState() {
        this.airTicks = 0;
        this.yLevel = 0;
        this.blockPos = null;
        this.direction = null;
        this.rotation = null;
        this.rotateCount = 0;
        this.blockSlot = NO_BLOCK;
        this.previousSlot = -1;
        this.restoreAfterPlace = false;
        this.restoreOnDisable = false;
        this.restorePending = false;
        this.emergencyPlacement = false;
        this.pearlSent = false;
        this.forwardInput = 0.0F;
        this.strafeInput = 0.0F;
        this.snapPitch = Float.NaN;
        this.snapDelay = 0;
        this.placeTimer.reset();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        restorePendingSlot();

        this.emergencyPlacement = false;

        this.blockSlot = findBlockSlot();
        if (this.blockSlot == NO_BLOCK || auraBusy()) {
            this.blockSlot = NO_BLOCK;
            instance.getRotationManager().clearRequest(this);
            this.blockPos = null;
            this.direction = null;
            this.snapDelay = 0;
            return;
        }

        if (mc.player.onGround()) {
            this.airTicks = 0;
            this.yLevel = Mth.floor(mc.player.getY()) - 1;
        } else {
            this.airTicks++;
        }

        if (this.autoSneak.getValue()) {
            updateSneak();
        }

        getBlockInfo();

        if (this.mode.is("Snap")) {
            handleSnap();
            return;
        }

        if (this.selfRescue.getValue() && handleSelfRescue()) {
            return;
        }

        if (this.mode.is("Telly")) {
            handleTelly();
        } else {
            handleNormal();
        }
    }

    private boolean handleSelfRescue() {
        if (this.blockPos == null || this.direction == null) return false;
        if (this.rotateCount > 8 || getBlockCount() < 1) return false;

        boolean reachable = true;
        if (mc.player.getDeltaMovement().y < -0.1D) {
            double predicted = predictY(2);
            if (this.blockPos.getY() > predicted) {
                reachable = false;
            }
        }

        double speed = Math.hypot(mc.player.getDeltaMovement().x, mc.player.getDeltaMovement().z);
        if (reachable && speed < 1.5D) {
            this.rotateCount = 0;
            return false;
        }

        this.emergencyPlacement = true;
        this.rotateCount++;

        float[] target = getRotation(this.blockPos, this.direction);
        if (target == null) return true;

        instance.getRotationManager().request(this, target, 180.0F, correction());
        sendRotation(target);

        place(target);
        return true;
    }

    private void handleTelly() {
        if (mc.player.onGround() && (this.strafeInput != 0.0F || this.forwardInput != 0.0F)) {
            float pitch = this.rotation != null ? this.rotation[1] : mc.player.getXRot();
            float yaw = this.degrees45.getValue() ? snap45(this.rawInputYaw) : this.rawInputYaw;
            requestRotation(new float[]{yaw, pitch}, this.rotationBackSpeed.getValue());
            return;
        }

        this.rotation = getRotation(this.blockPos, this.direction);
        if (this.rotation == null) return;

        float speed = this.rotationSpeed.getValue();
        if (this.rotationMode.is("Hypixel")) {
            speed = this.airTicks <= 1 ? 127.0F : 35.0F;
        } else if (this.rotationMode.is("Heypixel")) {
            speed = this.airTicks <= 1 ? this.rotationSpeed.getValue() : this.rotationSpeed2.getValue();
        }

        requestRotation(this.rotation, speed);
    }

    private void handleNormal() {
        if (this.rotationMode.is("Strict")) {
            if (this.blockPos != null && this.direction != null) {
                float[] target = findRotation(this.blockPos, this.direction,
                        this.rotation != null ? this.rotation
                                : new float[]{mc.player.getYRot(), mc.player.getXRot()});
                if (target != null) this.rotation = target;
            }

            if (this.rotation == null) {
                this.rotation = new float[]{Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F};
            }
            requestRotation(this.rotation, 180.0F);
            return;
        }

        if (this.blockPos == null || this.direction == null) return;

        requestRotation(this.rotation, this.rotationSpeed.getValue());
    }

    private void handleSnap() {
        if (this.blockPos != null) {
            this.snapPitch = this.rotation[1];
            instance.getRotationManager().snap(this, this.rotation, correction());
            return;
        }
        this.snapDelay = 0;
        float[] current = RotationManager.currentRotations;
        if (Float.isNaN(this.snapPitch)) this.snapPitch = current[1];
        float yaw = nearestDiagonalYaw(mc.player.getYRot(), current[0]);
        requestRotation(new float[]{yaw, this.snapPitch}, this.rotationSpeed.getValue());
    }

    @EventTarget
    public void onEarlyPlace(EarlyPlaceEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || this.blockPos == null) return;
        if (this.mode.is("Telly") && this.airTicks <= this.tellyTicks.getValue().intValue()) return;
        if (this.mode.is("Snap") && this.snapDelay < this.snapPlaceDelay.getValue().intValue()) {
            this.snapDelay++;
            return;
        }
        if (place(new float[]{event.getYaw(), event.getPitch()})) {
            event.markPlaced();
            this.snapDelay = 0;
            this.blockPos = null;
            this.direction = null;
        }
    }

    private BlockHitResult raycast(float[] rotation) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(Vec3.directionFromRotation(rotation[1], rotation[0])
                .scale(mc.player.blockInteractionRange()));

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private static float nearestDiagonalYaw(float cameraYaw, float silentYaw) {
        float left = Mth.wrapDegrees(cameraYaw - 45.0F);
        float right = Mth.wrapDegrees(cameraYaw + 45.0F);
        return Math.abs(Mth.wrapDegrees(silentYaw - left)) <= Math.abs(Mth.wrapDegrees(silentYaw - right))
                ? left : right;
    }

    private static float snap45(float yaw) {
        return Mth.wrapDegrees(Math.round(yaw / 45.0F) * 45.0F);
    }

    private void requestRotation(float[] target, float speed) {
        instance.getRotationManager().request(this, target.clone(), speed, correction());
    }

    private void sendRotation(float[] target) {
        if (mc.getConnection() == null) return;

        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(
                RotationManager.toSentYaw(target[0]), target[1],
                mc.player.onGround(), mc.player.horizontalCollision));
    }

    private boolean place(float[] rotations) {
        if (this.blockPos == null || this.direction == null || !canUseBlockResult()) return false;
        if (!mc.level.getBlockState(this.blockPos.relative(this.direction)).canBeReplaced()) return false;
        if (!this.emergencyPlacement && isPlaceDelayed()) return false;

        BlockHitResult hit = raycast(rotations);
        if (hit != null && hit.getBlockPos().equals(this.blockPos) && hit.getDirection() == this.direction) {
            return performPlace(hit.getLocation());
        }
        if (this.mode.is("Snap") || this.rotationMode.is("Strict") || this.raycast.is("Strict")) return false;
        if (this.raycast.is("Normal") && (hit == null || !this.blockPos.equals(hit.getBlockPos()))) return false;
        return performPlace(getFaceCenter(this.blockPos, this.direction));
    }

    private boolean performPlace(Vec3 hitPoint) {
        if (!ActionWindow.tryUse()) return false;

        InteractionHand hand = swap();
        if (hand == null) return false;

        BlockHitResult hit = new BlockHitResult(hitPoint, this.direction, this.blockPos, false);

        InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
        if (result.consumesAction()) {
            swing(hand);
            this.placeTimer.reset();
        }

        swapBack();
        return result.consumesAction();
    }

    private boolean isPlaceDelayed() {
        int min = Math.min(this.placeDelayMin.getValue().intValue(), this.placeDelayMax.getValue().intValue());
        int max = Math.max(this.placeDelayMin.getValue().intValue(), this.placeDelayMax.getValue().intValue());
        int delay = min == max ? min : min + this.random.nextInt(max - min + 1);

        return delay != 0 && !this.placeTimer.hasTimeElapsed(delay);
    }

    private void getBlockInfo() {
        this.lengthSqr = mc.player.blockInteractionRange() * mc.player.blockInteractionRange();
        this.blockPos = null;
        this.direction = null;

        Vec3 eye = mc.player.getEyePosition();
        int baseY = getYLevel();
        BlockPos base = BlockPos.containing(eye.x, baseY, eye.z);
        if (this.mode.is("Snap")) {
            SnapPlacement placement = findSnapPlacement(eye, base);
            if (placement != null) {
                this.blockPos = placement.support();
                this.direction = placement.face();
                this.rotation = placement.rotation();
            }
            return;
        }

        if (!mc.level.getBlockState(base).canBeReplaced()) {
            if (!mc.player.onGround()) return;

            Vec3 intendedMovement = predictMovement();
            Vec3 predictedMovement = mc.player.getDeltaMovement().add(intendedMovement.x, 0.0D,
                    intendedMovement.z);
            double horizontal = Math.hypot(predictedMovement.x, predictedMovement.z);
            if (horizontal < 1.0E-4D) return;
            double lookAhead = 0.75D / horizontal;
            BlockPos next = BlockPos.containing(eye.x + predictedMovement.x * lookAhead, baseY,
                    eye.z + predictedMovement.z * lookAhead);
            if (next.equals(base) || !mc.level.getBlockState(next).canBeReplaced()) return;
            checkBlock(eye, next);
            return;
        }

        if (checkBlock(eye, base)) return;

        for (int d = 1; d <= 6; d++) {
            if (checkBlock(eye, new BlockPos(base.getX(), baseY - d, base.getZ()))) {
                return;
            }

            for (int x = 0; x <= d; x++) {
                for (int z = 0; z <= (d - x); z++) {
                    int y = d - x - z;

                    for (int revX = 0; revX <= 1; revX++) {
                        for (int revZ = 0; revZ <= 1; revZ++) {
                            BlockPos pos = new BlockPos(
                                    base.getX() + (revX == 0 ? x : -x),
                                    baseY - y,
                                    base.getZ() + (revZ == 0 ? z : -z));

                            checkBlock(eye, pos);
                        }
                    }
                }
            }
        }
    }

    private SnapPlacement findSnapPlacement(Vec3 eye, BlockPos base) {
        Vec3 movement = mc.player.getDeltaMovement().add(predictMovement());
        double horizontal = Math.hypot(movement.x, movement.z);
        double scale = horizontal < 1.0E-4D ? 0.0D : this.snapRange.getValue() / horizontal;
        BlockPos next = BlockPos.containing(eye.x + movement.x * scale, base.getY(),
                eye.z + movement.z * scale);
        float[] reference = RotationManager.currentRotations;
        SnapPlacement best = null;
        int minX = Math.min(base.getX(), next.getX());
        int maxX = Math.max(base.getX(), next.getX());
        int minZ = Math.min(base.getZ(), next.getZ());
        int maxZ = Math.max(base.getZ(), next.getZ());

        // Include both adjacent cells when the look-ahead crosses a corner.
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                best = checkSnapBlock(new BlockPos(x, base.getY(), z), reference, best);
            }
        }
        if (best != null || !mc.level.getBlockState(base).canBeReplaced()) return best;

        for (int distance = 1; distance <= 6 && best == null; distance++) {
            for (int x = -distance; x <= distance; x++) {
                int remaining = distance - Math.abs(x);
                for (int z = -remaining; z <= remaining; z++) {
                    int drop = remaining - Math.abs(z);
                    BlockPos target = base.offset(x, -drop, z);
                    if (drop == 0 && target.getX() >= minX && target.getX() <= maxX
                            && target.getZ() >= minZ && target.getZ() <= maxZ) continue;
                    best = checkSnapBlock(target, reference, best);
                }
            }
        }
        return best;
    }

    private SnapPlacement checkSnapBlock(BlockPos target, float[] reference, SnapPlacement best) {
        if (!mc.level.getBlockState(target).canBeReplaced()) return best;

        for (Direction face : Direction.values()) {
            BlockPos support = target.relative(face.getOpposite());
            BlockState state = mc.level.getBlockState(support);
            if (state.getCollisionShape(mc.level, support).isEmpty()
                    || state.getMenuProvider(mc.level, support) != null) continue;

            float[] candidate = findRotation(support, face, reference);
            if (candidate != null && (best == null || betterRotation(candidate, best.rotation(), reference))) {
                best = new SnapPlacement(support, face, candidate);
            }
        }
        return best;
    }

    private boolean checkBlock(Vec3 eye, BlockPos pos) {
        if (pos.getY() > getYLevel()) return false;
        if (!mc.level.getBlockState(pos).canBeReplaced()) return false;

        Vec3 center = Vec3.atCenterOf(pos);
        boolean found = false;
        float[] reference = RotationManager.currentRotations;
        float bestCost = Float.MAX_VALUE;

        for (Direction dir : Direction.values()) {
            Vec3 normal = dir.getUnitVec3();
            Vec3 hitPoint = center.add(normal.scale(0.5D));
            BlockPos support = pos.relative(dir);

            BlockState state = mc.level.getBlockState(support);
            if (state.getCollisionShape(mc.level, support).isEmpty()) continue;
            if (state.getMenuProvider(mc.level, support) != null) continue;

            Direction face = dir.getOpposite();
            Vec3 relevant = hitPoint.subtract(eye);

            if (relevant.lengthSqr() > this.lengthSqr) continue;
            if (relevant.dot(normal) < 0.0D) continue;
            if (face == Direction.UP && moving() && !jumpKeyDown()) continue;

            float[] candidate = findRotation(support, face, reference);
            if (candidate == null) continue;

            float cost = aimCost(candidate, reference);
            if (cost >= bestCost) continue;
            bestCost = cost;
            this.blockPos = support;
            this.direction = face;
            this.rotation = candidate;
            found = true;
        }

        if (found) this.lengthSqr = eye.distanceToSqr(getFaceCenter(this.blockPos, this.direction));
        return found;
    }

    private float[] getRotation(BlockPos pos, Direction face) {
        if (this.rotation == null) {
            return new float[]{Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F};
        }
        if (!onAir() || pos == null || face == null) return this.rotation;

        return findRotation(pos, face, this.rotation);
    }

    private float aimCost(float[] candidate, float[] reference) {
        return Math.abs(Mth.wrapDegrees(candidate[0] - reference[0])) + Math.abs(candidate[1] - reference[1]);
    }

    private boolean betterRotation(float[] candidate, float[] best, float[] reference) {
        if (best == null) return true;
        boolean snap = this.mode.is("Snap");
        if (snap) {
            boolean candidateKeepsSprint = preservesSprint(candidate[0]);
            if (candidateKeepsSprint != preservesSprint(best[0])) return candidateKeepsSprint;
        }
        int byDistance = Float.compare(aimCost(candidate, reference), aimCost(best, reference));
        if (byDistance != 0 || !snap || !this.degrees45.getValue()) return byDistance < 0;
        float cameraYaw = mc.player.getYRot();
        return Math.abs(Mth.wrapDegrees(candidate[0] - nearestDiagonalYaw(cameraYaw, candidate[0])))
                < Math.abs(Mth.wrapDegrees(best[0] - nearestDiagonalYaw(cameraYaw, best[0])));
    }

    private boolean preservesSprint(float yaw) {
        if (correction() != MovementCorrection.Silent) return this.forwardInput > 0.0F;
        float delta = Mth.wrapDegrees(mc.player.getYRot() - yaw);
        return MovementUtil.correctedForward(this.forwardInput, this.strafeInput, delta) > 0;
    }

    private float[] findRotation(BlockPos pos, Direction face, float[] reference) {
        if (mc.level == null || mc.player == null) return null;

        BlockState state = mc.level.getBlockState(pos);
        var shape = state.getShape(mc.level, pos);
        if (shape.isEmpty()) return null;
        AABB bounds = shape.bounds();
        if (bounds.maxX <= bounds.minX || bounds.maxY <= bounds.minY || bounds.maxZ <= bounds.minZ) return null;

        Vec3 eye = mc.player.getEyePosition();

        if (!this.mode.is("Snap") && this.rotationMode.is("Strict")) {
            float[] centerRotation = PlaceInfo.rotationTo(eye, getFaceCenter(pos, face));
            BlockHitResult centerHit = raycast(centerRotation);
            if (centerHit != null && centerHit.getBlockPos().equals(pos)
                    && centerHit.getDirection() == face) return centerRotation;
        }

        boolean snap = this.mode.is("Snap");
        float[] best = snap && hitsFace(raycast(reference), pos, face) ? reference : null;
        double[] samples = snap ? EDGE_SAMPLES : FACE_SAMPLES;

        for (double u : samples) {
            for (double v : samples) {
                double x = pos.getX() + (bounds.minX + bounds.maxX) * 0.5D;
                double y = pos.getY() + (bounds.minY + bounds.maxY) * 0.5D;
                double z = pos.getZ() + (bounds.minZ + bounds.maxZ) * 0.5D;
                switch (face) {
                    case WEST -> {
                        x = pos.getX() + bounds.minX;
                        y = pos.getY() + bounds.minY + (bounds.maxY - bounds.minY) * u;
                        z = pos.getZ() + bounds.minZ + (bounds.maxZ - bounds.minZ) * v;
                    }
                    case EAST -> {
                        x = pos.getX() + bounds.maxX;
                        y = pos.getY() + bounds.minY + (bounds.maxY - bounds.minY) * u;
                        z = pos.getZ() + bounds.minZ + (bounds.maxZ - bounds.minZ) * v;
                    }
                    case DOWN -> {
                        x = pos.getX() + bounds.minX + (bounds.maxX - bounds.minX) * u;
                        y = pos.getY() + bounds.minY;
                        z = pos.getZ() + bounds.minZ + (bounds.maxZ - bounds.minZ) * v;
                    }
                    case UP -> {
                        x = pos.getX() + bounds.minX + (bounds.maxX - bounds.minX) * u;
                        y = pos.getY() + bounds.maxY;
                        z = pos.getZ() + bounds.minZ + (bounds.maxZ - bounds.minZ) * v;
                    }
                    case NORTH -> {
                        x = pos.getX() + bounds.minX + (bounds.maxX - bounds.minX) * u;
                        y = pos.getY() + bounds.minY + (bounds.maxY - bounds.minY) * v;
                        z = pos.getZ() + bounds.minZ;
                    }
                    case SOUTH -> {
                        x = pos.getX() + bounds.minX + (bounds.maxX - bounds.minX) * u;
                        y = pos.getY() + bounds.minY + (bounds.maxY - bounds.minY) * v;
                        z = pos.getZ() + bounds.maxZ;
                    }
                }

                float[] candidate = PlaceInfo.rotationTo(eye, x, y, z);
                if (betterRotation(candidate, best, reference) && hitsFace(raycast(candidate), pos, face)) {
                    best = candidate;
                }
            }
        }

        return best;
    }

    private static boolean hitsFace(BlockHitResult hit, BlockPos pos, Direction face) {
        return hit != null && hit.getBlockPos().equals(pos) && hit.getDirection() == face;
    }

    private static Vec3 getFaceCenter(BlockPos pos, Direction face) {
        return Vec3.atCenterOf(pos).add(face.getUnitVec3().scale(0.5D));
    }

    private boolean onAir() {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos base = BlockPos.containing(eye.x, getYLevel(), eye.z);

        return mc.level.getBlockState(base).canBeReplaced();
    }

    private int getYLevel() {
        int current = Mth.floor(mc.player.getY()) - 1;

        if (this.keepY.getValue()) {
            if (Math.abs(this.yLevel - current) <= 1.25D) {
                return this.yLevel;
            }
            return current;
        }

        if (!jumpKeyDown() && moving() && this.mode.is("Telly")
                && Math.abs(this.yLevel - current) <= 1.25D) {
            return this.yLevel;
        }

        return current;
    }

    private Vec3 predictMovement() {
        float strafe = inputAxis(mc.options.keyLeft.isDown(), mc.options.keyRight.isDown()) * 0.98F;
        float forward = inputAxis(mc.options.keyUp.isDown(), mc.options.keyDown.isDown()) * 0.98F;

        float magnitude = strafe * strafe + forward * forward;
        if (magnitude < 1.0E-4F) return Vec3.ZERO;

        float scale = allowedHorizontalDistance() / Math.max(Mth.sqrt(magnitude), 1.0F);
        strafe *= scale;
        forward *= scale;

        float sin = Mth.sin(mc.player.getYRot() * ((float) Math.PI / 180.0F));
        float cos = Mth.cos(mc.player.getYRot() * ((float) Math.PI / 180.0F));

        return new Vec3(strafe * cos - forward * sin, 0.0D, forward * cos + strafe * sin);
    }

    private float allowedHorizontalDistance() {
        BlockPos below = mc.player.getBlockPosBelowThatAffectsMyMovement();
        float friction = mc.level.getBlockState(below).getBlock().getFriction();

        return mc.player.getSpeed() * (0.21600002F / (friction * friction * friction));
    }

    private static float inputAxis(boolean positive, boolean negative) {
        if (positive == negative) return 0.0F;
        return positive ? 1.0F : -1.0F;
    }

    private void updateSneak() {
        BlockPos under = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.1D, mc.player.getZ());

        if (mc.level.getBlockState(under).isAir()) {
            if (mc.player.onGround()) mc.options.keyShift.setDown(true);
        } else if (mc.player.onGround()) {
            mc.options.keyShift.setDown(false);
        }
    }

    private double predictY(int ticks) {
        double y = mc.player.getY();
        double motion = mc.player.getDeltaMovement().y;

        for (int i = 0; i < ticks; i++) {
            motion = (motion - 0.08D) * 0.98D;
            y += motion;
        }

        return y;
    }

    private int findBlockSlot() {
        if (ItemUtils.isValidBlock(mc.player.getOffhandItem())) {
            return OFFHAND;
        }

        return bestBlockSlot();
    }

    private int bestBlockSlot() {
        int current = mc.player.getInventory().getSelectedSlot();

        if (this.switchMode.is("Normal")) {
            for (int slot = 0; slot < 9; slot++) {
                if (ItemUtils.isValidBlock(mc.player.getInventory().getItem(slot))) return slot;
            }
            return NO_BLOCK;
        }

        if (this.switchMode.is("Threshold")) {
            ItemStack held = mc.player.getInventory().getItem(current);
            if (ItemUtils.isValidBlock(held) && held.getCount() > this.switchThreshold.getValue()) {
                return current;
            }
        }

        int best = NO_BLOCK;
        int bestCount = -1;
        int bestDistance = Integer.MAX_VALUE;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (!ItemUtils.isValidBlock(stack)) continue;

            int count = stack.getCount();
            int distance = Math.abs(slot - current);

            if (count > bestCount || (count == bestCount && distance < bestDistance)) {
                bestCount = count;
                bestDistance = distance;
                best = slot;
            }
        }

        return best;
    }

    private int getBlockCount() {
        int total = 0;

        if (ItemUtils.isValidBlock(mc.player.getOffhandItem())) {
            total += mc.player.getOffhandItem().getCount();
        }

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (ItemUtils.isValidBlock(stack)) {
                total += stack.getCount();
            }
        }

        return total;
    }

    private boolean canUseBlockResult() {
        if (this.blockSlot == OFFHAND) {
            return ItemUtils.isValidBlock(mc.player.getOffhandItem());
        }
        if (this.blockSlot < 0) {
            return false;
        }
        if (this.swapMode.is("None")) {
            return ItemUtils.isValidBlock(mc.player.getInventory().getSelectedItem());
        }

        return true;
    }

    private InteractionHand swap() {
        if (this.blockSlot == OFFHAND) {
            return ItemUtils.isValidBlock(mc.player.getOffhandItem()) ? InteractionHand.OFF_HAND : null;
        }
        if (this.blockSlot < 0) return null;

        if (this.swapMode.is("None")) {
            return ItemUtils.isValidBlock(mc.player.getInventory().getSelectedItem())
                    ? InteractionHand.MAIN_HAND : null;
        }

        int selected = mc.player.getInventory().getSelectedSlot();
        if (this.blockSlot == selected) {
            return InteractionHand.MAIN_HAND;
        }
        if (PacketOrderGuard.isDirty()) return null;

        if (this.previousSlot < 0) {
            this.previousSlot = selected;
        }

        mc.player.getInventory().setSelectedSlot(this.blockSlot);
        syncSelectedSlot();

        if (this.swapMode.is("Silent")) {
            this.restoreAfterPlace = true;
        } else if (this.swapBack.getValue()) {
            this.restoreOnDisable = true;
        }

        return InteractionHand.MAIN_HAND;
    }

    private void swapBack() {
        if (this.restoreAfterPlace) {
            this.restorePending = true;
        }
    }

    private void restorePendingSlot() {
        if (!this.restorePending || PacketOrderGuard.isDirty()) return;

        this.restorePending = false;
        restoreSlot();
    }

    private void restoreSlot() {
        if (this.previousSlot >= 0 && this.previousSlot < 9) {
            mc.player.getInventory().setSelectedSlot(this.previousSlot);
            syncSelectedSlot();
        }

        this.previousSlot = -1;
        this.restoreAfterPlace = false;
        this.restoreOnDisable = false;
    }

    private void syncSelectedSlot() {
        if (mc.gameMode != null) {
            ((MultiPlayerGameModeAccessor) mc.gameMode).callSyncSelectedSlot();
        }
    }

    private void swing(InteractionHand hand) {
        switch (this.swingMode.getValue()) {
            case "Client" -> mc.player.swing(hand);
            case "Server" -> {
                if (mc.getConnection() != null) {
                    mc.getConnection().send(new ServerboundSwingPacket(hand));
                }
            }
            default -> {
            }
        }
    }

    @EventTarget
    public void onMoveInput(MoveInputEvent event) {
        if (mc.player == null) return;

        this.forwardInput = event.getForward();
        this.strafeInput = event.getStrafe();

        float moveYaw = (float) Math.toDegrees(Math.atan2(-this.strafeInput, this.forwardInput));
        this.rawInputYaw = Mth.wrapDegrees(Math.round(mc.player.getYRot() + moveYaw));

        if (this.mode.is("Telly") && mc.player.onGround() && !jumpKeyDown() && walking()) {
            event.setJumping(true);
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!this.toggleOnTeleport.getValue()) return;

        if (event.getType() == PacketEvent.Type.Send
                && event.getPacket() instanceof ServerboundUseItemPacket packet) {
            ItemStack used = mc.player != null ? mc.player.getItemInHand(packet.getHand()) : ItemStack.EMPTY;
            if (used.is(net.minecraft.world.item.Items.ENDER_PEARL)) {
                this.pearlSent = true;
            }
            return;
        }

        if (event.getType() == PacketEvent.Type.Received
                && event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            if (this.pearlSent) {
                this.pearlSent = false;
                setEnabled(false);
            }
        }
    }

    @EventTarget
    public void onWorldChange(WorldEvent event) {
        resetState();
        setSuffix(this.mode.getValue());
    }

    private boolean auraBusy() {
        if (instance == null || instance.getModuleManager() == null) return false;

        KillAura aura = instance.getModuleManager().getModule(KillAura.class);
        return aura != null && aura.isEnabled() && aura.getTarget() != null;
    }

    private boolean moving() {
        Vec3 velocity = mc.player.getDeltaMovement();
        return Math.abs(velocity.x) > 0.005D || Math.abs(velocity.z) > 0.005D;
    }

    private boolean walking() {
        return Math.abs(this.forwardInput) > 0.01F || Math.abs(this.strafeInput) > 0.01F;
    }

    private boolean jumpKeyDown() {
        return mc.options.keyJump.isDown();
    }

    private MovementCorrection correction() {
        return switch (this.moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

}
