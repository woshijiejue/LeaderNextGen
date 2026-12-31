package cn.leader.module.impl.player;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.player.RotationUtil;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

public final class ChestAura extends Module {
    private final NumberValue range = new NumberValue("Range", 4F, 1F, 6F, 0.1F);
    private final NumberValue fov = new NumberValue("FOV", 180F, 10F, 360F, 5F);
    private final NumberValue delay = new NumberValue("Delay", 250F, 0F, 2000F, 25F);
    private final BoolValue chestStealerCheck = new BoolValue("ChestStealer Check", false);
    private final BoolValue killAuraCheck = new BoolValue("KillAura Check", true);
    private final BoolValue wallCheck = new BoolValue("Wall Check", true);
    private final BoolValue rayCheck = new BoolValue("Ray Check", true);
    private final BoolValue scaffoldCheck = new BoolValue("Scaffold Check", true);
    private final BoolValue enderChest = new BoolValue("Ender Chest", false);

    private static final long MENU_TIMEOUT_NS = 2_000_000_000L;
    private final Set<BlockPos> visited = new HashSet<>();
    private WeakReference<ClientLevel> level = new WeakReference<>(null);
    private BlockPos aimed;
    private BlockPos planned;
    private boolean awaitingMenu;
    private long lastUse;
    private boolean inChest;

    private record Aim(BlockPos pos, float yaw, float pitch, double distanceSq) {}

    public ChestAura() {
        super("ChestAura", Category.Player);
        setDescription("Silently aim at visible chests and open each once. Delay is in milliseconds.");
    }

    @Override
    public void onDisable() {
        instance.getRotationManager().clearRequest(this);
        reset(null);
    }

    private void reset(ClientLevel current) {
        planned = null;
        level = new WeakReference<>(current);
        aimed = null;
        awaitingMenu = false;
        inChest = false;
        lastUse = 0L;
        visited.clear();
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        planned = null;
        instance.getRotationManager().clearRequest(this);
        if (!level.refersTo(mc.level)) reset(mc.level);
        if (event.isCancelled() || mc.player == null || mc.level == null || mc.gameMode == null
                || waiting(System.nanoTime()) || !canOpen()) {
            aimed = null;
            return;
        }

        Vec3 eye = mc.player.getEyePosition();
        double reach = Math.min(range.getValue(), mc.player.blockInteractionRange());
        Aim target = nearest(eye, reach);
        if (target == null) {
            aimed = null;
            return;
        }
        planned = target.pos;
        instance.getRotationManager().request(this, new float[]{target.yaw, target.pitch}, 180F,
                MovementCorrection.Silent, SmoothMode.LINEAR, Priority.LOW);
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onMotion(MotionEvent event) {
        if (!event.isPre()) return;
        var rotations = instance.getRotationManager();
        BlockPos pos = planned;
        planned = null;
        if (event.isCancelled() || pos == null || !rotations.isActiveFor(this) || mc.player == null || mc.level == null || mc.gameMode == null
                || !level.refersTo(mc.level) || !canOpen()) {
            aimed = null;
            return;
        }
        Vec3 eye = mc.player.getEyePosition();
        double reach = Math.min(range.getValue(), mc.player.blockInteractionRange());
        // PRE runs before the movement packet. Let the previous aim reach the server first.
        BlockPos previous = aimed;
        aimed = pos;
        if (!pos.equals(previous)) return;
        float[] last = rotations.getServerRotation();
        if (!available(pos) || !withinFov(last[0])) return;
        BlockHitResult hit = trace(pos, eye, last[0], last[1], reach);
        if (!hits(hit, pos)) return;
        if (rayCheck.getValue()) {
            if (!withinFov(event.getYaw()) || !Float.isFinite(event.getPitch())) return;
            BlockHitResult current = trace(pos, eye, event.getYaw(), event.getPitch(), reach);
            if (!hits(current, pos) || current.getDirection() != hit.getDirection()) return;
        }
        if (!ActionWindow.tryUse()) return;
        aimed = null;
        lastUse = System.nanoTime();
        InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        // Reserve both halves before the menu arrives. An instant close or a denied
        // request must not trap the player in a loop clicking the same chest.
        remember(pos);
        awaitingMenu = result.consumesAction();
        if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.CLIENT) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private boolean waiting(long now) {
        if (mc.player.containerMenu instanceof ChestMenu) {
            if (!inChest && !awaitingMenu && mc.hitResult instanceof BlockHitResult hit
                    && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockEntity(hit.getBlockPos()) instanceof LidBlockEntity) {
                remember(hit.getBlockPos());
            }
            inChest = true;
            awaitingMenu = false;
            return true;
        }
        inChest = false;
        long elapsed = now - lastUse;
        if (awaitingMenu && elapsed < MENU_TIMEOUT_NS) return true;
        awaitingMenu = false;
        return lastUse != 0L && elapsed < delay.getValue().longValue() * 1_000_000L;
    }

    private boolean canOpen() {
        if (mc.gui.screen() != null || mc.player.containerMenu != mc.player.inventoryMenu
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isPassenger()
                || mc.player.isUsingItem() || mc.player.isSecondaryUseActive() || mc.gameMode.isDestroying()
                || mc.options.keyUse.isDown() || mc.options.keyAttack.isDown() || BlinkUtils.blinking()
                || ActionWindow.isUsed() || ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()) return false;
        var stealer = getModule(ChestStealer.class);
        if (chestStealerCheck.getValue() && (!stealer.isEnabled() || stealer.isWorking())) return false;
        var aura = getModule(KillAura.class);
        if (killAuraCheck.getValue() && aura.isEnabled() && aura.getTarget() != null) return false;
        var scaffold = getModule(Scaffold.class);
        if (scaffoldCheck.getValue() && scaffold.isEnabled()) return false;
        var rotations = instance.getRotationManager();
        return !rotations.isActive() || rotations.isActiveFor(this) || (!killAuraCheck.getValue() && rotations.isActiveFor(aura))
                || (!scaffoldCheck.getValue() && rotations.isActiveFor(scaffold));
    }

    private Aim nearest(Vec3 eye, double reach) {
        Aim best = null;
        int minX = SectionPos.blockToSectionCoord(eye.x - reach), maxX = SectionPos.blockToSectionCoord(eye.x + reach);
        int minZ = SectionPos.blockToSectionCoord(eye.z - reach), maxZ = SectionPos.blockToSectionCoord(eye.z + reach);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = mc.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                for (var entity : chunk.getBlockEntities().values()) {
                    BlockPos pos = entity.getBlockPos();
                    if (!pos.closerToCenterThan(eye, reach + 1D) || !available(pos)) continue;
                    var shape = entity.getBlockState().getShape(mc.level, pos);
                    if (shape.isEmpty()) continue;
                    AABB bounds = shape.bounds().move(pos);
                    if (bounds.distanceToSqr(eye) > reach * reach) continue;
                    Aim aim = findAim(pos, eye, bounds, reach);
                    if (aim == null) continue;
                    if (pos.equals(aimed)) return aim;
                    if (best == null || aim.distanceSq < best.distanceSq) best = aim;
                }
            }
        }
        return best;
    }

    private boolean available(BlockPos pos) {
        if (visited.contains(pos) || !mc.level.getWorldBorder().isWithinBounds(pos)) return false;
        var entity = mc.level.getBlockEntity(pos);
        if (!(entity instanceof ChestBlockEntity || enderChest.getValue() && entity instanceof EnderChestBlockEntity)
                || entity.isRemoved() || !(entity instanceof LidBlockEntity lid) || lid.getOpenNess(1F) > 0F) return false;
        BlockPos other = partner(pos, entity.getBlockState());
        return !ChestBlock.isChestBlockedAt(mc.level, pos)
                && (other == null || !visited.contains(other) && !ChestBlock.isChestBlockedAt(mc.level, other));
    }

    private boolean withinFov(float yaw) {
        return Math.abs(Mth.wrapDegrees(yaw - mc.player.getYRot())) <= fov.getValue() * 0.5F;
    }

    private Aim findAim(BlockPos pos, Vec3 eye, AABB bounds, double reach) {
        Aim center = aimAt(pos, eye, bounds.getCenter(), reach);
        if (center != null) return center;
        // An adjacent block can hide the center without hiding the whole chest.
        AABB inside = bounds.deflate(0.035);
        for (int i = 0; i < 8; i++) {
            Vec3 corner = new Vec3((i & 1) == 0 ? inside.minX : inside.maxX,
                    (i & 2) == 0 ? inside.maxY : inside.minY, (i & 4) == 0 ? inside.minZ : inside.maxZ);
            Aim aim = aimAt(pos, eye, corner, reach);
            if (aim != null) return aim;
        }
        return null;
    }

    private Aim aimAt(BlockPos pos, Vec3 eye, Vec3 point, double reach) {
        float[] angles = RotationUtil.getRotations(eye, point);
        if (!withinFov(angles[0])) return null;
        BlockHitResult hit = trace(pos, eye, angles[0], angles[1], reach);
        return hits(hit, pos) ? new Aim(pos, angles[0], angles[1], eye.distanceToSqr(hit.getLocation())) : null;
    }

    private BlockHitResult trace(BlockPos pos, Vec3 eye, float yaw, float pitch, double reach) {
        Vec3 end = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(reach));
        if (!wallCheck.getValue() && !rayCheck.getValue()) {
            return mc.level.getBlockState(pos).getShape(mc.level, pos).clip(eye, end, pos);
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (rayCheck.getValue() && hits(hit, pos)) {
            Vec3 point = hit.getLocation();
            double distanceSq = eye.distanceToSqr(point);
            var entity = ProjectileUtil.getEntityHitResult(mc.player, eye, point, new AABB(eye, point).inflate(1D),
                    candidate -> !candidate.isSpectator() && candidate.isPickable(), distanceSq);
            if (entity != null && eye.distanceToSqr(entity.getLocation()) < distanceSq) return null;
        }
        return hit;
    }

    private static boolean hits(BlockHitResult hit, BlockPos pos) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK && !hit.isInside() && hit.getBlockPos().equals(pos);
    }

    private void remember(BlockPos pos) {
        visited.add(pos.immutable());
        BlockPos other = partner(pos, mc.level.getBlockState(pos));
        if (other != null) visited.add(other);
    }

    private BlockPos partner(BlockPos pos, BlockState state) {
        if (!state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
        var direction = ChestBlock.getConnectedDirection(state);
        BlockPos other = pos.relative(direction);
        var adjacent = mc.level.getBlockState(other);
        return adjacent.is(state.getBlock()) && adjacent.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && ChestBlock.getConnectedDirection(adjacent) == direction.getOpposite() ? other : null;
    }
}
