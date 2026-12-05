package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Rect;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class TerrainClickGUI {
    private static final Category[] CATEGORIES = Category.values();
    private static final float MODULE_HEIGHT = 22F;
    private static final float ROW_GAP = 1.5F;
    private static final float SWITCH_ROOM = 29F;
    private final Map<Category, List<Module>> categories = new EnumMap<>(Category.class);
    private Category category;
    private Module selected;
    private List<ValueComponent> controls = List.of();
    private float listScroll;
    private float settingsScroll;

    TerrainClickGUI(Iterable<Module> modules) {
        for (Category entry : CATEGORIES) categories.put(entry, new ArrayList<>());
        for (Module module : modules) categories.get(module.getCategory()).add(module);
        selectCategory(Category.Visual);
    }

    void render(Canvas canvas, Layout layout, float screenWidth, float screenHeight,
                float mouseX, float mouseY, float progress) {
        SkiaRender.verticalGradient(canvas, 0, 0, screenWidth, screenHeight, 0,
                SkiaRender.alpha(0x600C1821, progress), SkiaRender.alpha(0x8B14232C, progress));

        float mx = layout.mouseX(mouseX);
        float my = layout.mouseY(mouseY);
        canvas.save();
        try {
            canvas.translate(layout.x(), layout.y());
            canvas.scale(layout.scale(), layout.scale());
            float w = layout.width();
            float h = layout.height();
            SkiaRender.roundRect(canvas, 0, 0, w, h, 5, 0xF013232C);
            SkiaRender.roundRectOutline(canvas, 0.35F, 0.35F, w - 0.7F, h - 0.7F, 5, 0.7F, TerrainTheme.RULE);
            drawHeader(canvas, layout, mx, my);
            Box modules = layout.modules();
            Box details = layout.details();
            float split = (modules.right() + details.x()) / 2;
            SkiaRender.line(canvas, split, modules.y(), split, modules.bottom(), 0.6F, TerrainTheme.RULE);
            drawModules(canvas, modules, mx, my);
            drawSettings(canvas, details, layout.options(), mx, my);
            drawSettingsHint(canvas, details.x() + 4, h - 10);
        } finally {
            canvas.restore();
        }
    }

    private void drawSettingsHint(Canvas canvas, float x, float centerY) {
        boolean modes = false;
        boolean expandable = false;
        for (ValueComponent control : controls) {
            var value = control.getValue();
            if (!value.isVisible()) continue;
            modes |= value instanceof ModeValue;
            expandable |= value instanceof ColorValue || value instanceof MultiBoolValue;
        }
        if (!modes && !expandable) return;
        String hint = modes ? (expandable ? "鼠标左／右键切换模式 · 右键展开" : "鼠标左／右键切换模式") : "右键展开设置";
        Fonts.regular(8F).drawStringCenteredY(canvas, hint, x, centerY, TerrainTheme.MUTED, false);
    }

    private void drawHeader(Canvas canvas, Layout layout, float mx, float my) {
        TerrainTheme.mark(canvas, 12, 9, 12);
        Fonts.semibold(13.5F).drawStringCenteredY(canvas, "模块", 31, 15, TerrainTheme.TEXT, false);
        Box close = layout.close();
        boolean closeHover = close.contains(mx, my);
        if (closeHover) SkiaRender.roundRect(canvas, close.x(), close.y(), close.width(), close.height(), 3, TerrainTheme.HOVER);
        float closeY = close.y() + close.height() / 2;
        TerrainTheme.mono(7.5F).drawStringCenteredY(canvas, "Esc", close.x() + 6, closeY, TerrainTheme.MUTED, false);
        float closeX = close.right() - 11;
        int icon = closeHover ? TerrainTheme.TEXT : TerrainTheme.MUTED;
        SkiaRender.line(canvas, closeX - 2.5F, closeY - 2.5F, closeX + 2.5F, closeY + 2.5F, 0.85F, icon);
        SkiaRender.line(canvas, closeX - 2.5F, closeY + 2.5F, closeX + 2.5F, closeY - 2.5F, 0.85F, icon);

        Box tabs = layout.tabs();
        SkiaRender.line(canvas, tabs.x(), tabs.bottom(), tabs.right(), tabs.bottom(), 0.6F, TerrainTheme.RULE);
        SkiaFont font = Fonts.medium(9.5F);
        for (int i = 0; i < CATEGORIES.length; i++) {
            Category entry = CATEGORIES[i];
            Box tab = layout.tab(i);
            boolean active = entry == category;
            boolean hovered = tab.contains(mx, my);
            if (hovered) SkiaRender.roundRect(canvas, tab.x() + 2, tab.y(), tab.width() - 4, tab.height() - 2, 3,
                    SkiaRender.alpha(TerrainTheme.HOVER, 0.48F));
            String label = switch (entry) {
                case Combat -> "战斗";
                case Movement -> "移动";
                case Player -> "玩家";
                case Visual -> "视觉";
                case Misc -> "杂项";
                case Client -> "客户端";
            };
            float labelWidth = font.getStringWidth(label);
            float labelX = tab.x() + (tab.width() - labelWidth) / 2;
            if (active) SkiaRender.rect(canvas, labelX - 3, tab.bottom() - 0.8F, labelWidth + 6, 0.8F, TerrainTheme.ACCENT);
            font.drawStringCenteredY(canvas, label, labelX,
                    tab.y() + tab.height() / 2, active ? TerrainTheme.ACCENT : TerrainTheme.MUTED, false);
        }
    }

    private void drawModules(Canvas canvas, Box area, float mx, float my) {
        List<Module> modules = categories.get(category);
        listScroll = clampScroll(listScroll, modules.size() * MODULE_HEIGHT, area);
        canvas.save();
        try {
            canvas.clipRect(Rect.makeXYWH(area.x(), area.y(), area.width(), area.height()));
            for (int i = (int) (listScroll / MODULE_HEIGHT); i < modules.size(); i++) {
                float y = area.y() + i * MODULE_HEIGHT - listScroll;
                if (y >= area.bottom()) break;
                drawModule(canvas, modules.get(i), area, y, mx, my);
            }
        } finally {
            canvas.restore();
        }
        if (modules.isEmpty()) {
            Fonts.regular(9).drawStringCenteredY(canvas, "此分类没有模块", area.x() + 9, area.y() + 13,
                    TerrainTheme.MUTED, false);
        }
        drawScrollbar(canvas, area, modules.size() * MODULE_HEIGHT, listScroll);
    }

    private void drawModule(Canvas canvas, Module module, Box area, float y, float mx, float my) {
        float x = area.x();
        boolean active = module == selected;
        boolean hovered = area.contains(mx, my) && my >= y && my < y + MODULE_HEIGHT;
        if (active || hovered) SkiaRender.roundRect(canvas, x, y + 1, area.width() - 4, MODULE_HEIGHT - 2, 2,
                SkiaRender.alpha(TerrainTheme.HOVER, active ? 0.57F : 0.32F));
        if (active) SkiaRender.rect(canvas, x, y + 6, 0.9F, MODULE_HEIGHT - 12, TerrainTheme.ACCENT);

        SkiaFont name = Fonts.medium(9.5F);
        float center = y + MODULE_HEIGHT / 2;
        boolean enabled = module.isEnabled();
        name.drawStringCenteredY(canvas, fit(name, module.getName(), area.width() - SWITCH_ROOM - 9), x + 7,
                center, active || enabled ? TerrainTheme.TEXT : TerrainTheme.MUTED, false);
        float toggleX = area.right() - 23;
        int track = enabled ? TerrainTheme.ACCENT : TerrainTheme.EDGE;
        if (hovered && mx >= area.right() - SWITCH_ROOM) {
            SkiaRender.roundRectOutline(canvas, toggleX - 1.5F, center - 5, 19, 10, 5, 0.6F, TerrainTheme.MUTED);
        }
        SkiaRender.roundRect(canvas, toggleX, center - 3.5F, 16, 7, 3.5F, track);
        SkiaRender.circle(canvas, toggleX + (enabled ? 12F : 4F), center, 2.15F,
                enabled ? TerrainTheme.ACCENT_DARK : TerrainTheme.TEXT);
    }

    private void drawSettings(Canvas canvas, Box details, Box options, float mx, float my) {
        if (selected == null) {
            Fonts.regular(9).drawStringCenteredY(canvas, "选择模块查看设置", details.x() + 4, details.y() + 12,
                    TerrainTheme.MUTED, false);
            return;
        }
        SkiaFont title = Fonts.semibold(13.5F);
        String description = selected.getDescription();
        boolean hasDescription = description != null && !description.isBlank();
        title.drawStringCenteredY(canvas, fit(title, selected.getName(), details.width() - 10), details.x() + 4,
                details.y() + (hasDescription ? 11 : 16), TerrainTheme.TEXT, false);
        if (hasDescription) {
            SkiaFont text = Fonts.regular(8.5F);
            text.drawStringCenteredY(canvas, fit(text, description, details.width() - 10), details.x() + 4,
                    details.y() + 25, TerrainTheme.MUTED, false);
        }
        SkiaRender.line(canvas, details.x() + 4, options.y() - 2, details.right() - 4,
                options.y() - 2, 0.6F, TerrainTheme.RULE);

        float content = settingsHeight();
        settingsScroll = clampScroll(settingsScroll, content, options);
        if (content == 0) {
            Fonts.regular(9).drawStringCenteredY(canvas, "此模块没有可调设置", options.x() + 6, options.y() + 12,
                    TerrainTheme.MUTED, false);
            return;
        }
        boolean innerHover = options.contains(mx, my);
        canvas.save();
        try {
            canvas.clipRect(Rect.makeXYWH(options.x(), options.y(), options.width(), options.height()));
            float y = options.y() - settingsScroll;
            for (ValueComponent control : controls) {
                if (!control.getValue().isVisible()) continue;
                float height = control.getHeight();
                boolean dragging = control.isDragging();
                if (dragging || (y + height > options.y() && y < options.bottom())) {
                    control.render(canvas, innerHover || dragging ? mx : -1, innerHover || dragging ? my : -1,
                            options.x(), y, options.width() - 6, 1);
                }
                y += height + ROW_GAP;
            }
        } finally {
            canvas.restore();
        }
        drawScrollbar(canvas, options, content, settingsScroll);
    }

    boolean mouseClicked(Layout layout, float x, float y, int button, Runnable closeScreen) {
        float mx = layout.mouseX(x);
        float my = layout.mouseY(y);
        if (button == 0 && layout.close().contains(mx, my)) {
            closeScreen.run();
            return true;
        }
        if (button == 0 && layout.tabs().contains(mx, my)) {
            for (int i = 0; i < CATEGORIES.length; i++) if (layout.tab(i).contains(mx, my)) selectCategory(CATEGORIES[i]);
            return true;
        }
        Box modules = layout.modules();
        if ((button == 0 || button == 1) && modules.contains(mx, my)) {
            List<Module> entries = categories.get(category);
            listScroll = clampScroll(listScroll, entries.size() * MODULE_HEIGHT, modules);
            int index = (int) ((my - modules.y() + listScroll) / MODULE_HEIGHT);
            if (index < entries.size()) {
                Module clicked = entries.get(index);
                select(clicked);
                if (button == 0 && mx >= modules.right() - SWITCH_ROOM) clicked.toggle();
            }
            return true;
        }
        Box options = layout.options();
        if (options.contains(mx, my)) {
            settingsScroll = clampScroll(settingsScroll, settingsHeight(), options);
            float top = options.y() - settingsScroll;
            for (ValueComponent control : controls) {
                if (!control.getValue().isVisible()) continue;
                float height = control.getHeight();
                if (my >= top && my < top + height) {
                    control.mouseClicked(mx, my, button, options.x(), top, options.width() - 6);
                    break;
                }
                top += height + ROW_GAP;
            }
            return true;
        }
        return false;
    }

    void mouseReleased(float mx, float my, int button) {
        for (ValueComponent control : controls) control.mouseReleased(mx, my, button);
    }

    boolean mouseScrolled(Layout layout, double x, double y, double amount) {
        float mx = layout.mouseX((float) x);
        float my = layout.mouseY((float) y);
        Box modules = layout.modules();
        Box details = layout.details();
        if (modules.contains(mx, my)) {
            listScroll = clampScroll(listScroll - (float) amount * MODULE_HEIGHT,
                    categories.get(category).size() * MODULE_HEIGHT, modules);
            return true;
        }
        if (details.contains(mx, my)) {
            if (controls.stream().noneMatch(ValueComponent::isDragging)) {
                settingsScroll = clampScroll(settingsScroll - (float) amount * 24, settingsHeight(), layout.options());
            }
            return true;
        }
        return false;
    }

    private void selectCategory(Category next) {
        if (next == category) return;
        category = next;
        listScroll = 0;
        select(categories.get(next).stream().findFirst().orElse(null));
    }

    private void select(Module module) {
        if (selected == module) return;
        mouseReleased(0, 0, 0);
        selected = module;
        controls = module == null ? List.of() : ValueComponent.createAll(module.getValues());
        settingsScroll = 0;
    }

    private float settingsHeight() {
        float height = 0;
        for (ValueComponent control : controls) if (control.getValue().isVisible()) height += control.getHeight() + ROW_GAP;
        return Math.max(0, height - ROW_GAP);
    }

    private static float clampScroll(float scroll, float content, Box area) {
        return Math.clamp(scroll, 0, Math.max(0, content - area.height()));
    }

    private static void drawScrollbar(Canvas canvas, Box area, float content, float scroll) {
        if (content <= area.height()) return;
        float track = area.height() - 6;
        float thumb = Math.max(10, track * area.height() / content);
        float y = area.y() + 3 + (track - thumb) * scroll / (content - area.height());
        SkiaRender.roundRect(canvas, area.right() - 2, y, 1, thumb, 0.5F, SkiaRender.alpha(TerrainTheme.MUTED, 0.60F));
    }

    private static String fit(SkiaFont font, String text, float width) {
        if (font.getStringWidth(text) <= width) return text;
        String suffix = "…";
        while (!text.isEmpty() && font.getStringWidth(text + suffix) > width) {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        return text + suffix;
    }

    record Layout(float x, float y, float width, float height, float scale) {
        static Layout create(float availableWidth, float availableHeight) {
            float maxWidth = Math.min(548F, availableWidth * 0.83F);
            float maxHeight = Math.min(320F, availableHeight * 0.78F);
            float scale = Math.max(0.01F, Math.min(1, Math.min(maxWidth / 346, maxHeight / 188)));
            float w = Math.max(346F, maxWidth / scale);
            float h = Math.max(188F, maxHeight / scale);
            return new Layout((availableWidth - w * scale) / 2, (availableHeight - h * scale) / 2, w, h, scale);
        }

        Box close() { return new Box(width - 50, 5, 40, 20); }
        Box tabs() { return new Box(10, 29, width - 20, 22); }
        Box tab(int index) {
            Box tabs = tabs();
            float w = tabs.width() / CATEGORIES.length;
            return new Box(tabs.x() + index * w, tabs.y(), w, tabs.height());
        }
        Box modules() { return new Box(10, 58, Math.clamp(width * 0.30F, 104, 170), height - 77); }
        Box details() {
            Box list = modules();
            float x = list.right() + 11;
            return new Box(x, list.y(), width - x - 10, list.height());
        }
        Box options() {
            Box details = details();
            return new Box(details.x() + 1, details.y() + 35, details.width() - 2, details.height() - 36);
        }
        float mouseX(float screenX) { return (screenX - x) / scale; }
        float mouseY(float screenY) { return (screenY - y) / scale; }
    }

    private record Box(float x, float y, float width, float height) {
        float right() { return x + width; }
        float bottom() { return y + height; }
        boolean contains(float mx, float my) { return mx >= x && mx < right() && my >= y && my < bottom(); }
    }
}
