package cn.injection;

import cn.leader.module.impl.movement.AntiVoid;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public abstract class MixinQueuedPacket {
    @Shadow @Final private PacketListener listener;
    @Shadow @Final private Packet<?> packet;
    @Shadow public abstract void handle();

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void leader$holdClientPacket(CallbackInfo ci) {
        if (listener instanceof ClientGamePacketListener && AntiVoid.receiving(listener)
                && AntiVoid.incoming(packet, this::handle)) ci.cancel();
    }
}
