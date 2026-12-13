package cn.leader.ui.clickgui;

import cn.leader.module.Module;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.misc.MouseUtil;
import cn.leader.util.misc.KeyUtil;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;

import java.util.List;

public class ModuleButton {
    public static final float HEIGHT = 20;

    private final Module module;
    private final List<ValueComponent> components;
    private final EasingAnimation expandAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 220);
    private final EasingAnimation toggleAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 200);
    private final EasingAnimation hoverAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 150);
    private boolean expanded;
    private float height = HEIGHT;
    private int lastKey = -1;
    private String keyLabel = "";

    private float rowHeight() {
        return VioletTheme.active() ? 27F : MonolithTheme.active() ? 23F : HEIGHT;
    }

    public ModuleButton(Module module) {
        this.module = module;
        this.toggleAnimation.setValue(module.isEnabled() ? 1 : 0);
        this.components = ValueComponent.createAll(module.getValues());
    }

    private float componentsHeight() {
        float total = 0;
        for (ValueComponent comp : components) {
            if (comp.getValue().isVisible()) total += comp.getHeight();
        }
        return total;
    }

    public float measure() {
        expandAnimation.run(expanded ? 1 : 0);
        height = rowHeight() + (components.isEmpty() ? 0 : componentsHeight() * (float) expandAnimation.getValue());
        return height;
    }

    public float render(Canvas canvas, float mouseX, float mouseY, float x, float y, float width, float alpha) {
        float rowHeight = rowHeight();
        boolean violet = VioletTheme.active();
        boolean monolith = !violet && MonolithTheme.active();
        boolean hovered = MouseUtil.isHovered(mouseX, mouseY, x, y, width, rowHeight);
        hoverAnimation.run(hovered ? 1 : 0);
        toggleAnimation.run(module.isEnabled() ? 1 : 0);
        float hover = (float) hoverAnimation.getValue();
        float toggle = (float) toggleAnimation.getValue();
        if (violet) {
            SkiaRender.roundRect(canvas, x + 4F, y, width - 8F, rowHeight - 1.5F, 4.5F,
                    SkiaRender.alpha(VioletTheme.HOVER, (0.25F * hover + 0.94F * toggle) * alpha));
        } else if (monolith) {
            if (toggle > 0.01F) {
                SkiaRender.roundRect(canvas, x + 5F, y + 1F, width - 10F, rowHeight - 2F,
                        MonolithTheme.CONTROL_RADIUS, SkiaRender.alpha(MonolithTheme.ACCENT_SOFT, toggle * alpha));
            }
            if (hover > 0.01F) {
                SkiaRender.roundRect(canvas, x + 5F, y + 1F, width - 10F, rowHeight - 2F, MonolithTheme.CONTROL_RADIUS,
                        SkiaRender.alpha(0xFFB6C9FF, 0.10F * hover * alpha));
            }
            float centerY = y + rowHeight / 2F;
            SkiaRender.circleOutline(canvas, x + 13F, centerY, 2F, 0.7F,
                    SkiaRender.alpha(MonolithTheme.BORDER_STRONG, (1F - toggle) * alpha));
            SkiaRender.circle(canvas, x + 13F, centerY, 2.2F, SkiaRender.alpha(MonolithTheme.LILAC, toggle * alpha));
        } else {
            SkiaRender.roundRect(canvas, x + 4, y + 1, width - 8, rowHeight - 2, 5,
                    SkiaRender.alpha(0xFFFFFFFF, (0.04F * hover + 0.055F * toggle) * alpha));
            if (toggle > 0.01F) {
                SkiaRender.roundRect(canvas, x + 4, y + 5, 2, (rowHeight - 10) * toggle, 1,
                        SkiaRender.alpha(PanelRenderer.accent(0), alpha));
            }
        }

        SkiaFont font = violet ? VioletTheme.semibold(8.4F) : monolith ? MonolithTheme.medium(8.6F) : Fonts.medium(8.5F);
        int textColor = violet ? (module.isEnabled() ? VioletTheme.TEXT : VioletTheme.MUTED)
                : monolith ? (module.isEnabled() ? MonolithTheme.TEXT : MonolithTheme.MUTED)
                : (module.isEnabled() ? 0xFFFFFFFF : 0xFF9A9AA6);
        float labelX = x + (violet ? 11.5F : monolith ? 22F : 11F + 2F * toggle);
        float labelRight = x + width - 14F;
        if ((violet || monolith) && module.getKey() > 0) {
            if (lastKey != module.getKey()) {
                lastKey = module.getKey();
                keyLabel = KeyUtil.getKeyName(lastKey);
            }
            SkiaFont keyFont = monolith ? MonolithTheme.mono(6.2F) : VioletTheme.font(6.5F);
            String key = monolith ? MonolithTheme.fit(keyFont, keyLabel, 24F) : VioletTheme.fit(keyFont, keyLabel, 26F);
            float keyX = x + width - (monolith ? 21F : 27F) - keyFont.getStringWidth(key);
            if (monolith && !key.isEmpty()) {
                SkiaRender.roundRect(canvas, keyX - 2.5F, y + rowHeight / 2F - 4.5F, keyFont.getStringWidth(key) + 5F,
                        9F, 3F, SkiaRender.alpha(0x1BC1C9E5, alpha));
            }
            keyFont.drawStringCenteredY(canvas, key, keyX, y + rowHeight / 2,
                    SkiaRender.alpha(monolith ? MonolithTheme.SUBTLE : VioletTheme.MUTED, alpha), false);
            labelRight = keyX - 5F;
        }
        String name = violet ? VioletTheme.fit(font, module.getName(), labelRight - labelX)
                : monolith ? MonolithTheme.fit(font, module.getName(), labelRight - labelX)
                : module.getName();
        font.drawStringCenteredY(canvas, name, labelX,
                y + rowHeight / 2, SkiaRender.alpha(textColor, alpha), false);

        if (!components.isEmpty() && (!violet || expanded || hovered)) {
            float cx = x + width - (monolith ? 13F : 12F);
            float cy = y + rowHeight / 2;
            float expand = (float) expandAnimation.getValue();
            int chevronColor = monolith ? (expanded ? MonolithTheme.ACCENT : MonolithTheme.SUBTLE) : 0xFFA8A8B3;
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(90 * expand);
            SkiaRender.line(canvas, -1.5F, -3, 1.5F, 0, 1.2F, SkiaRender.alpha(chevronColor, alpha));
            SkiaRender.line(canvas, 1.5F, 0, -1.5F, 3, 1.2F, SkiaRender.alpha(chevronColor, alpha));
            canvas.restore();
        }

        float settingsHeight = height - rowHeight;
        if (settingsHeight > 0.5F) {
            canvas.save();
            SkiaRender.clipRoundRect(canvas, x, y + rowHeight, width, settingsHeight, 0);
            float offsetY = y + rowHeight;
            if (violet && settingsHeight > 1F) {
                SkiaRender.rect(canvas, x + 7F, offsetY + 1F, 1.2F, settingsHeight - 1F,
                        SkiaRender.alpha(VioletTheme.accent(0), alpha));
            } else if (monolith && settingsHeight > 3F) {
                SkiaRender.roundRect(canvas, x + 7F, offsetY + 1F, width - 14F, settingsHeight - 2F, 6F,
                        SkiaRender.alpha(0x4A10152A, alpha));
            }
            float inset = violet ? 10F : monolith ? 9F : 4F;
            float controlWidth = width - inset - (violet || monolith ? 5F : 4F);
            for (ValueComponent comp : components) {
                if (!comp.getValue().isVisible()) continue;
                offsetY += comp.render(canvas, mouseX, mouseY, x + inset, offsetY, controlWidth, alpha);
            }
            canvas.restore();
        }

        return height;
    }

    public void mouseClicked(float mouseX, float mouseY, int button, float x, float y, float width) {
        if (MouseUtil.isHovered(mouseX, mouseY, x, y, width, rowHeight())) {
            if (button == 0) {
                module.toggle();
            } else if (button == 1 && !components.isEmpty()) {
                expanded = !expanded;
            }
            return;
        }

        if (expanded) {
            float offsetY = y + rowHeight();
            boolean violet = VioletTheme.active();
            boolean monolith = !violet && MonolithTheme.active();
            float inset = violet ? 10F : monolith ? 9F : 4F;
            float controlWidth = width - inset - (violet || monolith ? 5F : 4F);
            for (ValueComponent comp : components) {
                if (!comp.getValue().isVisible()) continue;
                if (mouseY >= offsetY && mouseY < offsetY + comp.getHeight()) {
                    comp.mouseClicked(mouseX, mouseY, button, x + inset, offsetY, controlWidth);
                    break;
                }
                offsetY += comp.getHeight();
            }
        }
    }

    public void mouseReleased(float mouseX, float mouseY, int button) {
        components.forEach(c -> c.mouseReleased(mouseX, mouseY, button));
    }

    boolean isDragging() {
        return components.stream().anyMatch(ValueComponent::isDragging);
    }

    public Module getModule() {
        return this.module;
    }

    public float getHeight() {
        return this.height;
    }

    public float getRowHeight() {
        return rowHeight();
    }
}
