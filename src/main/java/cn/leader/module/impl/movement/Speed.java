package cn.leader.module.impl.movement;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.speed.DashSession;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;

public final class Speed extends Module {
    public final ModeValue mode = new ModeValue("Mode", "Dash", "Dash", "Crowd");
    public final NumberValue speed = new NumberValue("Blocks Per Second", 15, 6, 30, 0.1F);
    public final BoolValue jumps = new BoolValue("Jumps", true, () -> mode.is("Dash"));

    public Speed() {
        super("Speed", Category.Movement);
        setDescription("Dash while moving or gain speed near other entities.");
    }

    @Override
    public String getSuffix() {
        return mode.getValue();
    }

    @Override
    public void onEnable() {
        DashSession.start(this, speed);
    }

    @Override
    public void onDisable() {
        DashSession.stop(this);
    }
}
