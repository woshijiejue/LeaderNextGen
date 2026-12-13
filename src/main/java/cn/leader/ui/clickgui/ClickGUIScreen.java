package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.IMinecraft;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.misc.MouseUtil;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.Rect;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class ClickGUIScreen extends Screen implements IMinecraft {
    private static final float MONOLITH_VIEW_TOP = 54F;
    private static final float MONOLITH_GRID_TOP = 58F;
    private static final float MONOLITH_GAP = 11F;
    private final List<Panel> panels = new ArrayList<>();
    private final TerrainClickGUI terrain;
    private final EasingAnimation openAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 250);
    private float scrollOffset;
    private float contentBottom;
    private boolean searching;
    private String query = "";
    private final float[] columnHeights = new float[Category.values().length];

    public ClickGUIScreen() {
        super(Component.literal("ClickGUI"));
        terrain = new TerrainClickGUI(instance.getModuleManager().getModuleMap().values());
        for (Category category : Category.values()) {
            panels.add(new Panel(category, 136, 62));
        }
    }

    @Override
    protected void init() {
        openAnimation.setValue(0);
        openAnimation.run(1);
    }

    private float mouseX() {
        return (float) mc.mouseHandler.getScaledXPos(mc.getWindow());
    }

    private float mouseY() {
        return (float) mc.mouseHandler.getScaledYPos(mc.getWindow());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    public void renderSkia(Canvas canvas) {
        SkiaFont.drawWithOutlines(canvas, () -> drawScreen(canvas));
    }

    private void drawScreen(Canvas canvas) {
        openAnimation.run(1);
        float progress = (float) openAnimation.getValue();
        if (progress <= 0.01F) return;
        float width = mc.getWindow().getGuiScaledWidth();
        float height = mc.getWindow().getGuiScaledHeight();
        if (TerrainTheme.active()) {
            terrain.render(canvas, terrainLayout(), width, height, mouseX(), mouseY(), progress);
            return;
        }

        boolean violet = VioletTheme.active();
        float scale = violet ? violetScale() : 1F;
        canvas.save();
        try {
            canvas.scale(scale, scale);
            drawPanels(canvas, width / scale, height / scale, mouseX() / scale, mouseY() / scale, progress, violet);
        } finally {
            canvas.restore();
        }
    }

    private void drawPanels(Canvas canvas, float width, float height, float mouseX, float mouseY,
                            float progress, boolean violet) {
        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        boolean dim = post == null || (post.isEnabled() && post.screenDim.getValue());
        boolean monolith = MonolithTheme.active();
        if (violet) {
            if (dim) SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(VioletTheme.BACKGROUND, progress));
        } else if (monolith) {
            if (dim) MonolithTheme.backdrop(canvas, width, height, progress);
        } else if (AuroraTheme.active()) {
            AuroraTheme.drawScene(canvas, width, height, 0F, 0F, AuroraTheme.time());
            if (dim) {
                SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(AuroraTheme.INK, 0.30F * progress));
            }
        } else {
            SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0,
                    SkiaRender.alpha(Atmosphere.active() ? 0xBA4A607B : 0xFF0B0B12, 0.94F * progress),
                    SkiaRender.alpha(Atmosphere.active() ? 0xDB17233A : 0xFF171421, 0.94F * progress));
            if (dim) {
                SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(0x48000000, progress));
            }
        }
        if (!monolith) {
            instance.getSkiaManager().captureBackdrop(post);
        }

        layoutPanels(width, height, violet);
        float offsetY = contentOffset(violet);
        float contentMouseY = mouseY - offsetY;
        float viewTop = monolith ? MONOLITH_VIEW_TOP : 0F;
        float contentMouseX = mouseY < viewTop ? -1F : mouseX;

        canvas.save();
        canvas.clipRect(Rect.makeXYWH(0, viewTop, width, Math.max(0F, height - viewTop)), ClipMode.INTERSECT, true);
        canvas.translate(0, offsetY);
        Panel hoveredPanel = null;
        for (Panel panel : panels) {
            if ((violet || monolith) && !panel.hasRows()) continue;
            panel.render(canvas, mouseX, contentMouseY, progress, viewTop - offsetY, height - offsetY,
                    contentMouseX >= 0F);
            if (panel.isHovered(contentMouseX, contentMouseY)) hoveredPanel = panel;
        }
        canvas.restore();

        if (monolith) drawMonolithScroll(canvas, width, height, progress);
        if (violet) drawVioletTools(canvas, width, height, mouseX, mouseY, progress);
        else if (monolith) drawMonolithToolbar(canvas, width, mouseX, mouseY, progress);
        else if (!Atmosphere.active() && !AuroraTheme.active()) renderPortrait(canvas, width, height, progress);

        String description = hoveredPanel == null ? null : hoveredPanel.hoveredDescription(mouseX, contentMouseY);
        if (description != null && !description.isEmpty() && progress > 0.9F) {
            SkiaFont font = monolith ? MonolithTheme.regular(8F) : Fonts.regular(8);
            description = monolith ? MonolithTheme.fit(font, description, width - 38) : VioletTheme.fit(font, description, width - 14);
            float w = font.getStringWidth(description) + (monolith ? 22F : 12F);
            float h = monolith ? 18F : 13F;
            float x = Math.min(mouseX + 8, width - w - 2);
            float y = Math.min(mouseY + 8, height - h - 2);
            if (monolith) {
                MonolithTheme.panel(canvas, x, y, w, h, 1.0F, false);
                font.drawStringCenteredY(canvas, description, x + 11F, y + h / 2F, MonolithTheme.TEXT, false);
            } else {
                PanelRenderer.panel(canvas, x, y, w, h, 4, 1.0F, 0, false);
                font.drawStringCenteredY(canvas, description, x + 5, y + 6.5F, 0xFFE4E4EA, false);
            }
        }
    }

    private void layoutPanels(float width, float height, boolean violet) {
        if (MonolithTheme.active()) {
            layoutMonolith(width, height);
            return;
        }
        boolean aurora = AuroraTheme.active();
        float portraitSpace = !violet && !aurora && width >= 300F && !Atmosphere.active() ? 154F : 0F;
        float gridLeft = violet ? Math.min(20F, width * 0.04F) : aurora ? 18F : 14F;
        float gridTop = violet ? Math.min(36F, height * 0.075F) : aurora ? 24F : 16F;
        float gridGap = violet ? 8F : 10F;
        float availableWidth = violet ? Math.max(1F, width - gridLeft - 45F) : width - portraitSpace - 24F;
        float panelWidth = violet ? Math.min(Panel.VIOLET_WIDTH, availableWidth) : Panel.WIDTH;
        int gridColumns = Math.clamp((int) ((availableWidth + gridGap) / (panelWidth + gridGap)), 1, columnHeights.length);
        float bodyLimit = violet ? Math.max(36F, height - gridTop - 59F) : Float.POSITIVE_INFINITY;
        Arrays.fill(columnHeights, 0.0F);
        int index = 0;
        for (Panel panel : panels) {
            if (violet && !panel.hasRows()) continue;
            int column = index++ % gridColumns;
            float panelY = gridTop + columnHeights[column];
            float panelX = gridLeft + column * (panelWidth + gridGap);
            panel.setPosition(panelX, panelY, panelWidth);
            panel.setDraggable(false);
            columnHeights[column] += panel.measureFullHeight(bodyLimit) + gridGap;
        }
        contentBottom = 0F;
        for (float columnHeight : columnHeights) contentBottom = Math.max(contentBottom, gridTop + columnHeight - gridGap);
        scrollOffset = Math.clamp(scrollOffset, minScroll(height), 0F);
    }

    private record MonolithLayout(float left, float width, int columns, float panelWidth) {
        static MonolithLayout create(float viewWidth, int maxColumns) {
            float width = Math.max(1F, Math.min(1080F, viewWidth - Math.min(36F, viewWidth * 0.10F)));
            int fit = Math.clamp((int) ((width + MONOLITH_GAP) / (137F + MONOLITH_GAP)), 1, maxColumns);
            int columns = fit >= 6 ? 6 : fit >= 3 ? 3 : fit;
            return new MonolithLayout((viewWidth - width) / 2F, width, columns,
                    (width - (columns - 1) * MONOLITH_GAP) / columns);
        }

        float searchWidth() {
            return Math.min(158F, width * 0.44F);
        }

        float searchX() {
            return left + width - searchWidth();
        }

        boolean overSearch(float x, float y) {
            return MouseUtil.isHovered(x, y, searchX(), 21F, searchWidth(), 21F);
        }
    }

    private void layoutMonolith(float width, float height) {
        MonolithLayout layout = MonolithLayout.create(width, panels.size());
        float viewBody = height - MONOLITH_GRID_TOP - 42F;
        long visiblePanels = panels.stream().filter(Panel::hasRows).count();
        // Keep the next row of categories visible on regular and short windows.
        float roomForNextRow = Math.max(82F, Math.min(234F, height - MONOLITH_GRID_TOP - 140F));
        float bodyLimit = Math.max(24F, visiblePanels <= layout.columns() ? viewBody : Math.min(viewBody, roomForNextRow));
        float rowY = MONOLITH_GRID_TOP;
        float rowHeight = 0F;
        int column = 0;
        contentBottom = rowY;
        for (Panel panel : panels) {
            if (!panel.hasRows()) continue;
            panel.setPosition(layout.left() + column * (layout.panelWidth() + MONOLITH_GAP), rowY, layout.panelWidth());
            panel.setDraggable(false);
            rowHeight = Math.max(rowHeight, panel.measureFullHeight(bodyLimit));
            contentBottom = rowY + rowHeight;
            if (++column == layout.columns()) {
                column = 0;
                rowY += rowHeight + MONOLITH_GAP;
                rowHeight = 0F;
            }
        }
        scrollOffset = Math.clamp(scrollOffset, minScroll(height), 0F);
    }

    private void drawMonolithScroll(Canvas canvas, float width, float height, float alpha) {
        float range = -minScroll(height);
        float track = height - MONOLITH_VIEW_TOP - 14F;
        if (range <= 0F || track < 16F) return;
        float x = (width + MonolithLayout.create(width, panels.size()).width()) * 0.5F + 4F;
        float thumb = Math.max(14F, track * track / (track + range));
        float top = MONOLITH_VIEW_TOP + 4F;
        SkiaRender.roundRect(canvas, x, top, 1.5F, track, 0.75F, SkiaRender.alpha(MonolithTheme.BORDER, alpha));
        SkiaRender.roundRect(canvas, x, top - scrollOffset / range * (track - thumb),
                1.5F, thumb, 0.75F, SkiaRender.alpha(MonolithTheme.SUBTLE, 0.8F * alpha));
    }

    private void drawMonolithToolbar(Canvas canvas, float width, float mouseX, float mouseY, float alpha) {
        MonolithLayout layout = MonolithLayout.create(width, panels.size());
        float x = layout.left();
        MonolithTheme.mark(canvas, x, 23F, 14F, alpha);
        float titleX = x + 20F;
        SkiaFont title = MonolithTheme.semibold(14F);
        String brand = MonolithTheme.fit(title, "Leader NextGen", layout.searchX() - titleX - 8F);
        title.drawStringCenteredY(canvas, brand, titleX, 31F, SkiaRender.alpha(MonolithTheme.TEXT, alpha), false);
        SkiaRender.rect(canvas, x, 49F, layout.width(), 0.6F, SkiaRender.alpha(MonolithTheme.RULE, alpha));

        float searchX = layout.searchX();
        float searchW = layout.searchWidth();
        boolean hover = layout.overSearch(mouseX, mouseY);
        SkiaRender.roundRect(canvas, searchX, 21F, searchW, 21F, 6F,
                SkiaRender.alpha(hover || searching ? MonolithTheme.HOVER : MonolithTheme.SURFACE, alpha));
        if (searchW > 1F) {
            SkiaRender.roundRectOutline(canvas, searchX + 0.35F, 21.35F, searchW - 0.7F, 20.3F, 5.65F, 0.7F,
                    SkiaRender.alpha(searching ? MonolithTheme.ACCENT : MonolithTheme.BORDER, alpha));
        }
        SkiaFont search = MonolithTheme.regular(8.3F);
        if (searchW >= 22F) {
            VioletIcons.search(canvas, searchX + 12F, 31.5F,
                    SkiaRender.alpha(searching ? MonolithTheme.ACCENT : MonolithTheme.MUTED, alpha));
        }
        String label = query.isEmpty() ? "Search modules" : query;
        boolean showShortcut = !searching && searchW >= 122F;
        float labelW = searchW - (showShortcut ? 60F : 32F);
        if (searching && !query.isEmpty() && labelW > 0F) {
            while (!label.isEmpty() && search.getStringWidth(label) > labelW) {
                label = label.substring(label.offsetByCodePoints(0, 1));
            }
        } else {
            label = MonolithTheme.fit(search, label, labelW);
        }
        search.drawStringCenteredY(canvas, label, searchX + 23F, 31.5F,
                SkiaRender.alpha(query.isEmpty() ? MonolithTheme.MUTED : MonolithTheme.TEXT, alpha), false);
        if (searching && searchW >= 32F && (System.currentTimeMillis() / 540L) % 2L == 0L) {
            float caretX = query.isEmpty() ? searchX + 21.5F : searchX + 24F + search.getStringWidth(label);
            SkiaRender.rect(canvas, caretX, 27.8F, 0.7F, 7.4F, SkiaRender.alpha(MonolithTheme.ACCENT, alpha));
        } else if (showShortcut) {
            float keyX = searchX + searchW - 30F;
            SkiaRender.roundRect(canvas, keyX, 26.5F, 24F, 10F, 4F, SkiaRender.alpha(0x267C8CC2, alpha));
            MonolithTheme.medium(6.5F).drawStringCenteredY(canvas, "Ctrl F", keyX + 4F, 31.5F,
                    SkiaRender.alpha(MonolithTheme.SUBTLE, alpha), false);
        }
        if (searching && panels.stream().noneMatch(Panel::hasRows)) {
            search.drawStringCenteredY(canvas, "No modules found", x, MONOLITH_GRID_TOP + 12F,
                    SkiaRender.alpha(MonolithTheme.TEXT, alpha), false);
        }
    }

    private float minScroll(float height) {
        return Math.min(0F, height - contentBottom - 12F);
    }

    private float contentOffset(boolean violet) {
        return scrollOffset + (violet ? 0F : (1F - (float) openAnimation.getValue()) * 20F);
    }

    private static float violetScale() {
        var window = mc.getWindow();
        float maxScale = Math.max(2F, window.getWidth() / 960F);
        return Math.min(1F, maxScale / window.getGuiScale());
    }

    private void drawVioletTools(Canvas canvas, float width, float height, float mouseX, float mouseY, float alpha) {
        float x = width - 26F;
        float searchY = height / 2F - 17F;
        float closeY = height / 2F + 21F;
        boolean overSearch = toolHovered(mouseX, mouseY, x, searchY);
        boolean overClose = toolHovered(mouseX, mouseY, x, closeY);
        if (searching || overSearch) {
            SkiaRender.roundRect(canvas, x - 11F, searchY - 11F, 22F, 22F, 5F,
                    SkiaRender.alpha(VioletTheme.HOVER, alpha));
        }
        if (overClose) {
            SkiaRender.roundRect(canvas, x - 11F, closeY - 11F, 22F, 22F, 5F,
                    SkiaRender.alpha(VioletTheme.HOVER, alpha));
        }
        VioletIcons.search(canvas, x, searchY, SkiaRender.alpha(VioletTheme.TEXT, alpha));
        VioletIcons.close(canvas, x, closeY, SkiaRender.alpha(VioletTheme.TEXT, alpha));
        if (searching) {
            float fieldWidth = searchFieldWidth(x);
            float fieldX = x - fieldWidth - 14F;
            SkiaRender.roundRect(canvas, fieldX, searchY - 10F, fieldWidth, 20F, 4F, VioletTheme.HOVER);
            SkiaRender.roundRectOutline(canvas, fieldX, searchY - 10F, fieldWidth, 20F, 4F, 0.7F, VioletTheme.accent(0));
            SkiaFont font = VioletTheme.font(8.5F);
            String label = query.isEmpty() ? "Search modules" : query;
            font.drawStringCenteredY(canvas, VioletTheme.fit(font, label, fieldWidth - 12F),
                    fieldX + 6F, searchY, query.isEmpty() ? VioletTheme.MUTED : VioletTheme.TEXT, false);
            if (panels.stream().noneMatch(Panel::hasRows)) {
                font.drawStringCenteredY(canvas, "No modules found", 20F, 50F, VioletTheme.MUTED, false);
            }
        }
    }

    private static boolean toolHovered(float mouseX, float mouseY, float x, float y) {
        return MouseUtil.isHovered(mouseX, mouseY, x - 11F, y - 11F, 22F, 22F);
    }

    private static float searchFieldWidth(float toolX) {
        return Math.min(136F, toolX - 22F);
    }

    private void updateQuery(String value) {
        query = value;
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        for (Panel panel : panels) panel.setSearchQuery(normalized);
        scrollOffset = 0F;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!(VioletTheme.active() || MonolithTheme.active()) || !searching) return super.charTyped(event);
        if (event.isAllowedChatCharacter() && query.length() < 80) updateQuery(query + event.codepointAsString());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!(VioletTheme.active() || MonolithTheme.active())) return super.keyPressed(event);
        if (event.key() == GLFW.GLFW_KEY_F && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            searching = true;
            return true;
        }
        if (!searching) return super.keyPressed(event);
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            searching = false;
            updateQuery("");
        } else if (event.key() == GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
            updateQuery(query.substring(0, query.offsetByCodePoints(query.length(), -1)));
        }
        return true;
    }

    private void renderPortrait(Canvas canvas, float width, float height, float alpha) {
        float portraitWidth = 145;
        float portraitHeight = 226;
        float x = Math.max(8.0F, width - portraitWidth - 10.0F);
        float y = Math.max(8.0F, height - portraitHeight - 10.0F);

        DragonTheme.drawPortrait(canvas, x, y, portraitWidth, portraitHeight, alpha);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (TerrainTheme.active()) {
            boolean handled = terrain.mouseClicked(terrainLayout(), (float) event.x(), (float) event.y(),
                    event.button(), this::onClose);
            if (!TerrainTheme.active()) instance.getConfigManager().saveAll();
            return handled || super.mouseClicked(event, doubleClick);
        }
        boolean violet = VioletTheme.active();
        boolean monolith = MonolithTheme.active();
        float scale = violet ? violetScale() : 1F;
        float mouseX = (float) event.x() / scale;
        float screenY = (float) event.y() / scale;
        int button = event.button();
        if (monolith && screenY < MONOLITH_VIEW_TOP) {
            if (button == 0 && MonolithLayout.create(mc.getWindow().getGuiScaledWidth(), panels.size())
                    .overSearch(mouseX, screenY)) {
                searching = true;
            }
            return true;
        }
        if (violet) {
            float x = mc.getWindow().getGuiScaledWidth() / scale - 26F;
            float center = mc.getWindow().getGuiScaledHeight() / scale / 2F;
            float searchY = center - 17F;
            if (toolHovered(mouseX, screenY, x, center + 21F)) {
                if (button == 0) onClose();
                return true;
            }
            if (toolHovered(mouseX, screenY, x, searchY)) {
                if (button == 0) {
                    searching = !searching;
                    if (!searching) updateQuery("");
                }
                return true;
            }
            float fieldWidth = searchFieldWidth(x);
            if (searching && MouseUtil.isHovered(mouseX, screenY, x - fieldWidth - 14F,
                    searchY - 10F, fieldWidth, 20F)) {
                return true;
            }
        }
        float mouseY = screenY - contentOffset(violet);
        boolean handled = false;
        for (int i = panels.size() - 1; i >= 0; i--) {
            if ((violet || monolith) && !panels.get(i).hasRows()) continue;
            if (panels.get(i).mouseClicked(mouseX, mouseY, button)) {
                handled = true;
                break;
            }
        }

        if (violet != VioletTheme.active() || monolith != MonolithTheme.active()) {
            searching = false;
            updateQuery("");
            instance.getConfigManager().saveAll();
        } else if (TerrainTheme.active()) {
            instance.getConfigManager().saveAll();
        }
        return handled || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean violet = VioletTheme.active();
        float scale = violet ? violetScale() : 1F;
        float mouseX = (float) event.x() / scale;
        float mouseY = (float) event.y() / scale - contentOffset(violet);
        int button = event.button();
        var layout = terrainLayout();
        terrain.mouseReleased(layout.mouseX(mouseX), layout.mouseY((float) event.y()), button);
        for (Panel panel : panels) {
            panel.mouseReleased(mouseX, mouseY, button);
        }

        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (TerrainTheme.active()) return terrain.mouseScrolled(terrainLayout(), mouseX, mouseY, scrollY);
        float viewHeight = mc.getWindow().getGuiScaledHeight();
        boolean violet = VioletTheme.active();
        boolean monolith = MonolithTheme.active();
        if (monolith && mouseY < MONOLITH_VIEW_TOP) return true;
        if (violet || monolith) {
            float scale = violet ? violetScale() : 1F;
            float localX = (float) mouseX / scale;
            float localY = (float) mouseY / scale - contentOffset(violet);
            viewHeight /= scale;
            for (Panel panel : panels) {
                if (panel.hasRows() && panel.scrollBody(localX, localY, (float) scrollY, monolith)) return true;
            }
        }
        scrollOffset = Math.clamp(scrollOffset + (float) scrollY * 28F, minScroll(viewHeight), 0F);
        return true;
    }

    private TerrainClickGUI.Layout terrainLayout() {
        return TerrainClickGUI.Layout.create(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    @Override
    public void removed() {
        terrain.mouseReleased(0, 0, 0);
        for (Panel panel : panels) panel.mouseReleased(0, 0, 0);
        searching = false;
        if (!query.isEmpty()) updateQuery("");
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
