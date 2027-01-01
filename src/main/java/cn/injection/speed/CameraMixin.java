package cn.injection.speed;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(Camera.class)
public class CameraMixin {
    @Shadow
    private Entity entity;

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeHeight()F"))
    private float speed$keepHeight(float original) {
        DashSession dash = DashSession.current();
        return dash != null && this.entity instanceof LocalPlayer player ? dash.eyeHeight(player, original) : original;
    }
}
