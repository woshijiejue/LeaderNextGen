package cn.leader.module;

import cn.leader.module.impl.combat.AutoProjectiles;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.combat.Velocity;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.movement.Speed;
import cn.leader.module.impl.visual.ESP;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** Check module entry points and Velocity callbacks without starting Minecraft. */
public final class ModuleLayoutCheck {
    public static void main(String[] args) throws ReflectiveOperationException {
        var lookup = MethodHandles.publicLookup();
        for (Class<? extends Module> type : List.of(KillAura.class, Velocity.class, Backtrack.class,
                AutoProjectiles.class, AntiVoid.class, Scaffold.class, Speed.class, ESP.class)) {
            lookup.findConstructor(type, MethodType.methodType(void.class));
        }

        Class<?> callbacks = cn.leader.module.impl.combat.velocity.Velocity.class;
        for (String name : List.of("disconnect", "yieldForAntiVoid", "tick", "click")) {
            lookup.findStatic(callbacks, name, MethodType.methodType(void.class));
        }
        for (String name : List.of("reservesMovement", "ownsActions", "windowActive")) {
            lookup.findStatic(callbacks, name, MethodType.methodType(boolean.class));
        }
        lookup.findStatic(callbacks, "allow", MethodType.methodType(boolean.class, Packet.class, PacketListener.class));
        lookup.findStatic(callbacks, "movementWritten", MethodType.methodType(void.class, Connection.class, boolean.class));
        lookup.findStatic(callbacks, "submitted", MethodType.methodType(void.class, Packet.class));
        System.out.println("Module layout compatibility checks passed");
    }
}
