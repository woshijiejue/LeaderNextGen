package cn.injection;

import cn.leader.ui.hud.RaindropContainer;
import cn.leader.util.render.RaindropLyrics;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractContainerScreen.class)
public abstract class MixinAbstractContainerScreen {
    @WrapOperation(method = "extractLabels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
    private void leaderGlassLabel(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int color,
                                  boolean shadow, Operation<Void> original) {
        if (this instanceof RaindropContainer && RaindropContainer.active()) {
            original.call(graphics, font, RaindropLyrics.styled(text), x, y, 0xFFF1F7FF, true);
        } else {
            original.call(graphics, font, text, x, y, color, shadow);
        }
    }
}
