package cn.leader.ui.skia;

import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.impl.visual.ColdMistWorld;
import cn.leader.module.impl.visual.Notifications;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.clickgui.ClickGUIScreen;
import cn.leader.ui.hud.RaindropContainer;
import cn.leader.ui.hud.RaindropGlass;
import cn.leader.ui.hud.RaindropListStyle;
import cn.leader.ui.menu.BailuMenuScreen;
import cn.leader.ui.music.MusicPage;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropTheme;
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
    private final Backdrop turnBackdrop = new Backdrop();
    private Paint worldGrade;
    private Paint rainGrade;
    private boolean frostedCards;
    private RaindropGlass.Effects hudEffects = RaindropGlass.Effects.NONE;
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

    public RaindropGlass.Effects raindropHudEffects() {
        return hudEffects;
    }

    public void captureBackdrop(PostProcessing post) {
        if (post == null || !post.blurActive()) return;
        backdrop.capture(skia, post.downsample(), post.blurRadius.getValue());
        frostedCards = post.frostedCards.getValue();
    }

    public void render(RenderSkiaEvent.Layer layer) {
        var screen = mc.gui.screen();
        if (layer == RenderSkiaEvent.Layer.HUD && screen != null) trackingView = false;
        if (screen instanceof MusicPage || screen instanceof PauseScreen) return;
        boolean clickGui = screen instanceof ClickGUIScreen;
        if (clickGui && layer == RenderSkiaEvent.Layer.HUD) return;
        if (!skia.isAvailable()) return;
        if (layer == RenderSkiaEvent.Layer.SCREEN && !clickGui && !(screen instanceof BailuMenuScreen)) return;

        skia.beginFrame();

        try {
            PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
            boolean raindrop = RaindropTheme.active();
            if (raindrop && post != null && post.isEnabled()) {
                boolean shadow = post.shadowActive();
                boolean glow = post.raindropGlowActive();
                hudEffects = new RaindropGlass.Effects(
                        shadow ? post.shadowRadius.getValue() : 0F, shadow ? post.shadowAlpha.getValue() : 0F,
                        glow ? post.glowRadius.getValue() : 0F, glow ? post.glowAlpha.getValue() : 0F);
            }
            RaindropContainer glassChest = layer == RenderSkiaEvent.Layer.HUD
                    && screen instanceof RaindropContainer container && RaindropContainer.active() ? container : null;
            if (layer == RenderSkiaEvent.Layer.HUD) drawWorldEffects(screen == null);
            if (layer == RenderSkiaEvent.Layer.HUD && (glassChest != null
                    || (raindrop || screen == null || screen instanceof ChatScreen) && !mc.gui.hud.isHidden())) {
                if (raindrop) {
                    captureRaindropBackdrop(post, glassChest != null);
                } else {
                    captureBackdrop(post);
                }
            }

            float scale = (float) mc.getWindow().getGuiScale();
            skia.canvas.save();
            try {
                skia.canvas.scale(scale, scale);

                if (layer == RenderSkiaEvent.Layer.SCREEN) {
                    if (mc.gui.screen() instanceof ClickGUIScreen clickGUI) {
                        clickGUI.renderSkia(skia.canvas);
                        Notifications notifications = instance.getModuleManager().getModule(Notifications.class);
                        if (notifications.isEnabled()) {
                            notifications.updatePos();
                            notifications.renderAtScale(skia.canvas, raindrop ? RaindropTheme.cardScale() : 1F);
                        }
                    } else if (mc.gui.screen() instanceof BailuMenuScreen menu) {
                        menu.renderSkia(skia.canvas);
                    }
                } else {
                    instance.getEventManager().call(new RenderSkiaEvent(skia.canvas, layer));
                    if (glassChest != null) glassChest.leaderDrawGlass(skia.canvas);
                }
            } finally {
                skia.canvas.restore();
            }
        } finally {
            frostedCards = false;
            hudEffects = RaindropGlass.Effects.NONE;
            backdrop.release();
            skia.endFrame();
        }
    }

    private void captureRaindropBackdrop(PostProcessing post, boolean chest) {
        if (post == null || !post.blurActive() || !post.frostedCards.getValue()) return;
        float sigma = Math.clamp(skia.getHeight() / 145F, 4F, 16F) * post.blurRadius.getValue() / 12F;
        backdrop.capture(skia, post.downsample(), chest ? sigma * 1.3F : sigma);
        frostedCards = backdrop.isReady();
    }

    private void drawWorldEffects(boolean inWorld) {
        ColdMistWorld mist = ColdMistWorld.enabled();
        boolean rainBlur = RaindropTheme.turnBlur();
        if (inWorld && (rainBlur || mist != null && mist.motionBlur.getValue())) {
            drawTurnBlur(skia.canvas, rainBlur ? 0.72F : mist.intensity.getValue());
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
        boolean rainPalette = RaindropTheme.weather() && rain > 0F;
        if (strength > 0F) drawGradedWorld(rainPalette ? Math.max(0.82F, strength) : strength, rainPalette);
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
                turnBackdrop.capture(skia, 4,
                        horizontal >= vertical ? 7F : 1F, vertical > horizontal ? 7F : 1F);
                float opacity = Math.min(0.24F, turn * 0.024F) * intensity;
                turnBackdrop.draw(canvas, 0, 0, skia.getWidth(), skia.getHeight(), 0,
                        skia.getWidth(), skia.getHeight(), opacity);
                turnBackdrop.release();
            }
        }
        lastYaw = yaw;
        lastPitch = pitch;
        lastCameraCut = cut;
        trackingView = true;
    }

    private void drawGradedWorld(float strength, boolean rainPalette) {
        if (rainPalette && rainGrade == null) {
            try (ColorFilter filter = ColorFilter.makeMatrix(new ColorMatrix(
                    0.44F, 0.31F, 0.06F, 0, 0,
                    0.14F, 0.68F, 0.07F, 0, 0,
                    0.14F, 0.30F, 0.59F, 0, 0,
                    0, 0, 0, 1, 0))) {
                rainGrade = new Paint().setColorFilter(filter);
            }
        } else if (!rainPalette && worldGrade == null) {
            // Mix toward luminance and cool the highlights while keeping the black point.
            try (ColorFilter filter = ColorFilter.makeMatrix(new ColorMatrix(
                    0.41F, 0.38F, 0.04F, 0, 0,
                    0.12F, 0.72F, 0.04F, 0, 0,
                    0.13F, 0.43F, 0.39F, 0, 0,
                    0, 0, 0, 1, 0))) {
                worldGrade = new Paint().setColorFilter(filter);
            }
        }
        Paint grade = rainPalette ? rainGrade : worldGrade;
        grade.setAlphaf(strength);
        try (Image world = skia.surface.makeImageSnapshot()) {
            skia.canvas.drawImage(world, 0, 0, grade);
        }
    }

    public void destroy() {
        if (worldGrade != null) {
            worldGrade.close();
            worldGrade = null;
        }
        if (rainGrade != null) {
            rainGrade.close();
            rainGrade = null;
        }
        backdrop.destroy();
        turnBackdrop.destroy();
        RaindropListStyle.close();
        skia.cleanup();
    }
}
