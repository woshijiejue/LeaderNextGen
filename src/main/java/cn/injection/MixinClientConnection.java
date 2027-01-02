package cn.injection;

import cn.leader.event.impl.PacketEvent;
import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.util.IMinecraft;
import cn.leader.util.network.IncomingPacketGate;
import cn.leader.util.network.OutboundBuffer;
import cn.leader.util.network.PacketUtil;
import net.minecraft.network.Connection;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class MixinClientConnection implements IMinecraft {

    @Shadow
    private void sendPacket(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        throw new AssertionError();
    }

    @ModifyArg(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;sendPacket(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V"), index = 2)
    private boolean leader$flushActions(boolean flush) {
        return flush && !PacketUtil.batching(this);
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    private void send(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        // The integrated server also uses Connection.send. Only dispatch outbound
        // events from the current client session, never the server's replies.
        if (mc.player == null || mc.level == null || mc.player.connection.getConnection() != (Object) this) return;
        boolean bypass = PacketUtil.getPackets().remove(packet);
        PacketEvent event = null;
        if (!bypass) {
            event = new PacketEvent(packet, PacketEvent.Type.Send);
            instance.getEventManager().call(event);
            if (event.isCancelled()) {
                AntiVoid.cancelled(packet);
                ci.cancel();
                return;
            }
        }

        // A bypass skips the event bus, but still belongs to a live prediction.
        if (AntiVoid.holding(this)) {
            if (AntiVoid.outgoing(packet, () -> sendPacket(packet, listener, false))) ci.cancel();
            return;
        }
        if (event != null && OutboundBuffer.enqueue((Connection) (Object) this, packet,
                event.inventoryOwner(), () -> sendPacket(packet, listener, false))) {
            ci.cancel();
        }
    }

    // Synchronous Netty submission, including replay. A channel future would be too late for click().
    @Inject(method = "sendPacket(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At("RETURN"), require = 1)
    private void leader$submitted(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (mc.isSameThread() && mc.player != null && mc.player.connection.getConnection() == (Object) this) {
            Velocity.submitted(packet);
        }
    }

    @Inject(method = "doSendPacket(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At("RETURN"), require = 1)
    private void leader$written(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (packet instanceof ServerboundMovePlayerPacket move) {
            Velocity.movementWritten((Connection) (Object) this, move.isOnGround());
        }
    }

    /**
     * Packet delivery point. Cancelling here skips {@code packet.handle(listener)} completely,
     * which {@code PacketUtils.ensureRunningOnSameThread} cannot do.
     */
    @Inject(method = "genericsFtw", at = @At("HEAD"), cancellable = true, require = 1)
    private static <T extends PacketListener> void receive(Packet<T> packet, PacketListener listener, CallbackInfo ci) {
        if (!(listener instanceof ClientGamePacketListener)) return;
        if ((IncomingPacketGate.hasInterceptors() && IncomingPacketGate.intercept(packet))
                || Backtrack.scheduleDirect(packet, listener)) {
            ci.cancel();
        }
    }
}
