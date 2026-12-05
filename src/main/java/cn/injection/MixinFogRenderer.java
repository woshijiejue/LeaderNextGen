package cn.injection;

import cn.leader.module.impl.visual.ColdMistWorld;
import cn.leader.util.render.WorldPalette;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class MixinFogRenderer {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void coldMistFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darkening,
                             ClientLevel level, CallbackInfoReturnable<FogData> ci) {
        ColdMistWorld effect = ColdMistWorld.enabled();
        if (effect == null || !effect.fog.getValue() || level.dimension() != Level.OVERWORLD
                || camera.getFluidInCamera() != FogType.NONE || darkening > 0F) return;

        FogData data = ci.getReturnValue();
        float intensity = effect.intensity.getValue();
        float end = Math.min(data.environmentalEnd, data.renderDistanceEnd * (1F - 0.16F * intensity));
        if (end <= 24F || data.environmentalStart < 0F) return;
        float start = Math.max(12F, end * (0.77F - 0.29F * intensity));
        data.environmentalStart = Math.min(data.environmentalStart, start);
        data.environmentalEnd = end;
        var color = data.color;
        float luminance = color.x * 0.2126F + color.y * 0.7152F + color.z * 0.0722F;
        float light = luminance * 1.48F;
        float blend = intensity * 0.82F;
        color.x = Mth.lerp(blend, color.x, Math.min(1F, light * ARGB.redFloat(WorldPalette.MIST)));
        color.y = Mth.lerp(blend, color.y, Math.min(1F, light * ARGB.greenFloat(WorldPalette.MIST)));
        color.z = Mth.lerp(blend, color.z, Math.min(1F, light * ARGB.blueFloat(WorldPalette.MIST)));
    }
}
