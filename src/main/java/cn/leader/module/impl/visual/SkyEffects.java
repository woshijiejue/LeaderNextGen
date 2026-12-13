package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;

public final class SkyEffects extends Module {
    private final ModeValue mode = new ModeValue("Mode", "Storm", "Storm", "Aurora", "Sunset", "Milky Way");
    private final NumberValue intensity = new NumberValue("Intensity", 0.85F, 0.15F, 1F, 0.05F);
    private final NumberValue animationSpeed = new NumberValue("Animation Speed", 1F, 0F, 2F, 0.1F);
    private final BoolValue movementParallax = new BoolValue("Movement Parallax", false);
    private final BoolValue horizonFog = new BoolValue("Horizon Fog", true);

    public SkyEffects() {
        super("Sky Effects", Category.Visual);
        setDescription("Animated storm clouds, auroras, sunset and Milky Way skies");
    }

    public static SkyEffects enabled() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effect = manager == null ? null : manager.getModule(SkyEffects.class);
        return effect != null && effect.isEnabled() ? effect : null;
    }

    public static boolean supports(ClientLevel level, FogType fogType) {
        return level != null && level.dimension() == Level.OVERWORLD && fogType == FogType.NONE;
    }

    public Preset preset() {
        return switch (mode.getValue()) {
            case "Aurora" -> Preset.AURORA;
            case "Sunset" -> Preset.SUNSET;
            case "Milky Way" -> Preset.MILKY_WAY;
            default -> Preset.STORM;
        };
    }

    @Override
    public String getSuffix() {
        return mode.getValue();
    }

    public float intensity() {
        return intensity.getValue();
    }

    public float animationSpeed() {
        return animationSpeed.getValue();
    }

    public boolean hasMovementParallax() {
        return movementParallax.getValue();
    }

    public boolean hasHorizonFog() {
        return horizonFog.getValue();
    }

    public void applyFog(Camera camera, FogData fog) {
        if (camera.entity() instanceof LivingEntity entity
                && (entity.hasEffect(MobEffects.BLINDNESS) || entity.hasEffect(MobEffects.DARKNESS))) return;

        Preset preset = preset();
        float strength = intensity();
        float blend = 0.95F * strength;
        int horizon = preset.horizonColor;
        fog.color.x = Mth.lerp(blend, fog.color.x, ARGB.redFloat(horizon));
        fog.color.y = Mth.lerp(blend, fog.color.y, ARGB.greenFloat(horizon));
        fog.color.z = Mth.lerp(blend, fog.color.z, ARGB.blueFloat(horizon));
        if (preset == Preset.STORM && fog.environmentalEnd > 24F) {
            float end = Math.min(fog.environmentalEnd, Math.max(24F, fog.renderDistanceEnd * (1F - 0.38F * strength)));
            fog.environmentalEnd = end;
            fog.environmentalStart = Math.min(fog.environmentalStart, end * (0.86F - 0.42F * strength));
        }
    }

    public enum Preset {
        STORM(0xFF8299A8),
        AURORA(0xFF18353B),
        SUNSET(0xFFDC9278),
        MILKY_WAY(0xFF28334E);

        private final int horizonColor;

        Preset(int horizonColor) {
            this.horizonColor = horizonColor;
        }
    }
}
