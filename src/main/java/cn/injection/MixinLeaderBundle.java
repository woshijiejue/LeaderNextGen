package cn.injection;

import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.impl.combat.Backtrack;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.multiplayer.ClientPacketListener.class)
public abstract class MixinLeaderBundle {
    @WrapWithCondition(method = "handleBundlePacket", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"), require = 1)
    private boolean leader$beforeDelivery(Packet<?> packet, PacketListener listener) {
        return cn.leader.module.impl.combat.Velocity.allowBundleChild(packet, listener) && Velocity.allow(packet, listener)
                && Backtrack.allow(packet, listener);
    }
}
