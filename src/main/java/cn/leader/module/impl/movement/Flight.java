package cn.leader.module.impl.movement;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.speed.DashSession;
import cn.leader.module.value.impl.NumberValue;

public final class Flight extends Module {
    public final NumberValue grimBlocksPerSecond = new NumberValue("Blocks Per Second", 15, 6, 30, 0.1F);

    public Flight() {
        super("Flight", Category.Movement);
        setSuffix("Grim");
        setDescription("Hover and move through the air using Grim flight.");
    }

    @Override
    public void onEnable() {
        DashSession.start(this, grimBlocksPerSecond);
    }

    @Override
    public void onDisable() {
        DashSession.stop(this);
    }
}
