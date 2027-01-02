package cn.injection.accessor;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LocalPlayer.class)
public interface LeaderPlayerAccessor {
    @Accessor("wasSprinting")
    boolean leader$wasSprinting();
}
