package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;

public final class ColdMistWorld extends Module {
    public final BoolValue tint = new BoolValue("Cool Tint", true);
    public final BoolValue fog = new BoolValue("Soft Fog", true);
    public final BoolValue motionBlur = new BoolValue("Turn Blur", false);
    public final NumberValue intensity = new NumberValue("Intensity", 0.6F, 0.1F, 1F, 0.05F);

    public ColdMistWorld() {
        super("Cold Mist World", Category.Visual);
        setDescription("Cool tint, distance fog and optional turn blur");
    }

    public static ColdMistWorld enabled() {
        var client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var effect = manager == null ? null : manager.getModule(ColdMistWorld.class);
        return effect != null && effect.isEnabled() ? effect : null;
    }
}
