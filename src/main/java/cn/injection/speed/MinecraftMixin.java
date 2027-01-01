package cn.injection.speed;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import cn.leader.module.impl.movement.speed.DashSession;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    public LocalPlayer player;

    @Unique
    private boolean speed$attackWaits;

    @Unique
    private boolean speed$useWaits;

    @Unique
    private LocalPlayer speed$clickOwner;

    @Shadow
    private boolean startAttack() {
        throw new AssertionError();
    }

    @Shadow
    private void startUseItem() {
        throw new AssertionError();
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void speed$clickNow(CallbackInfo info) {
        if (DashSession.away()) {
            return;
        }

        boolean attacks = this.speed$attackWaits;
        boolean uses = this.speed$useWaits;
        this.speed$attackWaits = false;
        this.speed$useWaits = false;

        boolean samePlayer = this.player != null && this.player == this.speed$clickOwner;
        this.speed$clickOwner = null;
        if (!samePlayer) {
            return;
        }

        if (attacks) {
            this.startAttack();
        }

        if (uses && !this.player.isUsingItem()) {
            this.startUseItem();
        }
    }

    @WrapMethod(method = "startAttack")
    private boolean speed$holdAttack(Operation<Boolean> original) {
        if (DashSession.away()) {
            this.speed$clickOwner = this.player;
            this.speed$attackWaits = true;
            return false;
        }

        return original.call();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void speed$holdUse(CallbackInfo info) {
        if (DashSession.away()) {
            this.speed$clickOwner = this.player;
            this.speed$useWaits = true;
            info.cancel();
        }
    }

    @WrapMethod(method = "continueAttack")
    private void speed$holdDigging(boolean down, Operation<Void> original) {
        if (!DashSession.away()) {
            original.call(down);
        }
    }
}
