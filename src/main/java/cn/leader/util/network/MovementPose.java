package cn.leader.util.network;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

/** Position and look in packet order. A status-only packet changes neither. */
public record MovementPose(Vec3 position, float yaw, float pitch) {
    public static final MovementPose UNKNOWN = new MovementPose(null, Float.NaN, Float.NaN);

    public MovementPose after(ServerboundMovePlayerPacket move) {
        if (!move.hasPosition() && !move.hasRotation()) return this;
        Vec3 next = move.hasPosition() ? new Vec3(move.getX(0), move.getY(0), move.getZ(0)) : position;
        return new MovementPose(next, move.getYRot(yaw), move.getXRot(pitch));
    }

    public boolean matches(Vec3 feet) {
        // sendPosition suppresses displacements up to 2e-4 blocks.
        return position != null && position.distanceToSqr(feet) <= 4.01E-8D
                && Float.isFinite(yaw) && Float.isFinite(pitch);
    }
}
