package cn.injection.speed;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
    @Unique
    private static final String MAIN_THREAD = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread("
        + "Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V";

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", target = MAIN_THREAD, shift = At.Shift.AFTER), cancellable = true)
    private void speed$holdTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash == null) return;
        ClientPacketListener listener = (ClientPacketListener) (Object) this;

        if (dash.holdTeleport(packet.id(), packet.change().position(), () -> listener.handleMovePlayer(packet))) {
            info.cancel();
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void speed$followTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash == null) return;
        if (!dash.isConfirming()) {
            dash.release();
        }
    }

    @Inject(method = "handleSetEntityMotion", at = @At(value = "INVOKE", target = MAIN_THREAD, shift = At.Shift.AFTER), cancellable = true)
    private void speed$holdVelocity(ClientboundSetEntityMotionPacket packet, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash == null) return;
        ClientPacketListener listener = (ClientPacketListener) (Object) this;
        LocalPlayer player = Minecraft.getInstance().player;

        if (player != null && packet.id() == player.getId() && dash.holdVelocity(() -> listener.handleSetEntityMotion(packet))) {
            info.cancel();
        }
    }

    @Inject(method = "handleExplosion", at = @At(value = "INVOKE", target = MAIN_THREAD, shift = At.Shift.AFTER), cancellable = true)
    private void speed$holdExplosion(ClientboundExplodePacket packet, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash == null) return;
        ClientPacketListener listener = (ClientPacketListener) (Object) this;

        if (packet.playerKnockback().isPresent() && dash.holdVelocity(() -> listener.handleExplosion(packet))) {
            info.cancel();
        }
    }

    @Inject(method = "handleRespawn", at = @At(value = "INVOKE", target = MAIN_THREAD, shift = At.Shift.AFTER))
    private void speed$beforeRespawn(ClientboundRespawnPacket packet, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash == null) return;
        dash.release();
    }
}
