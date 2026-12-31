package cn.leader.util.network;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/** Bounded, ordered writes between the game's send event and Connection.sendPacket. */
public final class GuardBlink {
    public static final int MAX_TICKS = 2;
    private int bufferedTicks;
    private ServerboundInteractPacket renewal;

    public boolean begin(Connection connection) {
        synchronized (OutboundBuffer.class) {
            if (!OutboundBuffer.begin(connection, this)) return false;
            bufferedTicks = 0;
            return true;
        }
    }

    public boolean active() {
        return OutboundBuffer.owns(this);
    }

    // Only the exact packet produced by the current sword renewal belongs in this queue.
    public void setRenewalInteraction(ServerboundInteractPacket packet) {
        renewal = packet;
    }

    boolean accepts(Packet<?> packet, int size) {
        return size < 24 && (combatPacket(packet) || (renewal != null && packet == renewal))
                && (!(packet instanceof ServerboundClientTickEndPacket) || ++bufferedTicks <= MAX_TICKS);
    }

    private static boolean combatPacket(Packet<?> packet) {
        return packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundClientTickEndPacket
                || packet instanceof ServerboundPongPacket
                || packet instanceof ServerboundPlayerInputPacket || packet instanceof ServerboundPlayerCommandPacket
                || packet instanceof ServerboundAttackPacket || packet instanceof ServerboundSwingPacket
                || packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundPlayerActionPacket;
    }

    public void flush() {
        OutboundBuffer.finish(this, true);
    }

    public void discard() {
        OutboundBuffer.finish(this, false);
    }
}
