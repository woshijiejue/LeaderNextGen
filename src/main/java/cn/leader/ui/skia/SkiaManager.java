package cn.leader.ui.skia;

import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.impl.visual.ColdMistWorld;
import cn.leader.module.impl.visual.Notifications;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.clickgui.ClickGUIScreen;
import cn.leader.ui.menu.BailuMenuScreen;
import cn.leader.ui.music.MusicPage;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Atmosphere;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import org.jetbrains.skija.ColorFilter;
import org.jetbrains.skija.ColorMatrix;
import org.jetbrains.skija.Image;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Canvas;
import net.minecraft.util.Mth;

public class SkiaManager implements IMinecraft {
    public final Skia skia = new Skia();
    private final Backdrop backdrop = new Backdrop();
    private Paint worldGrade;
    private boolean frostedCards;
    private boolean trackingView;
    private float lastYaw;
    private float lastPitch;
    private int lastCameraCut;

    public SkiaManager() {
        instance.getEventManager().register(this);
    }

    public Backdrop backdrop() {
        return backdrop;
    }

    public boolean hasFrostedCards() {
        return frostedCards && backdrop.isReady();
    }

    public void render(RenderSkiaEvent.Layer layer) {
        var screen = mc.gui.screen();
        if (layer == RenderSkiaEvent.Layer.HUD && screen != null) trackingView = false;
        if (screen instanceof MusicPage || screen instanceof PauseScreen) return;
        boolean clickGui = screen instanceof ClickGUIScreen;
        if (clickGui && layer == RenderSkiaEvent.Layer.HUD) return;
        if (!skia.isAvailable()) return;
        if (layer == RenderSkiaEvent.Layer.SCREEN && !clickGui && !(screen instanceof BailuMenuScreen)) return;

        if (skia.context == null) skia.initSkia();
        skia.checkAndUpdateSurface();
        skia.beginFrame();

        try {
            if (layer == RenderSkiaEvent.Layer.HUD) drawWorldEffects(screen == null);
            PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
            if (layer == RenderSkiaEvent.Layer.HUD && (screen == null || screen instanceof ChatScreen)
                    && !mc.gui.hud.isHidden() && post != null && post.blurActive()) {
                backdrop.capture(skia, post.downsample(), post.blurRadius.getValue());
                frostedCards = post.frostedCards.getValue();
            }

            float scale = (float) mc.getWindow().getGuiScale();
            skia.canvas.save();
            try {
                skia.canvas.scale(scale, scale);

                if (layer == RenderSkiaEvent.Layer.SCREEN) {
                    if (mc.gui.screen() instanceof ClickGUIScreen clickGUI) {
                        clickGUI.renderSkia(skia.canvas);
                        Notifications notifications = instance.getModuleManager().getModule(Notifications.class);
                        if (notifications.isEnabled()) notifications.render(skia.canvas);
                    } else if (mc.gui.screen() instanceof BailuMenuScreen menu) {
                        menu.renderSkia(skia.canvas);
                    }
                } else {
                    instance.getEventManager().call(new RenderSkiaEvent(skia.canvas, layer));
                }
            } finally {
                skia.canvas.restore();
            }
        } finally {
            frostedCards = false;
            backdrop.release();
            skia.endFrame();
        }
    }

    private void drawWorldEffects(boolean inWorld) {
        ColdMistWorld mist = ColdMistWorld.enabled();
        if (inWorld && mist != null && mist.motionBlur.getValue()) {
            drawTurnBlur(skia.canvas, mist.intensity.getValue());
        } else {
            trackingView = false;
        }

        float rain = 0F;
        if (mc.level != null) {
            float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            rain = Atmosphere.sceneRainStrength(mc.level, mc.level.getRainLevel(partial));
        }
        float tint = mist != null && mist.tint.getValue() ? mist.intensity.getValue() : 0F;
        float strength = Math.max(tint, Math.min(1F, rain) * 0.96F);
        if (strength > 0F) drawGradedWorld(strength);
    }

    private void drawTurnBlur(Canvas canvas, float intensity) {
        var camera = mc.gameRenderer.mainCamera();
        int cut = Atmosphere.cameraCut();
        float yaw = camera.yRot();
        float pitch = camera.xRot();
        if (trackingView && cut == lastCameraCut) {
            float horizontal = Math.abs(Mth.wrapDegrees(yaw - lastYaw));
            float vertical = Math.abs(pitch - lastPitch);
            float turn = Math.max(horizontal, vertical);
            if (turn > 0.65F && turn < 42F) {
                backdrop.capture(skia, 4, horizontal >= vertical ? 7F : 1F, vertical > horizontal ? 7F : 1F);
                float opacity = Math.min(0.24F, turn * 0.024F) * intensity;
                backdrop.draw(canvas, 0, 0, skia.getWidth(), skia.getHeight(), 0,
                        skia.getWidth(), skia.getHeight(), opacity);
                backdrop.release();
            }
        }
        lastYaw = yaw;
        lastPitch = pitch;
        lastCameraCut = cut;
        trackingView = true;
    }

    private void drawGradedWorld(float strength) {
        if (worldGrade == null) {
            // Mix toward luminance and cool the highlights while keeping the black point.
            try (ColorFilter filter = ColorFilter.makeMatrix(new ColorMatrix(
                    0.41F, 0.38F, 0.04F, 0, 0,
                    0.12F, 0.72F, 0.04F, 0, 0,
                    0.13F, 0.43F, 0.39F, 0, 0,
                    0, 0, 0, 1, 0))) {
                worldGrade = new Paint().setColorFilter(filter);
            }
        }
        worldGrade.setAlphaf(strength);
        try (Image world = skia.surface.makeImageSnapshot()) {
            skia.canvas.drawImage(world, 0, 0, worldGrade);
        }
    }

    public void destroy() {
        if (worldGrade != null) {
            worldGrade.close();
            worldGrade = null;
        }
        backdrop.destroy();
        skia.cleanup();
    }
}
