package cn.leader.module.impl.visual;

import cn.injection.accessor.GuiAccessor;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import org.jetbrains.skija.Canvas;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PotionHUD extends Drag {
    private final ModeValue style = new ModeValue("Style", "Classic", () -> !TerrainTheme.active(), "Classic", "Cold Mist");
    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    private final BoolValue showDuration = new BoolValue("Duration", true);
    private final BoolValue progressBar = new BoolValue("Progress Bar", false);
    private final BoolValue background = new BoolValue("Background", true);
    private final BoolValue sortByDuration = new BoolValue("Sort By Duration", true);
    private final BoolValue showHeader = new BoolValue("Header", false);
    private final Map<Holder<MobEffect>, Integer> maxDurations = new HashMap<>();

    public PotionHUD() {
        super("PotionHUD");
        setDescription("Active status effects");
        percentX = 0.01F;
        percentY = 0.3F;
    }

    @Override
    public void render(Canvas canvas) {
        if (mc.player == null) {
            maxDurations.clear();
            width = 0;
            height = 0;
            return;
        }

        List<MobEffectInstance> effects = new ArrayList<>(mc.player.getActiveEffects());
        boolean terrain = TerrainTheme.active();
        boolean coldMist = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        maxDurations.keySet().removeIf(effect -> effects.stream().noneMatch(e -> e.getEffect().equals(effect)));
        if (effects.isEmpty()) {
            if (mc.gui.screen() instanceof ChatScreen) {
                width = terrain ? 88 : 104;
                height = terrain ? 15 : 18;
                if (coldMist) ColdMist.panel(canvas, renderX, renderY, width, height, 0.9F);
                else drawBackground(canvas, terrain);
                Fonts.regular(8.0F).drawStringCenteredY(canvas, "No effects", renderX + 7.0F,
                        renderY + height / 2.0F, terrain ? TerrainTheme.MUTED : 0xFFAAAAB3, terrain);
                return;
            }
            width = 0;
            height = 0;
            return;
        }

        if (sortByDuration.getValue()) {
            effects.sort(Comparator.comparingInt((MobEffectInstance effect) ->
                    effect.isInfiniteDuration() ? Integer.MAX_VALUE : effect.getDuration())
                    .reversed().thenComparing(MobEffectInstance::getDescriptionId));
        }

        if (coldMist) {
            renderColdMist(canvas, effects);
            return;
        }

        SkiaFont nameFont = Fonts.regular(terrain ? 7.5F : 8F);
        SkiaFont timeFont = terrain ? TerrainTheme.mono(7F) : Fonts.number(7.5F);
        float padding = terrain ? 4.0F : 6.0F;
        float headerHeight = showHeader.getValue() ? (terrain ? 11F : 15F) : 0;
        float rowHeight = terrain ? 15F : 20F;
        if (progressBar.getValue()) rowHeight += terrain ? 3F : 4F;
        int iconSize = terrain ? 12 : 16;
        float iconInset = terrain ? 17F : 22F;
        float nameWidth = 0.0F;
        float timeWidth = 0.0F;
        for (MobEffectInstance effect : effects) {
            nameWidth = Math.max(nameWidth, nameFont.getStringWidth(name(effect)));
            if (showDuration.getValue()) timeWidth = Math.max(timeWidth, timeFont.getStringWidth(duration(effect)));
        }

        width = Math.max(terrain ? 110F : 138F, padding * 2.0F + iconInset + nameWidth + timeWidth + 10.0F);
        height = padding * 2.0F + headerHeight + rowHeight * effects.size();
        drawBackground(canvas, terrain);

        // Text/background use Skia; vanilla effect icons are queued into the GUI
        // render state and drawn after the Skia HUD, like the TargetHUD skin.
        GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(mc,
                ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(),
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());

        if (showHeader.getValue()) {
            Fonts.medium(7.0F).drawStringCenteredY(canvas, "EFFECTS", renderX + padding,
                    renderY + padding + headerHeight / 2.0F, terrain ? TerrainTheme.ACCENT : PanelRenderer.accent(0), terrain);
            SkiaRender.line(canvas, renderX + padding + 35.0F, renderY + padding + headerHeight - 1.0F,
                    renderX + width - padding, renderY + padding + headerHeight - 1.0F,
                    0.6F, terrain ? TerrainTheme.RULE : 0x28FFFFFF);
        }

        float y = renderY + padding + headerHeight;
        for (int index = 0; index < effects.size(); index++) {
            MobEffectInstance effect = effects.get(index);
            int color = effect.getEffect().value().getColor() | 0xFF000000;
            float centerY = y + rowHeight / 2.0F;

            String effectName = name(effect);
            Identifier effectId = BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value());
            if (effectId != null) {
                Identifier texture = Identifier.fromNamespaceAndPath(effectId.getNamespace(),
                        "textures/mob_effect/" + effectId.getPath() + ".png");
                graphics.blit(RenderPipelines.GUI_TEXTURED, texture,
                        Math.round(renderX + padding), Math.round(centerY - iconSize / 2F),
                        0.0F, 0.0F, iconSize, iconSize, 18, 18, 18, 18, 0xFFFFFFFF);
            }
            float nameX = renderX + padding + iconInset;
            float timeSpace = showDuration.getValue() ? timeWidth + 5.0F : 0.0F;
            nameFont.drawStringCenteredY(canvas, trim(nameFont, effectName,
                            Math.max(20.0F, width - padding - (nameX - renderX) - timeSpace)),
                    nameX, centerY, effect.isInfiniteDuration() ? 0xFFFFD27A : terrain ? TerrainTheme.TEXT : 0xFFE4E4E8, terrain);

            if (showDuration.getValue()) {
                String time = duration(effect);
                int timeColor = effect.isInfiniteDuration() ? 0xFFFFD27A
                        : effect.getDuration() <= 100 ? 0xFFFF9999 : terrain ? TerrainTheme.MUTED : 0xFFA9A9B2;
                timeFont.drawStringCenteredY(canvas, time,
                        renderX + width - padding - timeFont.getStringWidth(time), centerY, timeColor, terrain);
            }

            if (progressBar.getValue()) {
                float ratio = durationFraction(effect);
                float barX = nameX;
                float barWidth = width - padding * 2.0F - iconInset;
                SkiaRender.roundRect(canvas, barX, y + rowHeight - 3.0F, barWidth, 1.0F, 0.5F, 0x35FFFFFF);
                if (ratio > 0.0F) {
                    SkiaRender.roundRect(canvas, barX, y + rowHeight - 3.0F,
                            barWidth * ratio, 1.0F, 0.5F, SkiaRender.alpha(color, 0.9F));
                }
            }
            y += rowHeight;
        }
    }

    private void renderColdMist(Canvas canvas, List<MobEffectInstance> effects) {
        GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(mc,
                ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(),
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        SkiaFont nameFont = Fonts.medium(7.5F);
        SkiaFont timeFont = Fonts.number(6.5F);
        float y = renderY;
        width = 0;
        for (MobEffectInstance effect : effects) {
            if (y + 15F > mc.getWindow().getGuiScaledHeight()) break;
            String label = trim(nameFont, name(effect), 100F);
            String remaining = showDuration.getValue() ? duration(effect) : "";
            float timeWidth = remaining.isEmpty() ? 0F : timeFont.getStringWidth(remaining) + 5F;
            float rowWidth = 23F + nameFont.getStringWidth(label) + timeWidth;
            if (background.getValue()) {
                float remainingFraction = progressBar.getValue() ? durationFraction(effect) : 0F;
                ColdMist.panel(canvas, renderX, y, rowWidth, 15F, 0.85F, remainingFraction);
            }
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Hud.getMobEffectSprite(effect.getEffect()),
                    Math.round(renderX + 4F), Math.round(y + 2F), 11, 11);
            nameFont.drawStringCenteredY(canvas, label, renderX + 18F, y + 7.5F, ColdMist.TEXT, false);
            if (!remaining.isEmpty()) {
                timeFont.drawStringCenteredY(canvas, remaining, renderX + rowWidth - timeWidth, y + 7.5F,
                        ColdMist.SECONDARY, false);
            }
            width = Math.max(width, rowWidth);
            y += 17F;
        }
        height = y == renderY ? 0 : y - renderY - 2F;
    }

    private float durationFraction(MobEffectInstance effect) {
        if (effect.isInfiniteDuration()) return 1F;
        int current = Math.max(0, effect.getDuration());
        int max = maxDurations.merge(effect.getEffect(), Math.max(1, current), Math::max);
        return current / (float) max;
    }

    private void drawBackground(Canvas canvas, boolean terrain) {
        if (!background.getValue()) return;
        if (terrain) {
            PanelRenderer.terrainPanel(canvas, renderX, renderY, width, height, 1F);
            return;
        }
        int accent = PanelRenderer.accent(0);
        PanelRenderer.panel(canvas, renderX, renderY, width, height,
                Math.min(5.0F, PanelRenderer.radius()), 1.0F, accent, true);
        SkiaRender.horizontalGradient(canvas, renderX, renderY, width, 1.5F, 0,
                SkiaRender.alpha(accent, 0.9F), SkiaRender.alpha(PanelRenderer.accent(5), 0.9F));
    }

    private static String trim(SkiaFont font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String result = text;
        while (result.length() > 1 && font.getStringWidth(result + "...") > maxWidth) {
            result = result.substring(0, result.offsetByCodePoints(result.length(), -1));
        }
        return result + "...";
    }

    private String name(MobEffectInstance effect) {
        String name = Component.translatable(effect.getDescriptionId()).getString();
        int amplifier = effect.getAmplifier();
        return amplifier > 0 ? name + " " + roman(amplifier + 1) : name;
    }

    private String duration(MobEffectInstance effect) {
        if (effect.isInfiniteDuration()) return "INF";
        int totalSeconds = effect.getDuration() / 20;
        return String.format("%d:%02d", totalSeconds / 60, totalSeconds % 60);
    }

    private String roman(int value) {
        return value < ROMAN.length ? ROMAN[value] : String.valueOf(value);
    }
}
