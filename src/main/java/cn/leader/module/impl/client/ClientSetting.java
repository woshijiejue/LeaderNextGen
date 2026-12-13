package cn.leader.module.impl.client;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;

public class ClientSetting extends Module {

    public final ModeValue style = new ModeValue("Style", MonolithTheme.NAME,
            MonolithTheme.NAME, RaindropTheme.NAME, AuroraTheme.NAME, "Bailu", TerrainTheme.NAME, "GPT龙娘", VioletTheme.NAME);
    public final BoolValue raindropWeather = new BoolValue("Rain Atmosphere", true, this::isRaindrop);
    public final NumberValue rainDensity = new NumberValue("Rain Density", 0.375F, 0F, 1F, 0.025F,
            () -> isRaindrop() && raindropWeather.getValue());
    public final NumberValue rainOpacity = new NumberValue("Rain Opacity", 0.22F, 0F, 1F, 0.01F,
            () -> isRaindrop() && raindropWeather.getValue());
    public final BoolValue raindropLeaves = new BoolValue("Windblown Leaves", true,
            () -> isRaindrop() && raindropWeather.getValue());
    public final BoolValue raindropWater = new BoolValue("Wet Ground", true, this::isRaindrop);
    public final BoolValue raindropOutline = new BoolValue("Player Glow", true, this::isRaindrop);
    public final BoolValue raindropLyrics = new BoolValue("World Lyrics", true, this::isRaindrop);
    public final BoolValue raindropTurnBlur = new BoolValue("Turn Blur", true, this::isRaindrop);

    private final MultiBoolValue target = new MultiBoolValue("Target",
            new BoolValue("Player", true),
            new BoolValue("Dead", false),
            new BoolValue("Villager", false),
            new BoolValue("Invisible", false),
            new BoolValue("Mob", false),
            new BoolValue("Animal", false)
    );

    public ClientSetting() {
        super("ClientSetting", Category.Client);
        setEnabled(true);
        setHidden(false);
    }

    @Override
    public void onDisable() {
        setEnabled(true);
    }

    public MultiBoolValue getTarget() {
        return this.target;
    }

    public boolean isBailu() {
        return style.is("Bailu");
    }

    private boolean isRaindrop() {
        return style.is(RaindropTheme.NAME);
    }

    public boolean isGPTDragon() {
        return style.is("GPT龙娘");
    }
}
