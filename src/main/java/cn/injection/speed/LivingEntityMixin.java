package cn.injection.speed;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "travel", at = @At("HEAD"))
    private void speed$beforeTravel(Vec3 input, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash != null && (Object) this instanceof LocalPlayer player) {
            dash.beforeTravel(player);
        }
    }

    @Inject(method = "travel", at = @At("TAIL"))
    private void speed$afterTravel(Vec3 input, CallbackInfo info) {
        DashSession dash = DashSession.current();
        if (dash != null && (Object) this instanceof LocalPlayer player) {
            dash.afterTravel(player);
        }
    }
}
