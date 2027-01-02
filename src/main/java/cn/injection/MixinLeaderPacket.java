package cn.injection;

import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.impl.combat.Backtrack;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public abstract class MixinLeaderPacket {
    @WrapWithCondition(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"), require = 1)
    private boolean leader$beforeDelivery(Packet<?> packet, PacketListener listener) {
        return Velocity.allow(packet, listener) && Backtrack.allow(packet, listener);
    }
}
