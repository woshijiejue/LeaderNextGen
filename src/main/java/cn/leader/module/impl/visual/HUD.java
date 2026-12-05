package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.ChatGUIEvent;
import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.ColdMist;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.skija.Canvas;
import org.lwjgl.glfw.GLFW;

import java.awt.*;

public class HUD extends Module {
    private final ModeValue style = new ModeValue("Style", "Classic", () -> !TerrainTheme.active(), "Classic", "Cold Mist");
    private final ModeValue color = new ModeValue("Theme", "Rainbow", "Rainbow", "Dynamic", "Fade", "Astolfo", "Custom");
    private final ColorValue mainColor = new ColorValue("Main Color", new Color(DragonTheme.WHITE, true),
            () -> color.is("Dynamic") || color.is("Fade") || color.is("Custom"));
    private final ColorValue secondColor = new ColorValue("Second Color", new Color(DragonTheme.GOLD, true), () -> color.is("Fade"));
    public final NumberValue radius = new NumberValue("Radius", 6, 0, 12, 0.5F);
    public final NumberValue backgroundAlpha = new NumberValue("Background Alpha", 0.55F, 0, 1, 0.05F);
    public final NumberValue rowSpacing = new NumberValue("Line Spacing", 2.5F, 0, 8, 0.5F);
    private Drag dragged;
    private boolean mouseDown;

    public HUD() {
        super("HUD", Category.Visual);
        setDescription("Display");
        setEnabled(true);
    }

    @EventTarget
    public void onRenderSkia(RenderSkiaEvent event) {
        if (event.getLayer() != RenderSkiaEvent.Layer.HUD) return;
        if (mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;

        boolean editing = mc.gui.screen() instanceof ChatScreen;
        boolean terrain = TerrainTheme.active();
        if (!editing) stopDragging();
        if (customHotbar()) {
            var window = mc.getWindow();
            float left = window.getGuiScaledWidth() / 2 - 91;
            float top = window.getGuiScaledHeight() - 22;
            if (terrain) drawTerrainHotbar(event.getCanvas(), left, top);
            else ColdMist.panel(event.getCanvas(), left, top, 182F, 22F, 0.7F);
        }
        for (Module module : instance.getModuleManager().getModuleMap().values()) {
            if (module instanceof Drag drag && drag.isEnabled()) {
                if (!(drag instanceof Notifications)) {
                    drag.updatePos();
                    drag.render(event.getCanvas());
                }

                if (editing && drag.width > 0 && drag.height > 0) {
                    SkiaRender.roundRectOutline(event.getCanvas(), drag.getLeft() - 2, drag.getTop() - 2,
                            drag.width + 4, drag.height + 4,
                            (terrain ? Math.min(2F, radius.getValue()) : radius.getValue()) + 2, 1.0F,
                            drag.dragging ? (terrain ? TerrainTheme.ACCENT : getColor(0)) : 0x40FFFFFF);
                }
            }
        }
    }

    @EventTarget
    public void onChatGUI(ChatGUIEvent event) {
        if (mc.player == null || mc.level == null || mc.gui.hud.isHidden()) {
            stopDragging();
            return;
        }

        boolean pressed = GLFW.glfwGetMouseButton(mc.getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        if (!pressed) {
            stopDragging();
            return;
        }
        if (dragged != null) {
            dragged.onChatGUI(event.getMouseX(), event.getMouseY(), dragged.isEnabled());
        } else if (!mouseDown) {
            for (Module module : instance.getModuleManager().getModuleMap().values()) {
                if (module instanceof Drag drag && drag.isEnabled()) {
                    drag.onChatGUI(event.getMouseX(), event.getMouseY(), true);
                    if (!drag.dragging) continue;
                    dragged = drag;
                    break;
                }
            }
        }
        mouseDown = true;
    }

    @Override
    public void onDisable() {
        stopDragging();
    }

    private void stopDragging() {
        if (dragged != null) dragged.dragging = false;
        dragged = null;
        mouseDown = false;
    }

    public boolean isColdMist() {
        return style.is("Cold Mist");
    }

    public boolean customHotbar() {
        Screen screen = mc.gui.screen();
        return isEnabled() && (isColdMist() || TerrainTheme.active())
                && mc.player != null && mc.level != null && !mc.player.isSpectator()
                && mc.getCameraEntity() == mc.player && (screen == null || screen instanceof ChatScreen)
                && instance.getSkiaManager().skia.isAvailable();
    }

    private static void drawTerrainHotbar(Canvas canvas, float left, float top) {
        SkiaRender.roundRect(canvas, left + 1, top + 2, 180, 19, 2, 0xB511212B);
        SkiaRender.line(canvas, left + 4, top + 2, left + 178, top + 2, 0.6F, TerrainTheme.RULE);
        for (int i = 1; i < 9; i++) {
            float x = left + 1 + i * 20;
            SkiaRender.rect(canvas, x, top + 5, 0.5F, 12, TerrainTheme.RULE);
        }
    }

    public int getColor() {
        return getColor(0);
    }

    public int getColor(int counter) {
        return getColor(counter, 255);
    }

    public int getColor(int counter, int alpha) {
        return switch (color.getValue()) {
            case "Rainbow" -> ColorUtil.getRainbow(counter, alpha);
            case "Dynamic" -> ColorUtil.getDynamic(counter, alpha);
            case "Fade" -> ColorUtil.getFade(counter, alpha);
            case "Astolfo" -> ColorUtil.getAstolfo(counter, alpha);
            case "Custom" -> ColorUtil.getCustom(alpha);
            default -> ColorUtil.applyAlpha(DragonTheme.WHITE, alpha);
        };
    }

    public ColorValue getMainColor() {
        return this.mainColor;
    }

    public ColorValue getSecondColor() {
        return this.secondColor;
    }
}
