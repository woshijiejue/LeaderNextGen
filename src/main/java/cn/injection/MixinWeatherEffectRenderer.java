package cn.injection;

import cn.leader.util.render.Atmosphere;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WeatherEffectRenderer.class)
public abstract class MixinWeatherEffectRenderer {
    @Unique private boolean leaderRainColumns;

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float useSceneRain(float original, ClientLevel level) {
        float strength = Atmosphere.sceneRainStrength(level, original);
        leaderRainColumns = strength > 0;
        return leaderRainColumns ? strength : original;
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation useRainTexture(Biome.Precipitation original) {
        return leaderRainColumns ? Biome.Precipitation.RAIN : original;
    }
}

