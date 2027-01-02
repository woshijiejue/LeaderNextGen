package cn.leader.module.impl.combat.backtrack;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;

/** Decode the server's movement stream without advancing the entity's vanilla codec. */
public final class DelayedPosition {
    private DelayedPosition() {}

    public static Vec3 next(LivingEntity target, VecDeltaCodec codec, Packet<?> packet) {
        if (packet instanceof ClientboundMoveEntityPacket move && move.hasPosition()
                && move.getEntity(target.level()) == target) {
            return codec.decode(move.getXa(), move.getYa(), move.getZa());
        }
        if (packet instanceof ClientboundEntityPositionSyncPacket sync && sync.id() == target.getId()) {
            return sync.values().position();
        }
        if (packet instanceof ClientboundTeleportEntityPacket warp && warp.id() == target.getId()) {
            var base = new PositionMoveRotation(codec.getBase(), Vec3.ZERO, 0, 0);
            return PositionMoveRotation.calculateAbsolute(base, warp.change(), warp.relatives()).position();
        }
        return null;
    }

    public static Vec3 queued(LivingEntity target, Vec3 base, Iterable<? extends Packet<?>> packets) {
        VecDeltaCodec codec = new VecDeltaCodec();
        codec.setBase(base);
        for (var packet : packets) {
            Vec3 position = packet instanceof ClientboundBundlePacket bundle
                    ? queued(target, codec.getBase(), bundle.subPackets()) : next(target, codec, packet);
            if (position != null) codec.setBase(position);
        }
        return codec.getBase();
    }
}
