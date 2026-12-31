package cn.injection.accessor;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LocalPlayer.class)
public interface AmunixPlayerAccessor {
    @Accessor("wasSprinting")
    boolean amunix$wasSprinting();
}
