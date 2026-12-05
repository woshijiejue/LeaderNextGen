package cn.injection;

import cn.leader.util.render.Atmosphere;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class MixinCameraTeleport {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void resetCameraAfterTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Atmosphere.resetCamera();
    }
}

