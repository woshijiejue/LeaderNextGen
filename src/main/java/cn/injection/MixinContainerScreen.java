package cn.injection;

import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.RaindropContainer;
import cn.leader.util.render.SkiaRender;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import org.jetbrains.skija.Canvas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ContainerScreen.class)
public abstract class MixinContainerScreen extends AbstractContainerScreen<ChestMenu> implements RaindropContainer {
    protected MixinContainerScreen(ChestMenu menu, Inventory inventory, Component title, int width, int height) {
        super(menu, inventory, title, width, height);
    }

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void leaderGlassBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tick, CallbackInfo ci) {
        if (RaindropContainer.active()) ci.cancel();
    }

    @Override
    public void leaderDrawGlass(Canvas canvas) {
        ColdMist.panel(canvas, leftPos, topPos, imageWidth, imageHeight, 1F);
        SkiaRender.line(canvas, leftPos + 8, topPos + inventoryLabelY - 4F,
                leftPos + imageWidth - 8, topPos + inventoryLabelY - 4F, 0.65F, 0x508DA7C2);
    }
}
