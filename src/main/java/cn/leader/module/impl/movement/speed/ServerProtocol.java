package cn.leader.module.impl.movement.speed;

import java.lang.reflect.Method;
import net.minecraft.SharedConstants;

final class ServerProtocol {
    static final int V1_21_2 = 768;

    private static final ChosenVersion CHOSEN = ChosenVersion.find();

    private ServerProtocol() {
    }

    static int version() {
        int own = SharedConstants.getCurrentVersion().protocolVersion();
        return CHOSEN != null ? CHOSEN.read(own) : own;
    }

    private record ChosenVersion(Method api, Method target, Method number) {
        private static ChosenVersion find() {
            try {
                Method api = Class.forName("com.viaversion.viafabricplus.ViaFabricPlus").getMethod("api");
                Method target = api.getReturnType().getMethod("targetVersion");
                return new ChosenVersion(api, target, target.getReturnType().getMethod("getVersion"));
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }

        private int read(int fallback) {
            try {
                return (int) this.number.invoke(this.target.invoke(this.api.invoke(null)));
            } catch (ReflectiveOperationException e) {
                return fallback;
            }
        }
    }
}
