package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.IMinecraft;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.Rect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ClickGUIScreen extends Screen implements IMinecraft {
    private final List<Panel> panels = new ArrayList<>();
    private final TerrainClickGUI terrain;
    private final EasingAnimation openAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 250);
    private float scrollOffset;
    private float contentHeight;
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
        openAnimation.run(1);
        float progress = (float) openAnimation.getValue();
        float width = mc.getWindow().getGuiScaledWidth();
        float height = mc.getWindow().getGuiScaledHeight();
        if (TerrainTheme.active()) {
            terrain.render(canvas, terrainLayout(), width, height, mouseX(), mouseY(), progress);
            return;
        }

        SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0,
                SkiaRender.alpha(Atmosphere.active() ? 0xBA4A607B : 0xFF0B0B12, 0.94F * progress),
                SkiaRender.alpha(Atmosphere.active() ? 0xDB17233A : 0xFF171421, 0.94F * progress));

        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        if (post == null || (post.isEnabled() && post.screenDim.getValue())) {
            SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(0x48000000, progress));
        }

        float mouseX = mouseX();
        float mouseY = mouseY();
        float offsetY = scrollOffset + (1 - progress) * 20;
        float contentMouseY = mouseY - offsetY;

        layoutPanels(width, height);
        canvas.save();
        canvas.clipRect(Rect.makeXYWH(0, 0, width, height), ClipMode.INTERSECT, true);
        canvas.translate(0, offsetY);
        Panel hoveredPanel = null;
        for (Panel panel : panels) {
            panel.render(canvas, mouseX, contentMouseY, progress, -offsetY, height - offsetY);
            if (panel.isHovered(mouseX, contentMouseY)) hoveredPanel = panel;
        }
        canvas.restore();

        if (!Atmosphere.active()) renderPortrait(canvas, width, height, progress);

        String description = hoveredPanel == null ? null : hoveredPanel.hoveredDescription(mouseX, contentMouseY);
        if (description != null && !description.isEmpty() && progress > 0.9F) {
            SkiaFont font = Fonts.regular(8);
            float w = font.getStringWidth(description) + 10;
            float x = Math.min(mouseX + 8, width - w - 2);
            float y = mouseY + 8;
            PanelRenderer.panel(canvas, x, y, w, 13, 4, 1.0F, 0, false);
            font.drawStringCenteredY(canvas, description, x + 5, y + 6.5F, 0xFFE4E4EA, false);
        }
    }

    private void layoutPanels(float width, float height) {

        float portraitSpace = width >= 300.0F && !Atmosphere.active() ? 154.0F : 0.0F;
        float gridLeft = 14.0F;
        float gridGap = 10.0F;
        float panelWidth = Panel.WIDTH;
        float availableWidth = Math.max(panelWidth, width - portraitSpace - gridLeft - 10.0F);
        int gridColumns = Math.clamp((int) ((availableWidth + gridGap) / (panelWidth + gridGap)), 1, columnHeights.length);
        Arrays.fill(columnHeights, 0.0F);
        for (int index = 0; index < panels.size(); index++) {
            Panel panel = panels.get(index);
            int column = index % gridColumns;
            float panelY = 16.0F + columnHeights[column];
            float panelX = gridLeft + column * (panelWidth + gridGap);
            panel.setPosition(panelX, panelY);
            panel.setDraggable(false);
            columnHeights[column] += panel.measureFullHeight() + gridGap;
        }
        contentHeight = 0.0F;
        for (float heightInColumn : columnHeights) contentHeight = Math.max(contentHeight, heightInColumn - gridGap);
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
        float mouseX = (float) event.x();
        float mouseY = (float) event.y() - scrollOffset - (1.0F - (float) openAnimation.getValue()) * 20.0F;
        int button = event.button();
        boolean handled = false;
        for (int i = panels.size() - 1; i >= 0; i--) {
            if (panels.get(i).mouseClicked(mouseX, mouseY, button)) {
                handled = true;
                break;
            }
        }

        if (TerrainTheme.active()) instance.getConfigManager().saveAll();
        return handled || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        float mouseX = (float) event.x();
        float mouseY = (float) event.y() - scrollOffset - (1.0F - (float) openAnimation.getValue()) * 20.0F;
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
        float bottom = 0.0F;
        for (Panel panel : panels) bottom = Math.max(bottom, panel.getBottom());
        bottom = Math.max(bottom, 16.0F + contentHeight);
        float minScroll = Math.min(0, viewHeight - bottom - 12.0F);
        scrollOffset = Math.max(minScroll, Math.min(0, scrollOffset + (float) scrollY * 28.0F));
        return true;
    }

    private TerrainClickGUI.Layout terrainLayout() {
        return TerrainClickGUI.Layout.create(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    @Override
    public void removed() {
        terrain.mouseReleased(0, 0, 0);
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
