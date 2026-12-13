package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.visual.RainEffects;
import cn.leader.module.impl.visual.WorldTweaks;
import cn.leader.module.impl.visual.WaterFilm;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.skija.Canvas;

public final class Atmosphere {
    public static final int WHITE = 0xFFF1F5FB;
    public static final int MIST = 0xFFBDCBDF;
    public static final int WATER = 0xFF88DBEB;
    private static int cameraCut;

    public static int cameraCut() { return cameraCut; }

    public static void resetCamera() { cameraCut++; }

    public static boolean active() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effects = manager == null ? null : manager.getModule(RainEffects.class);
        return RaindropTheme.active() || effects != null && effects.isEnabled() && effects.rainScene.getValue();
    }

    public static boolean smoothCamera() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effects = manager == null ? null : manager.getModule(RainEffects.class);
        return effects != null && effects.isEnabled() && effects.smoothCamera.getValue();
    }

    public static boolean groundRipples() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effects = manager == null ? null : manager.getModule(RainEffects.class);
        var water = manager == null ? null : manager.getModule(WaterFilm.class);
        return (effects != null && effects.isEnabled() && effects.groundRipples.getValue())
                || (water != null && water.rainImpacts());
    }

    public static float sceneRainStrength(ClientLevel level, float original) {
        if (level.dimension() != Level.OVERWORLD) return 0;
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effects = manager == null ? null : manager.getModule(RainEffects.class);
        boolean raindrop = RaindropTheme.weather();
        if (!raindrop && (effects == null || !effects.isEnabled() || !effects.rainScene.getValue())) return 0;
        var weather = manager.getModule(WorldTweaks.class);
        if (weather != null && weather.isEnabled() && !weather.weather.is("Normal")) {
            return weather.weather.is("Rain") ? weather.intensity.getValue() : 0;
        }
        return Math.max(raindrop ? 0.78F : 0.62F, original);
    }

    public static void glass(Canvas canvas, float x, float y, float width, float height, float radius, float alpha) {
        SkiaRender.verticalGradient(canvas, x, y, width, height, radius,
                SkiaRender.alpha(0x92334155, alpha), SkiaRender.alpha(0x9B1C2638, alpha));
        SkiaRender.gradientOutline(canvas, x, y, width, height, radius, 0.55F,
                SkiaRender.alpha(0x568FA8BC, alpha), SkiaRender.alpha(0x206D8CA2, alpha));
    }

    private Atmosphere() {
    }
}
