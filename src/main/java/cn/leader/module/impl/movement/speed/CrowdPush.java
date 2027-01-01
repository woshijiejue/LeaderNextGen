package cn.leader.module.impl.movement.speed;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class CrowdPush {
    private static final double ROOM_EACH = 0.08;
    private static final double SAFETY = 0.95;
    private static final double RANGE = 0.1;
    private static final double ROUNDING = 0.003;

    private Vec3 velocity;
    private int movedAge;

    void push(LocalPlayer player, Vec3 course, double limit) {
        boolean known = this.velocity != null && this.movedAge == player.tickCount - 1;

        if (!known || course.lengthSqr() < 0.5 || player.onGround() && player.input.keyPresses.jump()) {
            return;
        }

        Vec3 now = player.getDeltaMovement();
        double room = countCrowd(player, now) * ROOM_EACH * SAFETY;
        double pushed = Math.max(Math.abs(now.x - this.velocity.x), Math.abs(now.z - this.velocity.z));

        if (room == 0.0 || pushed > room + ROUNDING) {
            return;
        }

        double missing = limit - this.velocity.dot(course);
        double gain = Math.min(missing, room / Math.max(Math.abs(course.x), Math.abs(course.z)));

        if (gain > 0.0) {
            player.setDeltaMovement(this.velocity.x + course.x * gain, now.y, this.velocity.z + course.z * gain);
        }
    }

    void remember(LocalPlayer player) {
        this.velocity = player.getDeltaMovement();
        this.movedAge = player.tickCount;
    }

    void forget() {
        this.velocity = null;
    }

    private static int countCrowd(LocalPlayer player, Vec3 movement) {
        AABB way = player.getBoundingBox().expandTowards(movement.x, 0.0, movement.z).inflate(RANGE);
        return player.level().getEntitiesOfClass(LivingEntity.class, way, entity -> pushes(entity, player)).size();
    }

    private static boolean pushes(LivingEntity entity, LocalPlayer player) {
        return entity != player && entity.isPushable() && !entity.is(EntityTypes.PARROT) && EntitySelector.pushableBy(entity).test(player);
    }
}
