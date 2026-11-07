package cn.leader.util.network;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.util.IMinecraft;

public final class ActionWindow implements IMinecraft {

    private static boolean used;

    public ActionWindow() {
        instance.getEventManager().register(this);
    }

    public static boolean tryUse() {
        if (used) return false;
        used = true;
        return true;
    }

    public static boolean isUsed() {
        return used;
    }

    @EventTarget
    @EventPriority(0)
    public void onMotion(MotionEvent event) {
        if (event.isPost()) {
            used = false;
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        used = false;
    }
}
