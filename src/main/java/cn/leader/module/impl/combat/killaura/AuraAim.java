package cn.leader.module.impl.combat.killaura;

import cn.leader.util.player.VisibleFaces;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One target, one eye position, one update. Never reuse a hit after rotation or movement. */
public final class AuraAim {
    // Mth.sin/cos index a 65536-entry table. A single float ULP usually produces the same ray.
    private static final float ANGLE_STEP = 360F / 65536F;
    private static final int MAX_TRACES = 64;
    private static final int MAX_OBSTACLES = 16;
    private enum Ray { MISS, VISIBLE, THROUGH_WALL }

    private final LocalPlayer player;
    private final LivingEntity target;
    private final Vec3 eye;
    private final AABB box;
    private final double reach;
    private final double wallReach;
    private int traces;
    private HitResult obstacle;
    private float[] wallAim;

    public AuraAim(LocalPlayer player, LivingEntity target, double reach, double wallReach) {
        this.player = player;
        this.target = target;
        this.eye = player.getEyePosition();
        this.box = target.getBoundingBox();
        this.reach = reach;
        this.wallReach = wallReach;
    }

    public float[] find(boolean exposed, float[] current) {
        if (box.contains(eye)) return trace(current[0], current[1]) != Ray.MISS ? current.clone() : null;
        Vec3 center = box.getCenter();
        double height = box.getYsize();
        double y = Math.clamp(eye.y, box.minY + height * .25D, box.maxY - height * .25D);
        Vec3 preferred = new Vec3(center.x, y, center.z);
        float[] aim = probe(preferred.subtract(eye), false);
        if (aim != null) return aim;

        Vec3 nearest = new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY),
                Math.clamp(eye.z, box.minZ, box.maxZ));
        aim = probe(nearest.subtract(eye), obstacle == null);
        if (aim != null) return aim;
        if (!exposed) return wallAim;
        if (trace(current[0], current[1]) == Ray.VISIBLE) return current.clone();

        VisibleFaces visible = new VisibleFaces(relative(box));
        Set<Object> removed = new HashSet<>();
        while (traces < MAX_TRACES && removed.size() < MAX_OBSTACLES) {
            if (obstacle != null) subtract(visible, removed, obstacle);
            obstacle = null;
            for (List<Vec3> face : visible.faces()) {
                Vec3 point = VisibleFaces.center(face);
                if (point.lengthSqr() > reach * reach) point = VisibleFaces.closestEdge(face);
                aim = probe(point, true);
                if (aim != null) return aim;
                if (obstacle != null && !removed.contains(key(obstacle))) break;
                obstacle = null;
                if (traces >= MAX_TRACES) break;
            }
            if (obstacle == null) break;
        }
        return wallAim;
    }

    private AABB relative(AABB bounds) {
        return bounds.move(-eye.x, -eye.y, -eye.z);
    }

    private static Object key(HitResult hit) {
        return hit instanceof BlockHitResult block ? block.getBlockPos() : ((EntityHitResult) hit).getEntity();
    }

    private void subtract(VisibleFaces visible, Set<Object> removed, HitResult hit) {
        removed.add(key(hit));
        if (hit instanceof EntityHitResult entityHit) {
            Entity other = entityHit.getEntity();
            visible.subtract(relative(other.getBoundingBox().inflate(other.getPickRadius())));
        } else {
            BlockPos pos = ((BlockHitResult) hit).getBlockPos();
            ClipContext context = outline(hit.getLocation());
            var shape = context.getBlockShape(player.level().getBlockState(pos), player.level(), pos);
            for (AABB part : shape.toAabbs()) {
                visible.subtract(relative(part.move(pos)));
                if (visible.faces().isEmpty()) break;
            }
        }
    }

    private float[] probe(Vec3 delta, boolean neighbors) {
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        if (trace(yaw, pitch) == Ray.VISIBLE) return new float[]{yaw, pitch};
        if (!neighbors) return null;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1 && traces < MAX_TRACES; y++) {
                if (x == 0 && y == 0) continue;
                float nextYaw = Mth.wrapDegrees(yaw + x * ANGLE_STEP);
                float nextPitch = Math.clamp(pitch + y * ANGLE_STEP, -90F, 90F);
                if (trace(nextYaw, nextPitch) == Ray.VISIBLE) return new float[]{nextYaw, nextPitch};
            }
        }
        return null;
    }

    private ClipContext outline(Vec3 end) {
        return new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player);
    }

    private Ray trace(float yaw, float pitch) {
        traces++;
        Vec3 direction = player.calculateViewVector(pitch, yaw);
        // AABB.clip excludes its endpoint. Extend the segment, then enforce the
        // configured distance on the actual entry point, including at exact reach.
        Vec3 delta = direction.scale(reach + 1D);
        Vec3 end = eye.add(delta);
        Vec3 point = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
        if (point == null || eye.distanceToSqr(point) > reach * reach) return Ray.MISS;
        BlockHitResult block = player.level().clip(outline(end));
        boolean blocked = block.getType() == HitResult.Type.BLOCK
                && eye.distanceToSqr(block.getLocation()) <= eye.distanceToSqr(point);
        if (blocked) {
            obstacle = block;
            if (wallReach <= 0D || eye.distanceToSqr(point) > wallReach * wallReach) return Ray.MISS;
        }
        AABB area = player.getBoundingBox().expandTowards(delta).inflate(1D);
        EntityHitResult picked = ProjectileUtil.getEntityHitResult(player, eye, end, area,
                EntitySelector.CAN_BE_PICKED, delta.lengthSqr());
        if (picked == null || picked.getEntity() != target) {
            if (picked != null) obstacle = picked;
            return Ray.MISS;
        }
        if (blocked && wallAim == null) wallAim = new float[]{yaw, pitch};
        return blocked ? Ray.THROUGH_WALL : Ray.VISIBLE;
    }
}
