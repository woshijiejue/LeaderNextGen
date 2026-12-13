package cn.injection;

import cn.leader.module.impl.visual.ColdMistWorld;
import cn.leader.module.impl.visual.SkyEffects;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropTheme;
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
        if (darkening <= 0F && SkyEffects.supports(level, camera.getFluidInCamera())) {
            SkyEffects sky = SkyEffects.enabled();
            if (sky != null && sky.hasHorizonFog()) {
                sky.applyFog(camera, ci.getReturnValue());
                return;
            }
        }

        ColdMistWorld effect = ColdMistWorld.enabled();
        float partial = deltaTracker.getGameTimeDeltaPartialTick(true);
        if (RaindropTheme.weather() && darkening <= 0F && camera.getFluidInCamera() == FogType.NONE
                && Atmosphere.sceneRainStrength(level, level.getRainLevel(partial)) > 0F) {
            FogData fog = ci.getReturnValue();
            if (fog.environmentalStart >= 0F) {
                float end = Math.min(fog.environmentalEnd, Math.clamp(fog.renderDistanceEnd * 0.65F, 32F, 98F));
                fog.environmentalStart = Math.min(fog.environmentalStart, end * 0.18F);
                fog.environmentalEnd = end;
                var color = fog.color;
                float luminance = 0.2126F * color.x + 0.7152F * color.y + 0.0722F * color.z;
                float daylight = Math.clamp(luminance * 2.2F, 0.23F, 1F);
                color.x = Mth.lerp(0.87F, color.x, ARGB.redFloat(RaindropTheme.SKY) * daylight);
                color.y = Mth.lerp(0.87F, color.y, ARGB.greenFloat(RaindropTheme.SKY) * daylight);
                color.z = Mth.lerp(0.87F, color.z, ARGB.blueFloat(RaindropTheme.SKY) * daylight);
            }
            return;
        }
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
