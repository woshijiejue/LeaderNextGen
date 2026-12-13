package cn.injection;

import cn.leader.util.IMinecraft;
import cn.leader.util.Util;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropTheme;
import cn.leader.module.impl.visual.WaterFilm;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public class MixinClientWorld implements IMinecraft {

    @Unique private boolean leaderRainSplashes;
    @Unique private boolean leaderGroundRipples;
    @Unique private int leaderRipplesThisTick;
    @Unique private int leaderRainSamplesThisTick;

    @ModifyExpressionValue(method = "tickWeatherEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float rainSplashes(float original) {
        float strength = Atmosphere.sceneRainStrength((ClientLevel) (Object) this, original);
        leaderRainSplashes = strength > 0;
        leaderGroundRipples = Atmosphere.groundRipples() && (leaderRainSplashes || original > 0);
        leaderRipplesThisTick = 0;
        leaderRainSamplesThisTick = 0;
        if (!leaderRainSplashes) return original;
        return RaindropTheme.weather() ? strength * 0.93F * (float) Math.sqrt(RaindropTheme.density()) : strength;
    }

    @ModifyExpressionValue(method = "tickWeatherEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation surfaceRain(Biome.Precipitation original) {
        return leaderRainSplashes ? Biome.Precipitation.RAIN : original;
    }

    @WrapOperation(method = "tickWeatherEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void rippleOnImpact(ClientLevel level, ParticleOptions particle, double x, double y, double z,
                                double vx, double vy, double vz, Operation<Void> original) {
        boolean lightRain = leaderRainSplashes && RaindropTheme.weather() && particle == ParticleTypes.RAIN;
        if (!lightRain || level.getRandom().nextInt(4) == 0) original.call(level, particle, x, y, z, vx, vy, vz);
        if (!leaderGroundRipples || particle != ParticleTypes.RAIN || leaderRainSamplesThisTick++ >= 28
                || leaderRipplesThisTick >= (lightRain ? 3 : 9)) return;
        var film = instance.getModuleManager().getModule(WaterFilm.class);
        if (film.rainImpact(level, x, y, z)) leaderRipplesThisTick++;
    }

    @Inject(method = "tickNonPassenger", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setOldPosAndRot()V", shift = At.Shift.AFTER), cancellable = true)
    private void tickEntity(Entity entity, CallbackInfo ci) {
        if (Util.skipTicks > 0 && entity == IMinecraft.mc.player) {
            Util.skipTicks--;
            ci.cancel();
        }
    }
}
