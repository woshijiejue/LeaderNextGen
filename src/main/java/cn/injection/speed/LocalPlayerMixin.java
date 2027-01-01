package cn.injection.speed;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {
    @Shadow
    private boolean canStartSprinting() {
        throw new AssertionError();
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;canStartSprinting()Z"))
    private boolean speed$startSprinting(boolean original) {
        if (!original && DashSession.moving() && this.canStartSprinting()) {
            ((LocalPlayer) (Object) this).setSprinting(true);
        }

        return original;
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Input;sprint()Z"))
    private boolean speed$keepSprinting(boolean original) {
        return original || DashSession.moving();
    }
}
