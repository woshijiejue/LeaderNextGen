package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.IMinecraft;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.misc.MouseUtil;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;

import java.util.ArrayList;
import java.util.List;

public class Panel implements IMinecraft {
    public static final float WIDTH = 126;
    public static final float HEADER = 25;

    private static final float MONOLITH_HEADER = 31F;
    static final float VIOLET_WIDTH = 138F;
    private static final float VIOLET_HEADER = 29F;

    private final List<ModuleButton> buttons = new ArrayList<>();
    private final Category category;
    private final EasingAnimation openAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 250);
    private float x, y, dragX, dragY;
    private boolean dragging, open = true;
    private boolean draggable = true;
    private float lastBodyHeight;
    private float panelWidth = WIDTH;
    private float bodyScroll;
    private float maxBodyScroll;
    private List<ModuleButton> visibleButtons = buttons;

    public Panel(Category category, float x, float y) {
        this.category = category;
        this.x = x;
        this.y = y;
        this.openAnimation.setValue(1);

        instance.getModuleManager().getModuleMap().values().stream()
                .filter(m -> m.getCategory() == category)
                .forEach(m -> buttons.add(new ModuleButton(m)));
    }

    public void render(Canvas canvas, float mouseX, float mouseY, float alpha, float viewTop, float viewBottom,
                       boolean pointerVisible) {
        if (dragging) {
            x = mouseX - dragX;
            y = mouseY - dragY;
        }

        float header = headerHeight();
        float body = lastBodyHeight;
        if (y >= viewBottom || y + header + body <= viewTop) return;

        boolean monolith = MonolithTheme.active();
        if (VioletTheme.active()) drawVioletHeader(canvas, alpha, body);
        else if (monolith) drawMonolithHeader(canvas, alpha, body);
        else drawClassicHeader(canvas, alpha, body);

        if (body > 1) {
            canvas.save();
            if (monolith) SkiaRender.clipRoundRect(canvas, x, y, panelWidth, header + body, MonolithTheme.RADIUS);
            SkiaRender.clipRoundRect(canvas, x, y + header, panelWidth, body, 0);
            float offsetY = firstRowY();
            boolean inside = pointerVisible && MouseUtil.isHovered(mouseX, mouseY, x, y + header, panelWidth, body);
            float visibleEnd = Math.min(viewBottom, y + header + body);
            float visibleStart = Math.max(viewTop, y + header);
            for (ModuleButton button : visibleButtons) {
                if (offsetY >= visibleEnd) break;
                if (offsetY + button.getHeight() > visibleStart) {
                    boolean activeInput = inside || button.isDragging();
                    button.render(canvas, activeInput ? mouseX : -1, activeInput ? mouseY : -1, x, offsetY, panelWidth, alpha);
                }
                offsetY += button.getHeight();
            }
            if (monolith && maxBodyScroll > 0F && body > 16F && openAnimation.getValue() > 0.98) {
                float track = body - 8F;
                float thumb = Math.clamp(track * (body / (body + maxBodyScroll)), 7F, track);
                float thumbY = y + header + 3F + (track - thumb) * bodyScroll / maxBodyScroll;
                SkiaRender.roundRect(canvas, x + panelWidth - 3.2F, thumbY, 1.5F, thumb, 0.75F,
                        SkiaRender.alpha(MonolithTheme.BORDER_STRONG, alpha));
            }
            canvas.restore();
        }
    }

    private void drawMonolithHeader(Canvas canvas, float alpha, float body) {
        MonolithTheme.panel(canvas, x, y, panelWidth, MONOLITH_HEADER + body, alpha, true);
        if (body > 1F) {
            SkiaRender.rect(canvas, x + 8F, y + MONOLITH_HEADER, panelWidth - 16F, 0.6F,
                    SkiaRender.alpha(MonolithTheme.RULE, alpha));
        }
        float centerY = y + MONOLITH_HEADER / 2F;
        VioletIcons.category(canvas, category, x + 15F, centerY, SkiaRender.alpha(MonolithTheme.LILAC, alpha));

        SkiaFont count = MonolithTheme.medium(7.6F);
        String number = Integer.toString(visibleButtons.size());
        float countX = x + panelWidth - count.getStringWidth(number) - 23F;
        count.drawStringCenteredY(canvas, number, countX, centerY, SkiaRender.alpha(MonolithTheme.SUBTLE, alpha), false);

        SkiaFont title = MonolithTheme.semibold(10F);
        title.drawStringCenteredY(canvas, MonolithTheme.fit(title, category.getName(), countX - x - 33F),
                x + 27F, centerY, SkiaRender.alpha(MonolithTheme.TEXT, alpha), false);
        float cx = x + panelWidth - 12F;
        float tip = (float) openAnimation.getValue() * 3.6F - 1.8F;
        int arrow = SkiaRender.alpha(MonolithTheme.SUBTLE, alpha);
        SkiaRender.line(canvas, cx - 2.6F, centerY - tip, cx, centerY + tip, 0.9F, arrow);
        SkiaRender.line(canvas, cx, centerY + tip, cx + 2.6F, centerY - tip, 0.9F, arrow);
    }

    private void drawClassicHeader(Canvas canvas, float alpha, float body) {
        float radius = PanelRenderer.radius();
        int first = PanelRenderer.accent(0);
        PanelRenderer.panel(canvas, x, y, panelWidth, HEADER + body, radius, alpha, first, false);
        canvas.save();
        SkiaRender.clipRoundRect(canvas, x, y, panelWidth, HEADER, radius);
        if (Atmosphere.active()) {
            SkiaRender.horizontalGradient(canvas, x, y, panelWidth, HEADER + radius, 0, 0x333A7484, 0x003A7484);
            SkiaRender.line(canvas, x + 9, y + HEADER - 1, x + panelWidth - 9, y + HEADER - 1, 0.6F, 0x336B8BA8);
        } else if (AuroraTheme.active()) {
            SkiaRender.horizontalGradient(canvas, x, y, panelWidth, HEADER + radius, 0,
                    SkiaRender.alpha(0x1A7FE7FF, alpha), 0x00A98BFF);
            SkiaRender.line(canvas, x + 9, y + HEADER - 1, x + panelWidth - 9, y + HEADER - 1, 0.5F,
                    SkiaRender.alpha(0x1FFFFFFF, alpha));
        } else {
            SkiaRender.horizontalGradient(canvas, x, y, panelWidth, HEADER + radius, 0,
                    SkiaRender.alpha(first, alpha), SkiaRender.alpha(PanelRenderer.accent(6), alpha));
        }
        canvas.restore();
        if (Atmosphere.active()) SkiaRender.circle(canvas, x + 16, y + HEADER / 2, 2.5F, SkiaRender.alpha(Atmosphere.WATER, alpha));
        else if (AuroraTheme.active()) AuroraTheme.drawCrest(canvas, x + 8, y + 4, 16, alpha);
        else DragonTheme.drawCrest(canvas, x + 8, y + 5, 15, alpha);
        Fonts.bold(9.5F).drawStringCenteredY(canvas, category.getName(), x + 29, y + HEADER / 2,
                SkiaRender.alpha(0xFFFFFFFF, alpha), true);
        SkiaFont count = Fonts.number(7.5F);
        String label = String.valueOf(buttons.size());
        float countWidth = count.getStringWidth(label) + 10F;
        float countX = x + panelWidth - countWidth - 7F;
        SkiaRender.roundRect(canvas, countX, y + 6, countWidth, 13, 6.5F,
                SkiaRender.alpha(0xFFFFFFFF, 0.11F * alpha));
        count.drawStringCenteredY(canvas, label, countX + 5F, y + HEADER / 2,
                SkiaRender.alpha(0xD8FFFFFF, alpha), false);
    }

    private void drawVioletHeader(Canvas canvas, float alpha, float body) {
        float height = VIOLET_HEADER + body;
        PanelRenderer.drawEffects(canvas, x, y, panelWidth, height, 6F, alpha, VioletTheme.accent(0), false);
        SkiaRender.roundRect(canvas, x, y, panelWidth, height, 6F, SkiaRender.alpha(VioletTheme.SURFACE, alpha));
        SkiaRender.roundRectOutline(canvas, x + 0.35F, y + 0.35F, panelWidth - 0.7F, height - 0.7F,
                5.65F, 0.7F, SkiaRender.alpha(VioletTheme.BORDER, alpha));
        if (body > 1F) {
            SkiaRender.rect(canvas, x + 1F, y + VIOLET_HEADER, panelWidth - 2F, 0.6F,
                    SkiaRender.alpha(VioletTheme.BORDER, alpha));
        }

        float centerY = y + VIOLET_HEADER / 2;
        int text = SkiaRender.alpha(VioletTheme.TEXT, alpha);
        VioletIcons.category(canvas, category, x + 15F, centerY, text);
        String label = category == Category.Client ? "Heartend" : category.getName();
        SkiaFont title = VioletTheme.semibold(10F);
        title.drawStringCenteredY(canvas, VioletTheme.fit(title, label, panelWidth - 53F), x + 27F, centerY, text, false);
        SkiaFont count = VioletTheme.font(8F);
        String number = String.valueOf(visibleButtons.size());
        count.drawStringCenteredY(canvas, number, x + panelWidth - 17F - count.getStringWidth(number), centerY,
                SkiaRender.alpha(VioletTheme.MUTED, alpha), false);
    }

    private float headerHeight() {
        return VioletTheme.active() ? VIOLET_HEADER : MonolithTheme.active() ? MONOLITH_HEADER : HEADER;
    }

    private float firstRowY() {
        return y + headerHeight() + 2F - bodyScroll;
    }

    public boolean isHovered(float mouseX, float mouseY) {
        return MouseUtil.isHovered(mouseX, mouseY, x, y, panelWidth, headerHeight() + lastBodyHeight);
    }

    public float measureFullHeight(float bodyLimit) {
        float contentHeight = 0;
        for (ModuleButton button : visibleButtons) contentHeight += button.measure();
        float measuredBodyHeight = contentHeight + 6;
        openAnimation.run(open ? 1 : 0);
        float body = Math.min(measuredBodyHeight, bodyLimit);
        maxBodyScroll = Math.max(0F, measuredBodyHeight - body);
        bodyScroll = Math.clamp(bodyScroll, 0F, maxBodyScroll);
        lastBodyHeight = body * (float) openAnimation.getValue();
        return headerHeight() + lastBodyHeight;
    }

    public void setPosition(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.panelWidth = width;
    }

    void setSearchQuery(String query) {
        visibleButtons = query.isEmpty() ? buttons : buttons.stream()
                .filter(button -> button.getModule().getName().toLowerCase(java.util.Locale.ROOT).contains(query))
                .toList();
        if (!query.isEmpty()) open = true;
        bodyScroll = 0F;
    }

    boolean hasRows() {
        return !visibleButtons.isEmpty();
    }

    boolean scrollBody(float mouseX, float mouseY, float delta, boolean bodyOnly) {
        if (!open || maxBodyScroll <= 0 || !isHovered(mouseX, mouseY)) return false;
        if (bodyOnly && mouseY < y + headerHeight()) return false;
        if (visibleButtons.stream().anyMatch(ModuleButton::isDragging)) return true;
        float next = Math.clamp(bodyScroll - delta * 27F, 0F, maxBodyScroll);
        if (next == bodyScroll) return false;
        bodyScroll = next;
        return true;
    }

    public void setDraggable(boolean draggable) {
        this.draggable = draggable;
    }

    public String hoveredDescription(float mouseX, float mouseY) {
        if (!open || !MouseUtil.isHovered(mouseX, mouseY, x, y + headerHeight(), panelWidth, lastBodyHeight)) return null;
        float offsetY = firstRowY();
        for (ModuleButton button : visibleButtons) {
            if (MouseUtil.isHovered(mouseX, mouseY, x, offsetY, panelWidth, button.getRowHeight())) {
                return button.getModule().getDescription();
            }
            offsetY += button.getHeight();
        }
        return null;
    }

    public boolean mouseClicked(float mouseX, float mouseY, int button) {
        float header = headerHeight();
        if (MouseUtil.isHovered(mouseX, mouseY, x, y, panelWidth, header)) {
            if (button == 0 && draggable) {
                dragging = true;
                dragX = mouseX - x;
                dragY = mouseY - y;
            } else if (button == 1 || (button == 0 && MonolithTheme.active())) {
                open = !open;
            }
            return true;
        }

        if (open && MouseUtil.isHovered(mouseX, mouseY, x, y + header, panelWidth, lastBodyHeight)) {
            float offsetY = firstRowY();
            for (ModuleButton btn : visibleButtons) {
                if (mouseY >= offsetY && mouseY < offsetY + btn.getHeight()) {
                    btn.mouseClicked(mouseX, mouseY, button, x, offsetY, panelWidth);
                    break;
                }
                offsetY += btn.getHeight();
            }
            return true;
        }

        return false;
    }

    public void mouseReleased(float mouseX, float mouseY, int button) {
        dragging = false;
        buttons.forEach(btn -> btn.mouseReleased(mouseX, mouseY, button));
    }

}
