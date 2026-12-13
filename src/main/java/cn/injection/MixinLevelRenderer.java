package cn.injection;

import cn.leader.module.impl.visual.SkyEffects;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropGlow;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.SkyEffectsRenderer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class MixinLevelRenderer implements IMinecraft {
    @Shadow @Final private GameRenderer gameRenderer;
    @Shadow @Final private LevelRenderState levelRenderState;
    @Shadow @Final private RenderTarget entityOutlineTarget;

    @Unique private final SkyEffectsRenderer leaderSkyRenderer = new SkyEffectsRenderer();
    @Unique private SkyEffects leaderSkyEffect;
    @Unique private boolean leaderDrewCustomSky;

    @Inject(method = "doEntityOutline", at = @At("TAIL"))
    private void leaderGlowPlayer(CallbackInfo ci) {
        if (RaindropTheme.playerGlow() && levelRenderState.shouldShowEntityOutlines && mc.player != null
                && mc.getCameraEntity() == mc.player && !mc.options.getCameraType().isFirstPerson()) {
            RaindropGlow.player(gameRenderer.mainRenderTarget(), entityOutlineTarget);
        }
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void leaderResetSky(CallbackInfo ci) {
        leaderDrewCustomSky = false;
        leaderSkyEffect = SkyEffects.enabled();
        leaderSkyRenderer.prepareParallax(leaderSkyEffect != null && leaderSkyEffect.hasMovementParallax()
                ? mc.level : null);
    }

    @Inject(method = "lambda$addSkyPass$0", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFog(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V",
            shift = At.Shift.AFTER), cancellable = true)
    private void leaderDrawSky(GpuBufferSlice fog, SkyRenderState sky, CallbackInfo ci) {
        var camera = levelRenderState.cameraRenderState;
        if (sky.skybox != DimensionType.Skybox.OVERWORLD || mc.level == null || camera.fogType != FogType.NONE
                || camera.entityRenderState.doesMobEffectBlockSky) return;

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        if (leaderSkyEffect != null && SkyEffects.supports(mc.level, camera.fogType)) {
            leaderDrewCustomSky = leaderSkyRenderer.draw(gameRenderer.mainRenderTarget(), levelRenderState, leaderSkyEffect, partial);
            if (leaderDrewCustomSky) {
                ci.cancel();
                return;
            }
        }
        if (!RaindropTheme.weather()) return;
        float rain = Atmosphere.sceneRainStrength(mc.level, mc.level.getRainLevel(partial));
        if (rain <= 0F) return;
        var horizon = camera.fogData.color;
        sky.skyColor = ARGB.colorFromFloat(1F, horizon.x, horizon.y, horizon.z);
        sky.rainBrightness = Math.min(sky.rainBrightness, (1F - rain) * 0.28F);
        sky.sunriseAndSunsetColor = 0;
    }

    @Inject(method = "lambda$addCloudsPass$0", at = @At("HEAD"), cancellable = true)
    private void leaderHideVanillaClouds(int range, CloudStatus status, float height, int color, Vec3 camera,
                                         long ticks, float partial, CallbackInfo ci) {
        if (leaderDrewCustomSky) ci.cancel();
    }
}
