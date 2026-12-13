package cn.injection;

import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.RaindropContainer;
import cn.leader.util.render.RaindropLyrics;
import cn.leader.util.render.SkiaRender;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.skija.Canvas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({InventoryScreen.class, CreativeModeInventoryScreen.class})
public abstract class MixinInventoryScreen extends AbstractContainerScreen<AbstractContainerMenu>
        implements RaindropContainer {
    protected MixinInventoryScreen(AbstractContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    public void extractTransparentBackground(GuiGraphicsExtractor graphics) {
        if (!RaindropContainer.active()) super.extractTransparentBackground(graphics);
    }

    // Skip just the opaque sheet, keeping the player, tabs, recipe book and scrollbar.
    @WrapOperation(method = "extractBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
    private void leaderInventorySheet(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier texture,
                                      int x, int y, float u, float v, int w, int h, int tw, int th, Operation<Void> original) {
        if (!RaindropContainer.active() || w != imageWidth || h != imageHeight) {
            original.call(graphics, pipeline, texture, x, y, u, v, w, h, tw, th);
        }
    }

    @WrapOperation(method = "extractLabels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
    private void leaderInventoryLabel(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y,
                                      int color, boolean shadow, Operation<Void> original) {
        if (RaindropContainer.active()) {
            original.call(graphics, font, RaindropLyrics.styled(text), x, y, 0xFFF1F7FF, true);
        } else {
            original.call(graphics, font, text, x, y, color, shadow);
        }
    }

    @Override
    public void leaderDrawGlass(Canvas canvas) {
        ColdMist.panel(canvas, leftPos, topPos, imageWidth, imageHeight, 1F);
        boolean creative = (Object) this instanceof CreativeModeInventoryScreen;
        if (!creative) {
            SkiaRender.roundRect(canvas, leftPos + 26F, topPos + 8F, 49F, 70F, 4F, 0x3213233A);
            SkiaRender.line(canvas, leftPos + 131F, topPos + 32F, leftPos + 139F, topPos + 32F, 1F, 0x9ACBE1FA);
            SkiaRender.line(canvas, leftPos + 136F, topPos + 29F, leftPos + 139F, topPos + 32F, 1F, 0x9ACBE1FA);
            SkiaRender.line(canvas, leftPos + 136F, topPos + 35F, leftPos + 139F, topPos + 32F, 1F, 0x9ACBE1FA);
        } else if (!((CreativeModeInventoryScreen) (Object) this).isInventoryOpen()) {
            SkiaRender.roundRect(canvas, leftPos + 175F, topPos + 18F, 12F, 112F, 3F, 0x380A1831);
        }
        for (var slot : menu.slots) {
            if (!slot.isActive() || slot.x < 0 || slot.y < 0 || slot.x + 16 > imageWidth || slot.y + 16 > imageHeight) continue;
            float x = leftPos + slot.x;
            float y = topPos + slot.y;
            boolean trash = creative && slot.x == 173 && slot.y == 112;
            SkiaRender.roundRect(canvas, x, y, 16F, 16F, 2.3F, trash ? 0x55B54A60 : 0x2B11213B);
            if (trash) {
                SkiaRender.line(canvas, x + 5F, y + 5F, x + 11F, y + 11F, 1.3F, 0xFFFFADB6);
                SkiaRender.line(canvas, x + 5F, y + 11F, x + 11F, y + 5F, 1.3F, 0xFFFFADB6);
            }
        }
    }
}
