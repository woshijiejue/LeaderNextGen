package cn.injection;

import cn.leader.Client;
import cn.leader.event.impl.TickEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.util.IMinecraft;
import cn.leader.util.Util;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.combat.velocity.Velocity;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.impl.player.BedBreaker;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MixinMinecraftClient implements IMinecraft {

    @Inject(method = "<init>", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;instance:Lnet/minecraft/client/Minecraft;", shift = At.Shift.AFTER, opcode = Opcodes.PUTSTATIC))
    private void preInit(CallbackInfo ci) {
        Client.instance = new Client();
        Client.logger = LogManager.getLogger(Client.name);
    }

    @Inject(method = "<init>", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;gui:Lnet/minecraft/client/gui/Gui;", shift = At.Shift.AFTER, opcode = Opcodes.PUTFIELD))
    private void postInit(CallbackInfo ci) {
        Client.instance.init();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void stop(CallbackInfo ci) {
        Client.instance.shutdown();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void tick(CallbackInfo ci) {
        Velocity.tick();
        if (mc.player == null || mc.level == null) return;

        if (mc.player.onGround()) {
            Util.offGroundTicks = 0;
            Util.onGroundTicks++;
        } else {
            Util.onGroundTicks = 0;
            Util.offGroundTicks++;
        }

        Client.instance.getEventManager().call(new TickEvent());
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void setWorld(ClientLevel world, CallbackInfo ci) {
        Client.instance.getEventManager().call(new WorldEvent(world));
    }

    @Inject(method = {"clearClientLevel", "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V"}, at = @At("HEAD"))
    private void leader$disconnect(CallbackInfo ci) {
        Backtrack.disconnect();
        Velocity.disconnect();
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void leader$click(CallbackInfo ci) {
        Velocity.click();
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void leader$mineBed(boolean held, CallbackInfo ci) {
        BedBreaker breaker = instance.getModuleManager().getModule(BedBreaker.class);
        if (breaker != null && breaker.isEnabled() && breaker.mine(held)) ci.cancel();
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void leader$reserveAttack(CallbackInfoReturnable<Boolean> cir) {
        if (Velocity.ownsActions()) cir.setReturnValue(false);
    }

    @ModifyArg(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;continueAttack(Z)V"), index = 0)
    private boolean leader$pauseMining(boolean held) {
        return held && !Velocity.ownsActions();
    }

    @Redirect(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V"))
    private void retainAutoBlock(MultiPlayerGameMode gameMode, Player player) {
        KillAura aura = instance.getModuleManager().getModule(KillAura.class);
        if (aura == null || !aura.controlsBlockInput()) gameMode.releaseUsingItem(player);
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void avoidDuplicateAutoBlock(CallbackInfo ci) {
        if (Velocity.ownsActions()) {
            ci.cancel();
            return;
        }
        KillAura aura = instance.getModuleManager().getModule(KillAura.class);
        NoSlow noSlow = instance.getModuleManager().getModule(NoSlow.class);
        if ((aura != null && aura.shouldCancelUseInput()) || (noSlow != null && noSlow.waitingForSwordUse())) ci.cancel();
    }

}
