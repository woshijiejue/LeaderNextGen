package cn.leader.module.impl.visual;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;

public final class RainEffects extends Module {
    public final BoolValue rainScene = new BoolValue("Rain Scene", false);
    public final BoolValue groundRipples = new BoolValue("Ground Ripples", true);
    public final BoolValue smoothCamera = new BoolValue("Smooth Third-Person Camera", false);
    public final BoolValue playerOutline = new BoolValue("Third-Person Player Outline", false);

    public RainEffects() {
        super("Rain Effects", Category.Visual);
        setDescription("Rain ambience, optional player outline and third-person camera smoothing");
    }
}
