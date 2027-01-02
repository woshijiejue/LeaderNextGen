package cn.leader.module.impl.player;

import cn.leader.util.IMinecraft;
import cn.leader.util.player.VisibleFaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.*;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/** Find an exposed piece of a block outline, then test representable Minecraft look vectors. */
public final class BedAim implements IMinecraft {
    record Look(BlockPos pos, float yaw, float pitch) {}

    private final Vec3 eye;
    private final double reach;
    private final Set<BlockPos> obstacles = new LinkedHashSet<>();
    private static final float STEP = 360F / 65536F;
    private static final int[] OFFSETS = {0, -1, 1};

    BedAim(Vec3 eye, double reach) {
        this.eye = eye;
        this.reach = reach;
    }

    Set<BlockPos> obstacles() {
        return obstacles;
    }

    private ClipContext outline(Vec3 end) {
        return new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player);
    }

    private BlockHitResult cast(float yaw, float pitch, double length) {
        Vec3 end = eye.add(mc.player.calculateViewVector(pitch, yaw).scale(length));
        return mc.level.clip(outline(end));
    }

    BlockHitResult confirm(BlockPos pos, float yaw, float pitch) {
        BlockHitResult hit = cast(yaw, pitch, reach + .001);
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos) || hit.isInside()
                || eye.distanceToSqr(hit.getLocation()) > reach * reach) return null;
        Vec3 point = hit.getLocation();
        var entity = ProjectileUtil.getEntityHitResult(mc.player, eye, point, new AABB(eye, point).inflate(1),
                e -> !e.isSpectator() && e.isPickable(), eye.distanceToSqr(point));
        return entity == null ? hit : null;
    }

    Look find(BlockPos pos) {
        int remaining = 96;
        var shape = outline(eye).getBlockShape(mc.level.getBlockState(pos), mc.level, pos);
        if (shape.isEmpty()) return null;
        // A bed can be outside reach while a cover block on the same ray is reachable.
        double length = eye.distanceTo(Vec3.atCenterOf(pos)) + 1;
        var parts = new java.util.ArrayList<>(shape.toAabbs());
        // Voxel decomposition may split the mattress at its legs. Clip the continuous top first.
        // Every candidate still has to hit the actual outline.
        if (parts.size() > 1 && mc.level.getBlockState(pos).getBlock() instanceof BedBlock)
            parts.addFirst(shape.bounds());
        for (AABB part : parts) {
            AABB box = part.move(pos).move(-eye.x, -eye.y, -eye.z);
            var visible = new VisibleFaces(box);
            Set<BlockPos> removed = new HashSet<>();
            while (remaining > 0 && !visible.faces().isEmpty()) {
                BlockPos blocker = null;
                for (var face : visible.faces()) {
                    Vec3 delta = VisibleFaces.center(face);
                    if (delta.lengthSqr() > reach * reach && VisibleFaces.closestEdge(face).lengthSqr() <= reach * reach)
                        delta = VisibleFaces.closestEdge(face).lerp(delta, .00001);
                    float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                    float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
                    // Adjacent trig table entries can land on opposite sides of a subpixel edge.
                    for (int i = 0; i < 10 && remaining > 0; i++) {
                        int index = Math.max(0, i - 1);
                        float y = yaw + OFFSETS[index % 3] * STEP;
                        float p = Math.clamp(pitch + OFFSETS[index / 3] * STEP, -90F, 90F);
                        if (i > 0) {
                            y = Math.copySign(((int) (Math.abs(y) / STEP) + .5F) * STEP, y);
                            p = Math.clamp(Math.copySign(((int) (Math.abs(p) / STEP) + .5F) * STEP, p), -90F, 90F);
                        }
                        BlockHitResult hit = cast(y, p, length);
                        remaining--;
                        if (hit.getType() != HitResult.Type.BLOCK) continue;
                        BlockPos at = hit.getBlockPos();
                        if (at.equals(pos)) {
                            if (!hit.isInside() && eye.distanceToSqr(hit.getLocation()) <= reach * reach)
                                return new Look(pos, y, p);
                            break;
                        }
                        if (eye.distanceToSqr(hit.getLocation()) > delta.lengthSqr() + 1e-6) continue;
                        if (eye.distanceToSqr(hit.getLocation()) <= reach * reach) obstacles.add(at);
                        if (!removed.contains(at)) {
                            blocker = at;
                            break;
                        }
                    }
                }
                if (blocker == null) break;
                removed.add(blocker);
                var cover = outline(eye).getBlockShape(mc.level.getBlockState(blocker), mc.level, blocker);
                for (AABB b : cover.toAabbs()) visible.subtract(b.move(blocker).move(-eye.x, -eye.y, -eye.z));
            }
        }
        return null;
    }
}
