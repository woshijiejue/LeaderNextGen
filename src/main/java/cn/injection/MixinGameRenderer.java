package cn.injection;

import cn.leader.Client;
import cn.leader.event.impl.Render3DEvent;
import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.impl.visual.ESP;
import cn.leader.module.impl.visual.NoHurtCam;
import cn.leader.ui.menu.BailuMenuScreen;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.RaindropGlow;
import cn.leader.util.render.RaindropTheme;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer implements IMinecraft {

    @Inject(method = "render", at = @At("HEAD"))
    private void clearEspFrame(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
        Client client = Client.instance;
        if (client != null && client.getModuleManager() != null) {
            ESP esp = client.getModuleManager().getModule(ESP.class);
            if (esp != null) esp.clearProjection();
        }
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"),
            index = 0)
    private Matrix4f captureEspProjection(Matrix4f projection) {
        ESP esp = instance.getModuleManager().getModule(ESP.class);
        if (esp != null && esp.isEnabled()) {
            GameRenderer renderer = (GameRenderer) (Object) this;
            esp.captureProjection(renderer.gameRenderState().levelRenderState.cameraRenderState, projection);
        }
        return projection;
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V", shift = At.Shift.AFTER))
    private void renderWorld(DeltaTracker tickCounter, CallbackInfo ci) {
        instance.getEventManager().call(new Render3DEvent(new PoseStack(), tickCounter.getGameTimeDeltaPartialTick(true)));
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V",
            shift = At.Shift.AFTER))
    private void leaderGlowHand(DeltaTracker tickCounter, CallbackInfo ci) {
        if (RaindropTheme.playerGlow() && mc.options.getCameraType().isFirstPerson() && !mc.gui.hud.isHidden()
                && mc.player != null && !mc.player.isSpectator() && mc.getCameraEntity() == mc.player) {
            RaindropGlow.hand(((GameRenderer) (Object) this).mainRenderTarget());
        }
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void renderSkia(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
        if (mc.player == null || mc.level == null) return;

        instance.getSkiaManager().render(RenderSkiaEvent.Layer.HUD);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER))
    private void renderSkiaScreen(DeltaTracker tickCounter, boolean tick, CallbackInfo ci) {
        if (mc.gui.screen() instanceof BailuMenuScreen) {
            instance.getSkiaManager().render(RenderSkiaEvent.Layer.SCREEN);
            return;
        }
        if (mc.player == null || mc.level == null) return;

        instance.getSkiaManager().render(RenderSkiaEvent.Layer.SCREEN);
    }

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void tiltViewWhenHurt(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
        if (instance.getModuleManager().getModule(NoHurtCam.class).isEnabled()) {
            ci.cancel();
        }
    }
}
