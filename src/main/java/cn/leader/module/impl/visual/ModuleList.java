package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.RaindropListStyle;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.RRect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ModuleList extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);
    private final BoolValue important = new BoolValue("Important", false);
    private final BoolValue suffix = new BoolValue("Suffix", true);
    private final BoolValue lowercase = new BoolValue("Lowercase", false);
    private final BoolValue background = new BoolValue("Background", true);
    private final BoolValue lockPosition = new BoolValue("Lock Position", false);
    private final ModeValue raindropColors = new ModeValue("Raindrop Colors", "Raindrop", RaindropTheme::active,
            "Raindrop", "HUD Theme");
    private final ModeValue bar = new ModeValue("Bar", "Side", () -> !RaindropTheme.active(), "None", "Side", "Glow");
    private final NumberValue fontSize = new NumberValue("Font Size", 9, 7, 12, 0.5F);

    public ModuleList() {
        super("ModuleList");
        setDescription("Module list");
        percentX = 0.998F;
        percentY = 0.01F;
        setEnabled(true);
    }

    @Override
    public boolean isRightAnchored() {
        return percentX > 0.5F;
    }

    @Override
    public boolean positionLocked() {
        return lockPosition.getValue();
    }

    @Override
    public void updatePos() {
        var window = mc.getWindow();
        renderX = percentX * window.getGuiScaledWidth();
        renderY = percentY * window.getGuiScaledHeight();
    }

    @Override
    protected void moveHorizontal(float delta, float widthFraction) {
        float left = percentX - (isRightAnchored() ? widthFraction : 0F) + delta;
        percentX = left + widthFraction * 0.5F > 0.5F ? left + widthFraction : left;
    }

    private String nameOf(Module module) {
        String name = module.getName();
        return lowercase.getValue() ? name.toLowerCase(java.util.Locale.ROOT) : name;
    }

    private String suffixOf(Module module) {
        if (!suffix.getValue() || module.getSuffix().isEmpty()) return "";
        String text = module.getSuffix();
        return lowercase.getValue() ? text.toLowerCase(java.util.Locale.ROOT) : text;
    }

    @Override
    public void render(Canvas canvas) {
        boolean terrain = TerrainTheme.active();
        boolean raindrop = RaindropTheme.active();
        boolean violet = !terrain && !raindrop && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
        boolean monolith = !terrain && !raindrop && !violet && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        SkiaFont nameFont = raindrop ? Fonts.bold(fontSize.getValue() * 0.885F)
                : violet ? VioletTheme.font(fontSize.getValue() + 1.5F)
                : monolith ? MonolithTheme.medium(fontSize.getValue() - 0.5F)
                : Fonts.medium(fontSize.getValue());
        SkiaFont suffixFont = raindrop ? Fonts.semibold(fontSize.getValue() * 0.84F)
                : violet ? VioletTheme.font(fontSize.getValue())
                : monolith ? MonolithTheme.mono(Math.max(6.5F, fontSize.getValue() - 1.5F))
                : terrain ? TerrainTheme.mono(fontSize.getValue() - 0.5F) : Fonts.regular(fontSize.getValue());
        boolean shadow = terrain || (!monolith && Fonts.shadow());
        HUD hud = instance.getModuleManager().getModule(HUD.class);
        float rowSpacing = hud == null ? 1.5F : hud.rowSpacing.getValue();

        final List<Module> modules = Client.instance.getModuleManager().getModuleMap().values().stream()
                .filter(m -> !m.isHidden() && !(m instanceof HUD) && (m.isEnabled() || m.getAnimation().getValue() > 0.02))
                .filter(m -> !important.getValue() || (m.getCategory() != Category.Client && m.getCategory() != Category.Visual))
                .sorted(Comparator.comparingDouble((Module m) -> widthOf(m, nameFont, suffixFont)).reversed().thenComparing(Module::getName))
                .toList();

        if (raindrop) {
            renderRaindrop(canvas, modules, nameFont, suffixFont, hud);
            return;
        }
        if (violet) {
            renderViolet(canvas, modules, nameFont, suffixFont);
            return;
        }
        if (monolith) {
            renderMonolith(canvas, modules, nameFont, suffixFont, rowSpacing);
            return;
        }

        boolean coldMist = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        float rowHeight = nameFont.getFontHeight() + (coldMist ? 1.5F : terrain ? 2F : 5F);
        float gap = coldMist ? 0 : terrain ? rowSpacing * 0.6F : rowSpacing;
        float radius = Math.min(PanelRenderer.radius(), rowHeight / 2.0F);
        float inset = terrain ? 12F : 10F;
        boolean right = isRightAnchored();
        float textInset = coldMist ? 5F : (!terrain && !bar.is("None") && !right ? 8F : 6F);

        float maxWidth = 0;
        for (Module module : modules) {
            maxWidth = Math.max(maxWidth, widthOf(module, nameFont, suffixFont) + inset);
        }
        this.width = maxWidth;

        boolean compactLayout = gap <= 0.01F;

        float offsetY = renderY;
        float contentBottom = renderY;
        int index = 0;

        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1 : 0);
            float progress = (float) module.getAnimation().getValue();
            if (progress <= 0.02F) continue;

            String name = nameOf(module);
            String extra = suffixOf(module);
            float textWidth = widthOf(module, nameFont, suffixFont);
            float boxWidth = textWidth + inset;
            float slide = (1 - progress) * (boxWidth + 12);
            float x = right ? renderX - boxWidth + slide : renderX - slide;
            float y = offsetY;
            if ((coldMist || terrain) && y + rowHeight > screenHeight() - 8) break;
            contentBottom = Math.max(contentBottom, y + rowHeight);
            int color = coldMist ? ColdMist.TEXT : terrain ? TerrainTheme.TEXT : PanelRenderer.accent(index * 2);

            if (background.getValue() && terrain) {
                PanelRenderer.terrainPanel(canvas, x, y, boxWidth, rowHeight, progress);
            } else if (background.getValue() && coldMist) {
                SkiaRender.horizontalGradient(canvas, x, y, boxWidth, rowHeight, 0,
                        SkiaRender.alpha(0x26162234, progress), SkiaRender.alpha(0x75263143, progress));
            } else if (background.getValue()) {
                PanelRenderer.panel(canvas, x, y, boxWidth, rowHeight, radius,
                        progress, color, !compactLayout);
            } else if (!compactLayout && !terrain) {
                SkiaRender.roundRect(canvas, x, y, boxWidth, rowHeight, radius,
                        SkiaRender.alpha(0xFF101014, 0.22F * progress));
            }

            if (!coldMist && !bar.is("None")) {
                float barX = right ? x + boxWidth - (terrain ? 1.7F : 2.5F) : x + 0.5F;
                int marker = terrain ? TerrainTheme.ACCENT : color;
                SkiaRender.roundRect(canvas, barX, y + 3.0F, terrain ? 0.8F : 2.0F, rowHeight - 6.0F,
                        terrain ? 0 : 1.0F, SkiaRender.alpha(marker, progress));
                if (bar.is("Glow")) {
                    SkiaRender.blurredRoundRect(canvas, barX - 1, y + 3.0F, 4.0F, rowHeight - 6.0F, 2.0F, 5.0F,
                            SkiaRender.alpha(marker, progress * 0.7F));
                }
            }

            float textX = x + textInset;
            float centerY = y + rowHeight / 2.0F;
            nameFont.drawStringCenteredY(canvas, name, textX, centerY, SkiaRender.alpha(color, progress), shadow);
            if (!extra.isEmpty()) {
                suffixFont.drawStringCenteredY(canvas, extra, textX + nameFont.getStringWidth(name) + 3.0F, centerY,
                        SkiaRender.alpha(coldMist ? ColdMist.SECONDARY : terrain ? TerrainTheme.MUTED : 0xFFA8A8B3, progress), shadow);
            }

            offsetY += (rowHeight + gap) * progress;
            index++;
        }

        this.height = Math.max(0.0F, contentBottom - renderY);
    }

    private void renderRaindrop(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont, HUD hud) {
        width = height = 0F;
        if (modules.isEmpty()) return;
        boolean right = isRightAnchored();
        float rowHeight = fontSize.getValue() * 1.19F;
        float margin = 4F;
        float padding = RaindropListStyle.PADDING;
        float textGap = RaindropListStyle.TEXT_GAP;
        float available = screenWidth() - 2F * margin;
        if (available <= padding * 2F) return;

        var skia = Client.instance.getSkiaManager();
        var effects = skia.raindropHudEffects();
        var backdrop = skia.hasFrostedCards() ? skia.backdrop() : null;
        float drawWidth = 0F;
        for (Module module : modules) {
            String suffix = suffixOf(module);
            float textWidth = nameFont.getStringWidth(nameOf(module))
                    + (suffix.isEmpty() ? 0F : textGap + suffixFont.getStringWidth(suffix));
            drawWidth = Math.max(drawWidth, textWidth + padding * 2F);
        }
        width = Math.min(available, drawWidth);
        renderX = right ? Math.clamp(renderX, margin + width, screenWidth() - margin)
                : Math.clamp(renderX, margin, screenWidth() - margin - width);
        renderY = Math.clamp(renderY, margin, Math.max(margin, screenHeight() - rowHeight - margin));

        List<RaindropListStyle.Row> rows = new ArrayList<>(modules.size());
        float y = renderY;
        float phase = RaindropListStyle.phase(System.nanoTime());
        boolean custom = raindropColors.is("HUD Theme");
        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1F : 0F);
            float fade = Math.clamp((float) module.getAnimation().getValue(), 0F, 1F);
            if (fade <= 0.04F) continue;
            float rowH = rowHeight * fade;
            if (y + rowH > screenHeight() - margin) break;
            float maxText = width - 2F * padding;
            String name = fit(nameFont, nameOf(module), maxText);
            float nameWidth = nameFont.getStringWidth(name);
            String suffix = fit(suffixFont, suffixOf(module), maxText - nameWidth - textGap);
            float suffixWidth = suffix.isEmpty() ? 0F : textGap + suffixFont.getStringWidth(suffix);
            float rowW = nameWidth + suffixWidth + padding * 2F;
            float slide = (1F - fade) * 7F;
            float x = right ? renderX - rowW + slide : renderX - slide;
            int customColor = custom ? hud.getColor(rows.size() * 2) : 0;
            rows.add(new RaindropListStyle.Row(name, suffix, nameWidth, x, y, rowW, rowH, fade, customColor));
            y += rowH;
        }
        height = y - renderY;
        if (rows.isEmpty()) {
            width = 0F;
            return;
        }
        RaindropListStyle.draw(canvas, rows, nameFont, suffixFont, rowHeight, phase, right, custom,
                background.getValue() ? hud.backgroundAlpha.getValue() : 0F, effects, backdrop);
    }

    private static String fit(SkiaFont font, String text, float maxWidth) {
        return maxWidth <= 0F ? "" : VioletTheme.fit(font, text, maxWidth);
    }

    private void renderMonolith(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont, float rowSpacing) {
        float rowHeight = nameFont.getFontHeight() + 4.5F;
        float gap = Math.max(1.5F, rowSpacing * 0.65F);
        float inset = 13F;
        boolean right = isRightAnchored();

        float maxWidth = 0F;
        for (Module module : modules) {
            maxWidth = Math.max(maxWidth, widthOf(module, nameFont, suffixFont) + inset);
        }
        this.width = maxWidth;

        float offsetY = renderY;
        float contentBottom = renderY;
        float screenBottom = mc.getWindow().getGuiScaledHeight() - 8F;

        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1 : 0);
            float progress = (float) module.getAnimation().getValue();
            if (progress <= 0.02F) continue;
            if (offsetY + rowHeight > screenBottom) break;

            String name = nameOf(module);
            String extra = suffixOf(module);
            float nameW = nameFont.getStringWidth(name);
            float boxWidth = widthOf(module, nameFont, suffixFont) + inset;
            float slide = (1F - progress) * (boxWidth + 10F);
            float x = right ? renderX - boxWidth + slide : renderX - slide;
            float y = offsetY;
            contentBottom = Math.max(contentBottom, y + rowHeight);

            if (background.getValue()) {
                SkiaRender.roundRect(canvas, x, y, boxWidth, rowHeight, MonolithTheme.CONTROL_RADIUS,
                        SkiaRender.alpha(MonolithTheme.SURFACE, progress));
                SkiaRender.roundRectOutline(canvas, x + 0.3F, y + 0.3F, boxWidth - 0.6F, rowHeight - 0.6F,
                        MonolithTheme.CONTROL_RADIUS, 0.65F, SkiaRender.alpha(MonolithTheme.BORDER, progress));
            }

            if (!bar.is("None")) {
                float barX = right ? x + boxWidth - 2.0F : x + 0.5F;
                SkiaRender.verticalGradient(canvas, barX, y + 2.5F, 1.5F, rowHeight - 5.0F, 0.75F,
                        SkiaRender.alpha(MonolithTheme.ACCENT, progress), SkiaRender.alpha(MonolithTheme.LILAC, progress));
            }

            float textX = right ? x + 5.5F : x + 7.5F;
            float centerY = y + rowHeight / 2.0F;
            nameFont.drawStringCenteredY(canvas, name, textX, centerY,
                    SkiaRender.alpha(MonolithTheme.TEXT, progress), false);
            if (!extra.isEmpty()) {
                float sepX = textX + nameW + 3.0F;
                SkiaRender.rect(canvas, sepX, centerY - 2.5F, 0.6F, 5.0F,
                        SkiaRender.alpha(MonolithTheme.BORDER_STRONG, progress));
                suffixFont.drawStringCenteredY(canvas, extra, sepX + 3.0F, centerY,
                        SkiaRender.alpha(MonolithTheme.MUTED, progress), false);
            }

            offsetY += (rowHeight + gap) * progress;
        }

        this.height = Math.max(0.0F, contentBottom - renderY);
    }

    private void renderViolet(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont) {
        width = 0F;
        height = 0F;
        if (modules.isEmpty()) return;

        float rowHeight = Math.max(18F, nameFont.getFontHeight() + 4F);
        float rowPadding = 15F;
        float screenWidth = mc.getWindow().getGuiScaledWidth();
        float screenHeight = mc.getWindow().getGuiScaledHeight();
        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1F : 0F);
            if (module.getAnimation().getValue() <= 0.02F) continue;
            height += rowHeight * (float) module.getAnimation().getValue();
            width = Math.max(width, widthOf(module, nameFont, suffixFont) + rowPadding + 2F);
        }
        width = Math.min(width, screenWidth);
        if (width <= 0F) {
            height = 0F;
            return;
        }

        boolean right = isRightAnchored();
        float left = Math.clamp(getLeft(), 0F, screenWidth - width);
        renderX = right ? left + width : left;
        renderY = Math.clamp(renderY, 0F, Math.max(0F, screenHeight - rowHeight - 4F));
        height = Math.min(height + 4F, screenHeight - renderY);
        if (height < 5F) {
            height = 0F;
            return;
        }
        float y = renderY + 2F;
        float bottom = renderY + height - 2F;
        boolean drawBackground = background.getValue();
        PostProcessing post = getModule(PostProcessing.class);
        if (drawBackground && post != null && (post.shadowActive() || post.glowActive()
                || instance.getSkiaManager().hasFrostedCards())) {
            drawVioletEffects(canvas, modules, nameFont, suffixFont, left, y, bottom, rowHeight, rowPadding, right);
        }
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, left, renderY, width, height, 4.5F);
            for (Module module : modules) {
                float progress = (float) module.getAnimation().getValue();
                if (progress <= 0.02F) continue;
                if (y >= bottom) break;
                float step = rowHeight * progress;
                float naturalWidth = widthOf(module, nameFont, suffixFont) + rowPadding;
                float rowWidth = Math.min(width, naturalWidth);
                float x = right ? left + width - rowWidth : left;
                if (drawBackground) {
                    SkiaRender.roundRect(canvas, x, y, rowWidth, step, right ? 3F : 0F, right ? 0F : 3F,
                            right ? 0F : 3F, right ? 3F : 0F, SkiaRender.alpha(0x7210191D, progress));
                }
                String name = nameOf(module);
                String suffix = suffixOf(module);
                if (rowWidth < naturalWidth) {
                    float textWidth = rowWidth - rowPadding;
                    name = VioletTheme.fit(nameFont, name, textWidth);
                    suffix = VioletTheme.fit(suffixFont, suffix, textWidth - nameFont.getStringWidth(name) - 3F);
                }
                float suffixWidth = suffix.isEmpty() ? 0F : 3F + suffixFont.getStringWidth(suffix);
                float nameWidth = nameFont.getStringWidth(name);
                float textX = right ? x + rowWidth - 8F - nameWidth - suffixWidth : x + 8F;
                float center = y + step / 2F;
                nameFont.drawStringCenteredY(canvas, name, textX, center, SkiaRender.alpha(VioletTheme.TEXT, progress), false);
                if (!suffix.isEmpty()) {
                    suffixFont.drawStringCenteredY(canvas, suffix, textX + nameWidth + 3F, center,
                            SkiaRender.alpha(VioletTheme.MUTED, progress), false);
                }
                y += step;
            }
            if (!bar.is("None")) {
                float marker = right ? left + width - 1.4F : left;
                int accent = VioletTheme.accent(0);
                if (bar.is("Glow")) SkiaRender.blurredRoundRect(canvas, marker - 1F, renderY + 2F, 3F,
                        height - 4F, 1F, 4F, SkiaRender.alpha(accent, 0.55F));
                SkiaRender.rect(canvas, marker, renderY + 2F, 1.4F, height - 4F, accent);
            }
        } finally {
            canvas.restore();
        }
    }

    private void drawVioletEffects(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont,
                                   float left, float y, float bottom, float rowHeight, float rowPadding, boolean right) {
        try (Path shape = new Path()) {
            float alpha = 0F;
            for (Module module : modules) {
                if (y >= bottom) break;
                float progress = (float) module.getAnimation().getValue();
                if (progress <= 0.02F) continue;
                float rowWidth = Math.min(width, widthOf(module, nameFont, suffixFont) + rowPadding);
                float x = right ? left + width - rowWidth : left;
                float step = rowHeight * progress;
                float leadingRadius = right ? 3F : 0F;
                float trailingRadius = right ? 0F : 3F;
                shape.addRRect(RRect.makeXYWH(x, y, rowWidth, Math.min(step, bottom - y),
                        leadingRadius, trailingRadius, trailingRadius, leadingRadius));
                alpha = Math.max(alpha, progress);
                y += step;
            }
            PanelRenderer.drawFrostedEffects(canvas, shape, alpha, VioletTheme.accent(0));
        }
    }

    private float widthOf(Module module, SkiaFont nameFont, SkiaFont suffixFont) {
        String extra = suffixOf(module);
        float width = nameFont.getStringWidth(nameOf(module));
        if (!extra.isEmpty()) width += 6.0F + suffixFont.getStringWidth(extra);
        return width;
    }
}
