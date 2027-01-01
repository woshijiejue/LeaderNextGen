package cn.injection.speed;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(ClientCommonPacketListenerImpl.class)
public class ClientCommonPacketListenerMixin {
    @WrapOperation(
        method = "handlePing",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"
        )
    )
    private void speed$holdPong(ClientCommonPacketListenerImpl listener, Packet<?> pong, Operation<Void> original) {
        DashSession dash = DashSession.current();
        if (dash == null || !dash.holdPing(() -> original.call(listener, pong))) {
            original.call(listener, pong);
        }
    }
}
