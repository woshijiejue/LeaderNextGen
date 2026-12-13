package cn.injection;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.resources.server.DownloadedPackSource$4")
public abstract class MixinServerPackDownloader {
    @ModifyExpressionValue(method = "createDownloadHeaders", at = @At(value = "FIELD", target =
            "Lnet/minecraft/client/resources/server/DownloadedPackSource$4;val$user:Lnet/minecraft/client/User;"))
    private User leader$useCurrentAccount(User launchUser) {
        var minecraft = Minecraft.getInstance();
        return minecraft == null ? launchUser : minecraft.getUser();
    }
}
