package cn.injection;

import cn.leader.ui.hud.ColdMist;
import cn.leader.module.impl.visual.HUD;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.RaindropTheme;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class MixinHud implements IMinecraft {
    @Shadow @Final private static Identifier HOTBAR_SPRITE;
    @Shadow @Final private static Identifier HOTBAR_SELECTION_SPRITE;
    @Shadow @Final private static Identifier HOTBAR_OFFHAND_LEFT_SPRITE;
    @Shadow @Final private static Identifier HOTBAR_OFFHAND_RIGHT_SPRITE;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void clearSidebarBounds(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        ColdMist.setSidebarBounds(0, 0, 0);
    }

    @WrapOperation(method = "displayScoreboardSidebar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 1))
    private void trackSidebarBounds(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom,
                                    int color, Operation<Void> original) {
        ColdMist.setSidebarBounds(left, top - 10, bottom);
        original.call(graphics, left, top, right, bottom, color);
    }

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true)
    private void hideVanillaEffectIcons(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        ci.cancel();
    }

    @WrapOperation(method = "extractItemHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void leader$hotbarBackdrop(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                       int x, int y, int width, int height, Operation<Void> original) {
        var manager = instance == null ? null : instance.getModuleManager();
        var hud = manager == null ? null : manager.getModule(HUD.class);
        if (hud != null && hud.customHotbar()) {
            if (sprite == HOTBAR_SPRITE) return;
            if (RaindropTheme.active() && (sprite == HOTBAR_SELECTION_SPRITE
                    || sprite == HOTBAR_OFFHAND_LEFT_SPRITE || sprite == HOTBAR_OFFHAND_RIGHT_SPRITE)) return;
        }
        original.call(graphics, pipeline, sprite, x, y, width, height);
    }
}
