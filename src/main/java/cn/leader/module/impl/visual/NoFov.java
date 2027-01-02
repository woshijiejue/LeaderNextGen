package cn.leader.module.impl.visual;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.NumberValue;

public class NoFov extends Module {
    public final NumberValue fov = new NumberValue("FOV", 90, 30, 180, 1);

    public NoFov() {
        super("NoFov", Category.Visual);
        setDescription("Keep a custom FOV constant without dynamic effects");
    }
}
