package cn.injection.speed;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(Entity.class)
public class EntityMixin {
    @Inject(method = "push(DDD)V", at = @At("HEAD"), cancellable = true)
    private void speed$standFirm(double x, double y, double z, CallbackInfo info) {
        if ((Object) this instanceof LocalPlayer && DashSession.moving()) {
            info.cancel();
        }
    }
}
