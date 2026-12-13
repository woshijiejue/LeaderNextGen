package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.ChatGUIEvent;
import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.RaindropGlass;
import cn.leader.ui.hud.RaindropContainer;
import cn.leader.ui.hud.RaindropItems;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.skija.Canvas;
import org.lwjgl.glfw.GLFW;

import java.awt.*;
import java.util.List;

public class HUD extends Module {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);
    private final ModeValue color = new ModeValue("Theme", "Rainbow", "Rainbow", "Dynamic", "Fade", "Astolfo", "Custom");
    private final ColorValue mainColor = new ColorValue("Main Color", new Color(DragonTheme.WHITE, true),
            () -> color.is("Dynamic") || color.is("Fade") || color.is("Custom"));
    private final ColorValue secondColor = new ColorValue("Second Color", new Color(DragonTheme.GOLD, true), () -> color.is("Fade"));
    public final NumberValue radius = new NumberValue("Radius", 6, 0, 12, 0.5F);
    public final NumberValue backgroundAlpha = new NumberValue("Background Alpha", 0.55F, 0, 1, 0.05F);
    public final NumberValue rowSpacing = new NumberValue("Line Spacing", 2.5F, 0, 8, 0.5F);
    public final BoolValue ownNameTag = new BoolValue("Self Name Tag", true, RaindropTheme::active);
    public final List<RaindropItems> raindropItems = List.of(
            new RaindropItems(RaindropItems.Kind.EQUIPMENT),
            new RaindropItems(RaindropItems.Kind.MATERIALS),
            new RaindropItems(RaindropItems.Kind.BLOCKS));
    private final MultiBoolValue cards = new MultiBoolValue("Raindrop Cards", RaindropTheme::active,
            raindropItems.stream().map(item -> new BoolValue(item.getName(), true)).toArray(BoolValue[]::new));
    public final MultiBoolValue resources = new MultiBoolValue("Resources",
            () -> RaindropTheme.active() && cards.isEnabled("Materials"), RaindropItems.materialOptions());
    private final EasingAnimation selectedSlot = new EasingAnimation(Easing.EASE_OUT_QUART, 145);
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
        boolean raindrop = RaindropTheme.active();
        float cardScale = raindrop ? RaindropTheme.cardScale() : 1F;
        float listScale = raindrop ? RaindropTheme.moduleListScale() : 1F;
        boolean monolith = !terrain && !raindrop && MonolithTheme.hudStyle();
        if (!editing) stopDragging();
        if (customHotbar()) {
            var window = mc.getWindow();
            float left = (window.getGuiScaledWidth() - ContextualBar.WIDTH) / 2;
            float top = window.getGuiScaledHeight() - 22;
            if (raindrop) drawRaindropHotbar(event.getCanvas(), left + ContextualBar.WIDTH / 2F, top + 22F);
            else if (terrain) drawTerrainHotbar(event.getCanvas(), left, top);
            else if (monolith) drawMonolithHotbar(event.getCanvas(), left, top);
            else ColdMist.panel(event.getCanvas(), left, top, 182F, 22F, 0.7F);
        }
        for (Module module : instance.getModuleManager().getModuleMap().values()) {
            if (module instanceof Drag drag && drag.isEnabled()) {
                float scale = drag instanceof ModuleList ? listScale : cardScale;
                if (!(drag instanceof Notifications)) {
                    drag.updatePos();
                    drag.renderAtScale(event.getCanvas(), scale);
                }

                if (editing && !drag.positionLocked() && drag.width > 0 && drag.height > 0) {
                    if (raindrop) {
                        drawHandle(event.getCanvas(), drag, scale);
                        continue;
                    }
                    float outlineRadius = monolith ? MonolithTheme.RADIUS + 1.5F
                            : (terrain ? Math.min(2F, radius.getValue()) : radius.getValue()) + 2;
                    int outlineColor = drag.dragging
                            ? (monolith ? MonolithTheme.ACCENT : terrain ? TerrainTheme.ACCENT : getColor(0))
                            : (monolith ? MonolithTheme.BORDER_STRONG : 0x40FFFFFF);
                    SkiaRender.roundRectOutline(event.getCanvas(), drag.getLeft() - 2, drag.getTop() - 2,
                            drag.width + 4, drag.height + 4, outlineRadius, 1.0F, outlineColor);
                }
            }
        }
        if (raindrop) {
            for (var item : raindropItems) {
                if (!cards.isEnabled(item.getName())) continue;
                item.updatePos();
                item.renderAtScale(event.getCanvas(), cardScale);
                if (editing && item.width > 0F) drawHandle(event.getCanvas(), item, cardScale);
            }
        }
    }

    private static void drawHandle(Canvas canvas, Drag drag, float scale) {
        canvas.save();
        try {
            canvas.scale(scale, scale);
            RaindropGlass.handle(canvas, (drag.getLeft() + drag.width) / scale,
                    (drag.getTop() + drag.height) / scale, drag.dragging);
        } finally {
            canvas.restore();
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
            boolean visible = dragged instanceof RaindropItems item
                    ? RaindropTheme.active() && cards.isEnabled(item.getName()) && item.canDisplay() : dragged.isEnabled();
            if (!visible || dragged.positionLocked()) {
                stopDragging();
                return;
            }
            dragged.onChatGUI(event.getMouseX(), event.getMouseY(), true);
        } else if (!mouseDown) {
            if (RaindropTheme.active()) {
                for (var item : raindropItems) {
                    if (!cards.isEnabled(item.getName()) || !item.canDisplay()) continue;
                    item.onChatGUI(event.getMouseX(), event.getMouseY(), true);
                    if (!item.dragging) continue;
                    dragged = item;
                    mouseDown = true;
                    return;
                }
            }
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

    public boolean isViolet() {
        return style.is(VioletTheme.NAME);
    }

    public boolean isMonolith() {
        return style.is(MonolithTheme.NAME);
    }

    public boolean customHotbar() {
        Screen screen = mc.gui.screen();
        return isEnabled() && (RaindropTheme.active() || TerrainTheme.active() || MonolithTheme.hudStyle()
                || (isColdMist() && !VioletTheme.active()))
                && mc.player != null && mc.level != null && !mc.player.isSpectator()
                && mc.getCameraEntity() == mc.player && (screen == null || screen instanceof ChatScreen
                || (screen instanceof RaindropContainer && RaindropTheme.active()))
                && instance.getSkiaManager().skia.isAvailable();
    }

    private void drawRaindropHotbar(Canvas canvas, float center, float bottom) {
        selectedSlot.run(mc.player.getInventory().getSelectedSlot());
        canvas.save();
        try {
            canvas.translate(center, bottom);
            ColdMist.panel(canvas, -ContextualBar.WIDTH / 2F, -22F, ContextualBar.WIDTH, 22F, 1F);
            float x = -90F + (float) selectedSlot.getValue() * 20F;
            SkiaRender.roundRect(canvas, x, -21F, 20F, 21F, 4F, 0x28BBD9FF);
            SkiaRender.horizontalGradient(canvas, x + 4F, -1.2F, 12F, 0.9F, 0.45F, 0x9C8BCDF5, 0xBACDEAFD);
            if (!mc.player.getOffhandItem().isEmpty()) {
                float offhand = mc.player.getMainArm() == HumanoidArm.RIGHT ? -120F : 98F;
                ColdMist.panel(canvas, offhand, -22F, 22F, 22F, 1F);
            }
        } finally {
            canvas.restore();
        }
    }

    private static void drawTerrainHotbar(Canvas canvas, float left, float top) {
        SkiaRender.roundRect(canvas, left + 1, top + 2, 180, 19, 2, 0xB511212B);
        SkiaRender.line(canvas, left + 4, top + 2, left + 178, top + 2, 0.6F, TerrainTheme.RULE);
        for (int i = 1; i < 9; i++) {
            float x = left + 1 + i * 20;
            SkiaRender.rect(canvas, x, top + 5, 0.5F, 12, TerrainTheme.RULE);
        }
    }

    private static void drawMonolithHotbar(Canvas canvas, float left, float top) {
        MonolithTheme.panel(canvas, left, top + 1F, 182F, 21F, 1F, true);
        for (int i = 1; i < 9; i++) {
            float x = left + 1 + i * 20;
            SkiaRender.rect(canvas, x, top + 5.5F, 0.6F, 12F, MonolithTheme.RULE);
        }
    }

    public int getColor() {
        return getColor(0);
    }

    public int getColor(int counter) {
        return getColor(counter, 255);
    }

    public int getColor(int counter, int alpha) {
        if (RaindropTheme.active() && color.is("Rainbow") && mainColor.getSaturation() < 0.05F) {
            float phase = (System.currentTimeMillis() % 5400L) / 5400F + counter * 0.035F;
            float wave = 0.5F + 0.5F * (float) Math.sin(phase * Math.PI * 2);
            int cool = ColorUtil.interpolate(0xFF82B5D6, 0xFFA99BE1, wave);
            float light = 0.5F + 0.5F * (float) Math.cos(phase * Math.PI * 2);
            return ColorUtil.applyAlpha(ColorUtil.interpolate(cool, 0xFFCCF5FA, light), alpha);
        }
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
