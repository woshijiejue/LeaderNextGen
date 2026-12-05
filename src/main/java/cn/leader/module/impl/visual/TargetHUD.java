package cn.leader.module.impl.visual;

import cn.injection.accessor.GuiAccessor;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.skija.Canvas;

public final class TargetHUD extends Drag {
    private final ModeValue style = new ModeValue("Style", "Classic", () -> !TerrainTheme.active(), "Classic", "Minimal", "Cold Mist");
    private final BoolValue healthBar = new BoolValue("Health Bar", true, this::detailedStyle);
    private final BoolValue showDistance = new BoolValue("Distance", true, this::detailedStyle);
    private final BoolValue showArmor = new BoolValue("Armor", true, this::detailedStyle);
    private final BoolValue showAbsorption = new BoolValue("Absorption", true, this::detailedStyle);
    private final BoolValue showEquipment = new BoolValue("Equipment Slots", true, this::detailedStyle);
    private final BoolValue background = new BoolValue("Background", true, this::detailedStyle);
    private final BoolValue showHeader = new BoolValue("Header", false, this::detailedStyle);

    private final EasingAnimation healthAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 300);
    private final EasingAnimation fadeAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 200);
    private LivingEntity lastTarget;

    public TargetHUD() {
        super("TargetHUD");
        setDescription("Target information overlay");
        percentX = 0.55F;
        percentY = 0.6F;
        setEnabled(true);
    }

    private boolean detailedStyle() {
        return TerrainTheme.active() || style.is("Classic");
    }

    @Override
    public void render(Canvas canvas) {
        if (mc.player == null || mc.level == null) {
            width = 0;
            height = 0;
            return;
        }

        boolean terrain = TerrainTheme.active();
        boolean coldMist = ColdMist.hudStyle() || style.is("Cold Mist");
        LivingEntity target = getModule(KillAura.class).getTarget();
        if (target == null && coldMist && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                && hit.getEntity() instanceof LivingEntity hovered) target = hovered;
        if (target == null && mc.gui.screen() instanceof ChatScreen) target = mc.player;

        boolean visible = target != null && target.isAlive();
        if (visible) {
            if (lastTarget != target) {
                healthAnimation.setValue(target.getHealth() / Math.max(1.0F, target.getMaxHealth()));
            }
            lastTarget = target;
        }
        fadeAnimation.run(visible ? 1.0F : 0.0F);
        float alpha = (float) fadeAnimation.getValue();
        if (lastTarget == null || alpha <= 0.02F) {
            width = 0;
            height = 0;
            return;
        }

        LivingEntity entity = lastTarget;
        if (coldMist && !terrain) {
            renderColdMist(canvas, entity, alpha);
            return;
        }
        if (style.is("Minimal") && !terrain) {
            renderMinimal(canvas, entity, alpha);
            return;
        }
        SkiaFont nameFont = Fonts.medium(terrain ? 8.5F : 9F);
        SkiaFont infoFont = Fonts.regular(terrain ? 7F : 7.5F);
        SkiaFont numberFont = terrain ? TerrainTheme.mono(7F) : Fonts.number(7.5F);

        float padding = terrain ? 4F : 6F;
        int avatar = terrain ? 18 : 22;
        int slotSize = terrain ? 12 : 16;
        boolean equipment = showEquipment.getValue();
        float top = showHeader.getValue() ? (terrain ? 12F : 16F) : padding;
        width = terrain ? (equipment ? 154F : 122F) : (equipment ? 178F : 145F);
        height = top + avatar + (healthBar.getValue() ? (terrain ? 5F : 7F) : 0F) + padding;

        int accent = terrain ? TerrainTheme.ACCENT : PanelRenderer.accent(0);
        int muted = terrain ? TerrainTheme.MUTED : 0xFFA9A9B2;
        canvas.save();
        if (background.getValue()) {
            if (terrain) PanelRenderer.terrainPanel(canvas, renderX, renderY, width, height, alpha);
            else PanelRenderer.panel(canvas, renderX, renderY, width, height,
                        Math.min(5.0F, PanelRenderer.radius()), alpha, accent, true);
        }

        SkiaRender.roundRect(canvas, renderX + (terrain ? 1 : 0), renderY + 5.0F, terrain ? 1F : 2F,
                Math.max(10.0F, height - 10.0F), terrain ? 0F : 1F, SkiaRender.alpha(accent, alpha));

        if (showHeader.getValue()) {
            float headerY = renderY + (terrain ? 6F : 8F);
            Fonts.medium(6.5F).drawStringCenteredY(canvas, "TARGET", renderX + padding,
                    headerY, SkiaRender.alpha(accent, alpha), false);
            SkiaRender.line(canvas, renderX + padding + 30.0F, headerY,
                    renderX + width - padding, headerY, 0.6F,
                    SkiaRender.alpha(terrain ? TerrainTheme.RULE : 0x35FFFFFF, alpha));
        }

        float avatarX = renderX + padding;
        float avatarY = renderY + top;
        float avatarRadius = terrain ? 2F : 4F;
        SkiaRender.roundRect(canvas, avatarX, avatarY, avatar, avatar, avatarRadius,
                SkiaRender.alpha(0xFF121217, 0.9F * alpha));
        SkiaRender.roundRectOutline(canvas, avatarX, avatarY, avatar, avatar, avatarRadius, 0.5F,
                SkiaRender.alpha(accent, 0.55F * alpha));

        drawHead(canvas, entity, avatarX, avatarY, avatar, alpha);

        String name = entity.getName().getString();

        float textX = avatarX + avatar + (terrain ? 5F : 6F);
        float equipmentX = renderX + width - padding - (4 * slotSize + 6);
        float textRight = equipment ? equipmentX - (terrain ? 5F : 6F) : renderX + width - padding;
        float nameY = avatarY + (terrain ? 5F : 7F);
        String distance = showDistance.getValue()
                ? String.format(java.util.Locale.ROOT, "%.1fm", mc.player.distanceTo(entity)) : "";
        float distanceWidth = distance.isEmpty() ? 0.0F : numberFont.getStringWidth(distance) + 5.0F;

        nameFont.drawStringCenteredY(canvas,
                trim(nameFont, name, Math.max(18.0F, textRight - textX - distanceWidth)), textX,
                nameY, SkiaRender.alpha(terrain ? TerrainTheme.TEXT : 0xFFF0F0F2, alpha), terrain);
        if (!distance.isEmpty()) {
            numberFont.drawStringCenteredY(canvas, distance,
                    textRight - numberFont.getStringWidth(distance), nameY,
                    SkiaRender.alpha(muted, alpha), terrain);
        }

        float health = Math.max(0.0F, entity.getHealth());
        String info = String.format(java.util.Locale.ROOT, "%.1f HP", health);
        if (showArmor.getValue()) info += "  ·  " + entity.getArmorValue() + " armor";
        infoFont.drawStringCenteredY(canvas, trim(infoFont, info, Math.max(18.0F, textRight - textX)),
                textX, avatarY + (terrain ? 13.5F : 16.5F), SkiaRender.alpha(terrain ? muted : 0xFFB9BAC2, alpha), terrain);

        if (healthBar.getValue()) {
            float barY = avatarY + avatar + (terrain ? 2F : 3F);
            float barWidth = Math.max(10.0F, textRight - textX);
            float barHeight = terrain ? 1F : 2F;
            float ratio = Math.max(0.0F, Math.min(1.0F, health / Math.max(1.0F, entity.getMaxHealth())));
            healthAnimation.run(ratio);
            float animated = Math.max(0.0F, Math.min(1.0F, (float) healthAnimation.getValue()));
            SkiaRender.roundRect(canvas, textX, barY, barWidth, barHeight, barHeight / 2,
                    SkiaRender.alpha(0x55FFFFFF, alpha));
            if (animated > 0.0F) {
                if (terrain) SkiaRender.rect(canvas, textX, barY, barWidth * animated, barHeight, SkiaRender.alpha(accent, alpha));
                else SkiaRender.horizontalGradient(canvas, textX, barY, barWidth * animated, 2.0F, 1.0F,
                            SkiaRender.alpha(accent, alpha), SkiaRender.alpha(PanelRenderer.accent(5), alpha));
            }
            if (showAbsorption.getValue() && entity.getAbsorptionAmount() > 0.0F) {
                float absorption = Math.min(1.0F, entity.getAbsorptionAmount()
                        / Math.max(1.0F, entity.getMaxHealth()));
                SkiaRender.roundRect(canvas, textRight - barWidth * absorption, barY + 3.0F,
                        barWidth * absorption, 1.0F, 0.5F, SkiaRender.alpha(0xFFFFC94D, alpha));
            }
        }

        if (equipment) drawEquipmentSlots(entity, canvas, equipmentX, avatarY + (avatar - slotSize) / 2F, slotSize, alpha);
        canvas.restore();
    }

    private void renderMinimal(Canvas canvas, LivingEntity entity, float alpha) {
        width = 164.0F;
        height = 42.0F;
        int accent = 0xFFCCAD74;
        float x = renderX;
        float y = renderY;
        PanelRenderer.panel(canvas, x, y, width, height, 6.0F, alpha, accent, true);
        SkiaRender.roundRect(canvas, x + 7.0F, y + 8.0F, 1.5F, 25.0F, 0.75F,
                SkiaRender.alpha(accent, alpha));

        SkiaRender.roundRect(canvas, x + 13.0F, y + 8.0F, 25.0F, 25.0F, 4.0F,
                SkiaRender.alpha(0xFF18191F, alpha));
        drawHead(canvas, entity, x + 14.0F, y + 9.0F, 23, alpha);

        float textX = x + 45.0F;
        float textRight = x + width - 10.0F;
        SkiaFont nameFont = Fonts.semibold(9.0F);
        SkiaFont detailFont = Fonts.number(7.0F);
        String name = entity.getName().getString();
        nameFont.drawStringCenteredY(canvas, trim(nameFont, name, textRight - textX),
                textX, y + 14.0F, SkiaRender.alpha(0xFFF4F2EE, alpha), false);

        float health = Math.max(0.0F, entity.getHealth());
        String detail = String.format(java.util.Locale.ROOT, "%.0f HP  /  %.1fm", health,
                mc.player.distanceTo(entity));
        detailFont.drawStringCenteredY(canvas, trim(detailFont, detail, textRight - textX),
                textX, y + 25.0F, SkiaRender.alpha(0xFFB9B6AE, alpha), false);

        float ratio = Math.max(0.0F, Math.min(1.0F, health / Math.max(1.0F, entity.getMaxHealth())));
        healthAnimation.run(ratio);
        float animated = Math.max(0.0F, Math.min(1.0F, (float) healthAnimation.getValue()));
        float barWidth = textRight - textX;
        SkiaRender.roundRect(canvas, textX, y + 33.0F, barWidth, 2.0F, 1.0F,
                SkiaRender.alpha(0xFF797B80, 0.45F * alpha));
        if (animated > 0.0F) {
            SkiaRender.roundRect(canvas, textX, y + 33.0F, barWidth * animated, 2.0F, 1.0F,
                    SkiaRender.alpha(accent, alpha));
        }
    }

    private void renderColdMist(Canvas canvas, LivingEntity entity, float alpha) {
        width = 111F;
        height = 25F;
        float x = Math.min(renderX, mc.getWindow().getGuiScaledWidth() - width - 2F);
        float y = Math.min(renderY, mc.getWindow().getGuiScaledHeight() - height - 2F);
        renderX = x;
        renderY = y;
        float health = Math.max(0F, entity.getHealth());
        healthAnimation.run(Math.clamp(health / Math.max(1F, entity.getMaxHealth()), 0, 1));
        float fraction = Math.clamp((float) healthAnimation.getValue(), 0F, 1F);
        ColdMist.panel(canvas, x, y, width, height, alpha, fraction);
        SkiaRender.roundRect(canvas, x + 5, y + 4, 17, 17, 3, SkiaRender.alpha(0x8C263647, alpha));
        drawHead(canvas, entity, x + 5, y + 4, 17, alpha);

        SkiaFont nameFont = Fonts.semibold(8F);
        String details = String.format(java.util.Locale.ROOT, "%.1f HP  \u00B7  %.1f m", health, mc.player.distanceTo(entity));
        nameFont.drawStringCenteredY(canvas, trim(nameFont, entity.getName().getString(), width - 36F),
                x + 27, y + 8, SkiaRender.alpha(ColdMist.TEXT, alpha), false);
        Fonts.regular(6.5F).drawStringCenteredY(canvas, details, x + 27, y + 17,
                SkiaRender.alpha(ColdMist.SECONDARY, alpha), false);
    }

    private void drawHead(Canvas canvas, LivingEntity entity, float x, float y, int size, float alpha) {
        PlayerSkin skin = null;
        if (entity instanceof AbstractClientPlayer clientPlayer) {
            skin = clientPlayer.getSkin();
        } else if (entity instanceof Player) {
            PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(entity.getUUID());
            skin = info == null ? DefaultPlayerSkin.get(entity.getUUID()) : info.getSkin();
        }

        if (skin != null) {
            int guiWidth = mc.getWindow().getGuiScaledWidth();
            int guiHeight = mc.getWindow().getGuiScaledHeight();
            GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(mc,
                    ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(), guiWidth, guiHeight);
            int tint = (Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F) << 24) | 0xFFFFFF;
            PlayerFaceExtractor.extractRenderState(graphics, skin, Math.round(x), Math.round(y), size, tint);
            return;
        }

        String name = entity.getName().getString();
        String initial = name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1))
                .toUpperCase(java.util.Locale.ROOT);
        SkiaFont font = Fonts.bold(size * 0.55F);
        font.drawStringCenteredY(canvas, initial, x + (size - font.getStringWidth(initial)) / 2.0F,
                y + size / 2.0F, SkiaRender.alpha(0xFFF0F0F2, alpha), false);
    }

    private void drawEquipmentSlots(LivingEntity entity, Canvas canvas, float x, float y, int size, float alpha) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        int guiWidth = mc.getWindow().getGuiScaledWidth();
        int guiHeight = mc.getWindow().getGuiScaledHeight();
        GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(mc,
                ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(), guiWidth, guiHeight);

        for (int i = 0; i < slots.length; i++) {
            float slotX = x + i * (size + 2F);
            float radius = size == 16 ? 3F : 2F;
            SkiaRender.roundRect(canvas, slotX, y, size, size, radius,
                    SkiaRender.alpha(0xFF08090C, 0.25F * alpha));
            SkiaRender.roundRectOutline(canvas, slotX, y, size, size, radius, 0.5F,
                    SkiaRender.alpha(0xFFFFFFFF, 0.10F * alpha));
            ItemStack item = entity.getItemBySlot(slots[i]);
            if (!item.isEmpty()) {
                int itemX = Math.round(slotX);
                int itemY = Math.round(y);
                if (size == 16) {
                    graphics.item(item, itemX, itemY);
                    graphics.itemDecorations(mc.font, item, itemX, itemY);
                } else {
                    graphics.pose().pushMatrix();
                    try {
                        graphics.pose().translate(itemX, itemY).scale(size / 16F);
                        graphics.item(item, 0, 0);
                        graphics.itemDecorations(mc.font, item, 0, 0);
                    } finally {
                        graphics.pose().popMatrix();
                    }
                }
            }
        }
    }

    private static String trim(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String result = text;
        while (result.length() > 1 && font.getStringWidth(result + "...") > maxWidth) {
            result = result.substring(0, result.offsetByCodePoints(result.length(), -1));
        }
        return result + "...";
    }
}
