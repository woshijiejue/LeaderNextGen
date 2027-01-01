package cn.injection;

import cn.leader.module.impl.combat.AutoWeapon;
import cn.leader.module.impl.movement.AntiVoid;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import cn.leader.module.impl.player.AutoTool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import cn.leader.util.IMinecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MixinMultiPlayerGameMode implements IMinecraft {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void leader$stagePlacement(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        if (player.getItemInHand(hand).getItem() instanceof BlockItem && AntiVoid.beforeBlockAction()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"), cancellable = true)
    private void leader$stageMining(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (AntiVoid.beforeBlockAction()) cir.setReturnValue(false);
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"))
    private void leader$startMining(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || instance == null) return;
        AutoTool tool = instance.getModuleManager().getModule(AutoTool.class);
        if (tool != null && tool.isEnabled() && mc.level.getWorldBorder().isWithinBounds(pos)
                && !mc.player.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode())) tool.mine(pos);
    }

    @Inject(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;ensureHasSentCarriedItem()V"))
    private void leader$selectAttackWeapon(Player player, Entity target, CallbackInfo ci) {
        if (player != mc.player || player.isSpectator() || instance == null) return;

        var modules = instance.getModuleManager();
        AutoWeapon autoWeapon = modules == null ? null : modules.getModule(AutoWeapon.class);
        if (autoWeapon != null && autoWeapon.isEnabled()) autoWeapon.selectWeapon(player.getInventory());
    }
}
