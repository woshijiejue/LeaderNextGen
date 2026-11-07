package cn.leader.util.network;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.util.IMinecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

public final class ActionWindow implements IMinecraft {

    private static boolean used;
    private static boolean attacked;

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

    public static boolean attackedThisWindow() {
        return attacked;
    }

    @EventTarget
    @EventPriority(0)
    public void onMotion(MotionEvent event) {
        if (event.isPost()) {
            used = false;
            attacked = false;
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        used = false;
        attacked = false;
    }

    @EventTarget
    @EventPriority(0)
    public void onPacket(PacketEvent event) {
        if (event.getType() != PacketEvent.Type.Send) return;

        Packet<?> packet = event.getPacket();

        if (packet instanceof ServerboundAttackPacket || packet instanceof ServerboundInteractPacket) {
            attacked = true;
            return;
        }

        if (packet instanceof ServerboundPlayerActionPacket action
                && action.getAction() == ServerboundPlayerActionPacket.Action.STAB) {
            attacked = true;
        }
    }
}
