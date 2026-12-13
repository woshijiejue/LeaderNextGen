package cn.injection;

import cn.leader.event.impl.RotationEvent;
import cn.leader.module.impl.visual.RainEffects;
import cn.leader.module.impl.visual.TargetESP;
import cn.leader.Client;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.WorldPalette;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer<T extends LivingEntity, S extends LivingEntityRenderState> implements IMinecraft {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("HEAD"))
    private void entity(T livingEntity, S livingEntityRenderState, float f, CallbackInfo ci) {
        RotationEvent.currentEntity = livingEntity;
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("RETURN"))
    private void outlineLocalPlayer(T entity, S state, float partialTick, CallbackInfo ci) {
        var manager = Client.instance.getModuleManager();
        var target = manager.getModule(TargetESP.class);
        if (target.isEnabled() && target.shouldOutline(entity)) {
            state.outlineColor = WorldPalette.SLATE;
        }
        var effects = manager.getModule(RainEffects.class);
        if (entity == mc.player && entity == mc.getCameraEntity() && !mc.options.getCameraType().isFirstPerson()) {
            if (RaindropTheme.playerGlow()) state.outlineColor = RaindropTheme.OUTLINE;
            else if (effects.isEnabled() && effects.playerOutline.getValue()) state.outlineColor = WorldPalette.MIST;
        }
    }

    @Redirect(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F", ordinal = 0))
    private float yaw(float delta, float start, float end) {
        RotationEvent event = new RotationEvent(new float[]{end, 0}, new float[]{start, 0});
        if (RotationEvent.currentEntity == mc.player) {
            instance.getEventManager().call(event);
        }

        return Mth.rotLerp(delta, event.getLastRotation()[0], event.getRotation()[0]);
    }

    @Redirect(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getXRot(F)F"))
    private float pitch(LivingEntity entity, float delta) {
        RotationEvent event = new RotationEvent(new float[]{0, entity.getXRot()}, new float[]{0, entity.xRotO});
        if (entity == mc.player) {
            instance.getEventManager().call(event);
        }

        return Mth.lerp(delta, event.getLastRotation()[1], event.getRotation()[1]);
    }
}
