package cn.injection;

import cn.leader.module.impl.combat.AutoWeapon;
import cn.leader.util.IMinecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public abstract class MixinMultiPlayerGameMode implements IMinecraft {
    @Inject(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;ensureHasSentCarriedItem()V"))
    private void leader$selectAttackWeapon(Player player, Entity target, CallbackInfo ci) {
        if (player != mc.player || player.isSpectator() || instance == null) return;

        var modules = instance.getModuleManager();
        AutoWeapon autoWeapon = modules == null ? null : modules.getModule(AutoWeapon.class);
        if (autoWeapon != null && autoWeapon.isEnabled()) autoWeapon.selectWeapon(player.getInventory());
    }
}
