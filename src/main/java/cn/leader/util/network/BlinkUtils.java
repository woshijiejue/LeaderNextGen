package cn.leader.util.network;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.PacketEvent;
import cn.leader.util.IMinecraft;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.network.protocol.status.ServerboundStatusRequestPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

import java.util.concurrent.LinkedBlockingDeque;

public class BlinkUtils implements IMinecraft {
    private static final LinkedBlockingDeque<Packet<ClientGamePacketListener>> serverPackets = new LinkedBlockingDeque<>();
    public static boolean delaying = false;
    private static volatile Hold hold;

    record Hold(Object owner, boolean movementOnly) {
        boolean accepts(Packet<?> packet) {
            return !mc.player.isDeadOrDying() && (!movementOnly || isMovementPacket(packet))
                    && !(packet instanceof ClientIntentionPacket || packet instanceof ServerboundStatusRequestPacket
                    || packet instanceof ServerboundPingRequestPacket);
        }
    }

    public static boolean blinking() {
        return OutboundBuffer.owns(hold);
    }

    public static int queued() {
        return OutboundBuffer.size(hold);
    }

    private static boolean start(Hold next) {
        synchronized (OutboundBuffer.class) {
            if (mc.getConnection() == null || !OutboundBuffer.begin(mc.getConnection().getConnection(), next)) return false;
            hold = next;
            return true;
        }
    }

    public static boolean startBlink() {
        return startBlink(BlinkUtils.class);
    }

    public static boolean startBlink(Object owner) {
        return start(new Hold(java.util.Objects.requireNonNull(owner), false));
    }

    public static void stopBlink() {
        stopBlink(BlinkUtils.class);
    }

    public static boolean ownedBy(Object owner) {
        Hold current = hold;
        return current != null && !current.movementOnly() && current.owner() == owner && OutboundBuffer.owns(current);
    }

    private static void finish(Object owner, boolean replay) {
        Hold current = hold;
        if (current != null && !current.movementOnly() && current.owner() == owner) OutboundBuffer.finish(current, replay);
    }

    public static void stopBlink(Object owner) {
        finish(owner, true);
    }

    public static void discardBlink(Object owner) {
        finish(owner, false);
    }

    public static boolean startMovementBlink() {
        return start(new Hold(BlinkUtils.class, true));
    }

    public static void stopMovementBlink() {
        Hold current = hold;
        if (current != null && current.movementOnly()) OutboundBuffer.finish(current, true);
    }

    public static void startDelay() {
        if (delaying) return;
        serverPackets.clear();
        delaying = true;
    }

    public static void stopDelay() {
        if (!delaying) return;
        handleDelayPackets();
        delaying = false;
    }

    public static LinkedBlockingDeque<Packet<ClientGamePacketListener>> getServerPackets() {
        return serverPackets;
    }

    public BlinkUtils() {
        instance.getEventManager().register(this);
    }
    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isCancelled() || event.getType() != PacketEvent.Type.Received || !delaying) return;
        if (mc.player == null || mc.level == null || mc.getConnection() == null || mc.player.isDeadOrDying()) return;

        Packet<?> packet = event.getPacket();

        if (packet instanceof ClientboundSystemChatPacket
                || packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundMoveEntityPacket) {
            return;
        }

        event.setCancelled();
        synchronized (serverPackets) {
            serverPackets.add((Packet<ClientGamePacketListener>) packet);
        }
    }
    public static void handleDelayPackets() {
        synchronized (serverPackets) {
            while (!serverPackets.isEmpty()) {
                Packet<ClientGamePacketListener> packet = serverPackets.poll();
                packet.handle(mc.getConnection());
            }
        }
    }

    private static boolean isMovementPacket(Packet<?> packet) {
        return packet instanceof ServerboundMovePlayerPacket
                || packet instanceof ServerboundMoveVehiclePacket;
    }

}
