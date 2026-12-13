package cn.injection.accessor;

import com.mojang.realmsclient.client.RealmsClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(RealmsClient.class)
public interface RealmsClientAccessor {
    @Invoker("<init>")
    static RealmsClient createForSession(String sessionId, String name, Minecraft minecraft) {
        throw new AssertionError();
    }

    @Accessor("realmsClientInstance")
    static void setRealmsClientInstance(RealmsClient client) {
        throw new AssertionError();
    }
}
