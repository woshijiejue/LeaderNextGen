package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.util.IMinecraft;
import net.minecraft.world.level.Level;

public final class RaindropTheme {
    public static final String NAME = "Raindrop";
    public static final int SKY = 0xFF5C708C;
    public static final int OUTLINE = 0xFFF3FAFF;
    public static final int ACCENT = 0xFFA8C3E4;
    private static final float CARD_SCALE = 1.16F;
    private static final float MODULE_LIST_SCALE = 1.10F;

    private static ClientSetting selected() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var settings = manager == null ? null : manager.getModule(ClientSetting.class);
        return settings != null && settings.style.is(NAME) ? settings : null;
    }

    public static boolean active() {
        return selected() != null;
    }

    /** Keep the compact HUD's proportions independent of Minecraft's automatic GUI scale. */
    public static float hudScale() {
        var window = IMinecraft.mc.getWindow();
        float pixels = Math.max(1.36F, Math.min(window.getHeight(), window.getWidth() * 0.5625F) / 704F);
        return pixels / (float) window.getGuiScale();
    }

    public static float cardScale() {
        return hudScale() * CARD_SCALE;
    }

    public static float moduleListScale() {
        return hudScale() * MODULE_LIST_SCALE;
    }

    public static boolean weather() {
        var settings = selected();
        return settings != null && settings.raindropWeather.getValue()
                && IMinecraft.mc.level != null && IMinecraft.mc.level.dimension() == Level.OVERWORLD;
    }

    public static boolean wetGround() {
        var settings = selected();
        return settings != null && settings.raindropWater.getValue()
                && IMinecraft.mc.level != null && IMinecraft.mc.level.dimension() == Level.OVERWORLD;
    }

    public static boolean leaves() {
        var settings = selected();
        return settings != null && settings.raindropLeaves.getValue() && settings.raindropWeather.getValue()
                && IMinecraft.mc.level != null && IMinecraft.mc.level.dimension() == Level.OVERWORLD;
    }

    public static float density() {
        var settings = selected();
        return settings == null ? 1F : settings.rainDensity.getValue();
    }

    public static float rainOpacity() {
        var settings = selected();
        return settings == null ? 1F : settings.rainOpacity.getValue();
    }

    public static boolean playerGlow() {
        var settings = selected();
        return settings != null && settings.raindropOutline.getValue();
    }

    public static boolean worldLyrics() {
        var settings = selected();
        return settings != null && settings.raindropLyrics.getValue();
    }

    public static boolean turnBlur() {
        var settings = selected();
        return settings != null && settings.raindropTurnBlur.getValue();
    }

    private RaindropTheme() {
    }
}
