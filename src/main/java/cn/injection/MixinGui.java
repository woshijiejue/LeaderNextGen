package cn.injection;

import cn.leader.Client;
import cn.leader.module.impl.misc.GuiMove;
import cn.leader.ui.menu.BailuMenuScreen;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class MixinGui {
    @WrapWithCondition(method = "setScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/KeyMapping;releaseAll()V"), require = 1)
    private boolean leader$releaseKeys() {
        if (Client.instance == null || Client.instance.getModuleManager() == null) return true;
        GuiMove guiMove = Client.instance.getModuleManager().getModule(GuiMove.class);
        return guiMove == null || !guiMove.keepKeyStates(((Gui) (Object) this).screen());
    }

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void replaceTitleScreen(Screen screen, CallbackInfo ci) {
        if (screen instanceof TitleScreen) {
            ci.cancel();
            ((Gui) (Object) this).setScreen(new BailuMenuScreen());
        }
    }
}
