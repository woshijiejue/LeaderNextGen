package cn.injection;

import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropRain;
import cn.leader.util.render.RaindropTheme;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WeatherEffectRenderer.class)
public abstract class MixinWeatherEffectRenderer {
    @Unique private static final Identifier LEADER_LIGHT_RAIN =
            Identifier.fromNamespaceAndPath("leadernextgen", "textures/environment/light_rain.png");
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

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void leaderThinRain(ClientLevel world, float partial, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
        if (!leaderRainColumns || !RaindropTheme.weather()) return;
        // Keep the subset fixed in world coordinates so it does not flicker on camera movement.
        float density = RaindropTheme.density();
        state.intensity *= RaindropTheme.rainOpacity();
        if (density <= 0F || state.intensity <= 0F) state.rainColumns.clear();
        else state.rainColumns.removeIf(column -> !RaindropRain.keepColumn(column.x(), column.z(), density));
    }

    @ModifyExpressionValue(method = "render", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;RAIN_LOCATION:Lnet/minecraft/resources/Identifier;"))
    private Identifier leaderLightRainTexture(Identifier original) {
        return leaderRainColumns && RaindropTheme.weather() ? LEADER_LIGHT_RAIN : original;
    }

    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"), index = 0)
    private RenderPipeline leaderRainPipeline(RenderPipeline original) {
        return leaderRainColumns && RaindropTheme.weather() ? RaindropRain.pipeline(original) : original;
    }
}

