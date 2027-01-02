package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.visual.esp.EspProjection;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.MonolithItems;
import cn.leader.ui.clickgui.ClickGUIScreen;
import cn.leader.ui.music.MusicPage;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.WorldPalette;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.jetbrains.skija.Canvas;

public final class ESP extends Module {
    private static final int OUTLINE = 0xE6000000 | (WorldPalette.SILVER & 0xFFFFFF);
    private static final int SHADOW_LINE = 0xC2000000 | (WorldPalette.SHADOW & 0xFFFFFF);

    public final BoolValue silhouette = new BoolValue("Silhouette", true, MonolithTheme::active);
    public final ModeValue boxMode = new ModeValue("Box", "Corners", this::usesBoxes, "None", "Full", "Corners");
    public final BoolValue healthBar = new BoolValue("Health Bar", true);
    public final BoolValue armorBar = new BoolValue("Armor Bar", true);
    public final BoolValue nametags = new BoolValue("Name Tags", true);
    public final BoolValue boxFill = new BoolValue("Box Fill", false, this::usesBoxes);
    public final NumberValue fillAlpha = new NumberValue("Fill Opacity", 0.12F, 0.02F, 0.3F, 0.01F,
            () -> usesBoxes() && boxFill.getValue());
    private EspProjection projection;

    public ESP() {
        super("ESP", Category.Visual);
        setDescription("Entity outlines, names, health and armor");
    }

    public void clearProjection() {
        projection = null;
    }

    private boolean usesBoxes() {
        return !MonolithTheme.active() || !silhouette.getValue();
    }

    public boolean replacesNameTags() {
        var screen = mc.gui.screen();
        return !usesBoxes() && nametags.getValue() && !(screen instanceof ClickGUIScreen)
                && !(screen instanceof MusicPage) && !(screen instanceof PauseScreen)
                && instance.getSkiaManager().skia.isAvailable();
    }

    public void captureProjection(CameraRenderState camera, Matrix4f worldProjection) {
        if (!camera.initialized || camera.pos == null || mc.level == null) return;
        var target = mc.gameRenderer.mainRenderTarget();
        float scale = mc.getWindow().getGuiScale();
        if (target == null || target.width <= 0 || target.height <= 0 || scale <= 0F) return;
        Matrix4f viewProjection = new Matrix4f(worldProjection)
                .mul(RenderSystem.getModelViewMatrixCopy()).mul(camera.viewRotationMatrix);
        projection = new EspProjection(viewProjection, camera.pos, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne(),
                target.width / scale, target.height / scale);
    }

    @EventTarget
    public void onRenderSkia(RenderSkiaEvent event) {
        if (event.getLayer() != RenderSkiaEvent.Layer.HUD) return;
        EspProjection frame = projection;
        if (frame == null || mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;

        boolean monolith = !usesBoxes();
        if (monolith && !nametags.getValue()) return;
        GuiGraphicsExtractor graphics = monolith && armorBar.getValue() ? MonolithItems.graphics() : null;
        for (LivingEntity entity : instance.getTargetManager().getTargets()) {
            if (entity.isRemoved() || entity.level() != mc.level) continue;
            if (entity.equals(mc.player) && mc.options.getCameraType().isFirstPerson()) continue;

            if (EntityUtil.isSelected(entity)) {
                draw(event.getCanvas(), entity, frame, monolith, graphics);
            }
        }
    }

    private void draw(Canvas canvas, LivingEntity entity, EspProjection frame, boolean monolith, GuiGraphicsExtractor graphics) {
        float delta = mc.getDeltaTracker().getGameTimeDeltaPartialTick(!mc.level.tickRateManager().isEntityFrozen(entity));
        Vec3 offset = entity.getPosition(delta).subtract(entity.position());
        var box = entity.getBoundingBox().move(offset).inflate(0.05D).expandTowards(0D, 0.10D, 0D);
        EspProjection.Bounds bounds = frame.project(box);
        if (bounds == null) return;

        float minX = bounds.left(), minY = bounds.top(), maxX = bounds.right(), maxY = bounds.bottom();
        float w = maxX - minX;
        float h = maxY - minY;
        if (monolith) {
            monolithTag(canvas, entity, graphics, minX + w / 2F, minY, frame.width());
            return;
        }

        if (boxFill.getValue() && !boxMode.is("None")) {
            SkiaRender.verticalGradient(canvas, minX, minY, w, h, 1.5F,
                    SkiaRender.alpha(WorldPalette.SILVER, fillAlpha.getValue() * 0.24F),
                    SkiaRender.alpha(WorldPalette.MIST, fillAlpha.getValue()));
        }

        if (boxMode.is("Full")) {
            SkiaRender.roundRectOutline(canvas, minX, minY, w, h, 1.5F, 1.8F, SHADOW_LINE);
            SkiaRender.roundRectOutline(canvas, minX, minY, w, h, 1.5F, 0.8F, OUTLINE);
        } else if (boxMode.is("Corners")) {
            float len = Math.min(Math.min(w, h) * 0.25F, 9.0F);
            corners(canvas, minX, minY, maxX, maxY, len, 1.8F, SHADOW_LINE);
            corners(canvas, minX, minY, maxX, maxY, len, 0.85F, OUTLINE);
        }

        if (healthBar.getValue() && entity.getHealth() > 0) {
            float ratio = healthRatio(entity);
            drawBar(canvas, minX - 3.6F, minY, h, ratio, healthColor(ratio));
        }

        if (armorBar.getValue() && entity.getArmorValue() > 0) {
            float ratio = Math.clamp(entity.getArmorValue() / 20.0F, 0F, 1F);
            drawBar(canvas, maxX + 1.5F, minY, h, ratio, WorldPalette.SLATE);
        }

        if (nametags.getValue()) {
            nametag(canvas, entity, minX + w / 2, minY, frame.width());
        }
    }

    private void monolithTag(Canvas canvas, LivingEntity entity, GuiGraphicsExtractor graphics,
                             float cx, float top, float screenWidth) {
        float scale = MonolithTheme.hudScale();
        float screen = screenWidth / scale;
        float center = cx / scale;
        float y = top / scale - 10.5F;
        if (y < 0F) return;
        var font = MonolithTheme.semibold(5.9F);
        float hp = Math.max(0F, entity.getHealth());
        int tenths = Math.round(hp * 10F);
        String health = tenths % 10 == 0 ? Integer.toString(tenths / 10) : Float.toString(tenths / 10F);
        var state = MonolithTheme.compareHealth(mc.player, entity);
        float extra = healthBar.getValue() ? font.getStringWidth(health) + font.getStringWidth(state.label) + 3F : 0F;
        String name = MonolithTheme.fit(font, entity.getName().getString(), Math.min(90F, screen - 10F - extra));
        float nw = font.getStringWidth(name);
        float width = nw + extra + 5F;
        float x = Math.clamp(center - width / 2F, 2F, Math.max(2F, screen - width - 2F));
        canvas.save();
        try {
            canvas.scale(scale, scale);
            SkiaRender.roundRect(canvas, x, y, width, 9.5F, 2.5F, 0xBC050509);
            font.drawStringCenteredY(canvas, name, x + 2.5F, y + 4.75F, MonolithTheme.TEXT, true);
            if (healthBar.getValue()) {
                int healthColor = healthRatio(entity) > 0.5F ? MonolithTheme.MINT : 0xFFFF526C;
                font.drawStringCenteredY(canvas, health, x + nw + 4F, y + 4.75F, healthColor, true);
                font.drawStringCenteredY(canvas, state.label, x + width - 2.5F - font.getStringWidth(state.label),
                        y + 4.75F, state.color, true);
            }
            if (graphics != null) MonolithItems.equipment(canvas, graphics, entity, center, y - 1.5F, scale, screen, true);
        } finally {
            canvas.restore();
        }
    }

    private static void drawBar(Canvas canvas, float x, float y, float height, float ratio, int color) {
        SkiaRender.roundRect(canvas, x, y, 2.0F, height, 1.0F, SHADOW_LINE);
        float filled = height * ratio;
        if (filled > 0F) SkiaRender.roundRect(canvas, x + 0.45F, y + height - filled, 1.1F, filled, 0.55F, color);
    }

    private static float healthRatio(LivingEntity living) {
        return Math.clamp(living.getHealth() / Math.max(1F, living.getMaxHealth()), 0F, 1F);
    }

    private static int healthColor(float ratio) {
        return ColorUtil.interpolate(WorldPalette.ROSE, WorldPalette.MOSS, Math.clamp((ratio - 0.25F) * 2F, 0F, 1F));
    }

    private static void corners(Canvas canvas, float x1, float y1, float x2, float y2, float len, float width, int color) {
        SkiaRender.line(canvas, x1, y1, x1 + len, y1, width, color);
        SkiaRender.line(canvas, x1, y1, x1, y1 + len, width, color);
        SkiaRender.line(canvas, x2, y1, x2 - len, y1, width, color);
        SkiaRender.line(canvas, x2, y1, x2, y1 + len, width, color);
        SkiaRender.line(canvas, x1, y2, x1 + len, y2, width, color);
        SkiaRender.line(canvas, x1, y2, x1, y2 - len, width, color);
        SkiaRender.line(canvas, x2, y2, x2 - len, y2, width, color);
        SkiaRender.line(canvas, x2, y2, x2, y2 - len, width, color);
    }

    private void nametag(Canvas canvas, LivingEntity living, float centerX, float top, float screenWidth) {
        SkiaFont nameFont = Fonts.medium(8.5F);
        SkiaFont numberFont = Fonts.number(7.5F);

        String name = living.getName().getString();
        String health = String.format(java.util.Locale.ROOT, "%.1f", Math.max(0.0F, living.getHealth()));
        String distance = String.format(java.util.Locale.ROOT, "%.1fm", mc.player.distanceTo(living));

        name = trim(nameFont, name, Math.max(0F, Math.min(110F, screenWidth - 24F
                - numberFont.getStringWidth(health) - numberFont.getStringWidth(distance))));
        float nameWidth = nameFont.getStringWidth(name);
        float healthWidth = numberFont.getStringWidth(health);
        float distanceWidth = numberFont.getStringWidth(distance);

        float width = nameWidth + healthWidth + distanceWidth + 20F;
        float height = 14F;
        float x = Math.clamp(centerX - width / 2F, 2F, Math.max(2F, screenWidth - width - 2F));
        float y = Math.max(2F, top - height - 4F);
        float centerY = y + height / 2;

        SkiaRender.roundRect(canvas, x, y, width, height, 2F, SkiaRender.alpha(WorldPalette.SHADOW, 0.86F));
        float textX = x + 5F;
        nameFont.drawStringCenteredY(canvas, name, textX, centerY, WorldPalette.SILVER, false);
        textX += nameWidth + 6F;
        SkiaRender.line(canvas, textX - 3F, centerY - 2.5F, textX - 3F, centerY + 2.5F, 0.6F, WorldPalette.MIST);
        numberFont.drawStringCenteredY(canvas, health, textX, centerY, healthColor(healthRatio(living)), false);
        textX += healthWidth + 4F;
        numberFont.drawStringCenteredY(canvas, distance, textX, centerY, WorldPalette.SLATE, false);
    }

    private static String trim(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String trimmed = text;
        while (!trimmed.isEmpty() && font.getStringWidth(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.offsetByCodePoints(trimmed.length(), -1));
        }
        return trimmed.isEmpty() && font.getStringWidth("…") > maxWidth ? "" : trimmed + "…";
    }
}
