package cn.leader.ui.menu;

import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import net.minecraft.client.gui.components.Button;
import org.jetbrains.skija.Canvas;

import java.util.List;

final class MonolithMenuRenderer {
    static final int STYLE = 5;
    static final int ACCOUNT = 6;
    private static final float WIDTH = 280F;
    private static final float HEIGHT = 198F;

    private record Box(float x, float y, float w, float h) {}

    private static final Box[] BOXES = {
            new Box(18F, 60F, 244F, 26F),
            new Box(18F, 92F, 244F, 26F),
            new Box(18F, 125F, 76F, 23F),
            new Box(102F, 125F, 76F, 23F),
            new Box(186F, 125F, 76F, 23F),
            new Box(18F, 162F, 118F, 22F),
            new Box(144F, 162F, 118F, 22F)
    };

    record Layout(float x, float y, float scale) {
        void place(Button button, int index) {
            Box box = BOXES[index];
            button.setRectangle(Math.max(1, Math.round(box.w * scale)), Math.max(1, Math.round(box.h * scale)),
                    Math.round(x + box.x * scale), Math.round(y + box.y * scale));
        }
    }

    static Layout layout(int width, int height) {
        float scale = Math.max(0.25F, Math.min(1F, Math.min((width - 24F) / WIDTH, (height - 24F) / HEIGHT)));
        return new Layout((width - WIDTH * scale) * 0.5F, (height - HEIGHT * scale) * 0.5F, scale);
    }

    static void render(Canvas canvas, int width, int height, Layout layout, List<Button> actions, Button style,
                       Button account, float[] hover, float mouseX, float mouseY) {
        SkiaRender.rect(canvas, 0F, 0F, width, height, 0xFF191D2B);
        MonolithTheme.backdrop(canvas, width, height, 1F);
        canvas.save();
        try {
            canvas.translate(layout.x, layout.y);
            canvas.scale(layout.scale, layout.scale);
            MonolithTheme.panel(canvas, 0F, 0F, WIDTH, HEIGHT, 1F, false);
            MonolithTheme.mark(canvas, 18F, 23F, 20F, 1F);
            MonolithTheme.semibold(17F).drawStringCenteredY(canvas, "Leader NextGen",
                    46F, 33F, MonolithTheme.TEXT, false);

            for (int i = 0; i < actions.size(); i++) drawAction(canvas, i, actions.get(i), hover[i]);
            SkiaRender.rect(canvas, 18F, 154F, WIDTH - 36F, 0.65F, MonolithTheme.RULE);
            drawChip(canvas, STYLE, style, mouseX, mouseY);
            drawChip(canvas, ACCOUNT, account, mouseX, mouseY);
        } finally {
            canvas.restore();
        }
    }

    private static void drawAction(Canvas canvas, int index, Button button, float hover) {
        Box box = BOXES[index];
        boolean primary = index == 0;
        int text = primary ? MonolithTheme.ACCENT_DARK : MonolithTheme.TEXT;
        float radius = 5F;
        if (primary) {
            SkiaRender.roundRect(canvas, box.x, box.y, box.w, box.h, radius, MonolithTheme.LILAC);
        } else if (index == 1) {
            SkiaRender.roundRect(canvas, box.x, box.y, box.w, box.h, radius, MonolithTheme.SURFACE_ALT);
        }
        if (hover > 0.01F) {
            SkiaRender.roundRect(canvas, box.x, box.y, box.w, box.h, radius,
                    SkiaRender.alpha(primary ? 0x25FFFFFF : MonolithTheme.HOVER, hover));
        }
        if (button.isFocused()) {
            outline(canvas, box, primary ? MonolithTheme.ACCENT_DARK : MonolithTheme.ACCENT);
        }

        SkiaFont font = primary ? MonolithTheme.semibold(11.5F) : MonolithTheme.medium(index == 1 ? 11F : 9.4F);
        if (index < 2) {
            float cy = box.y + box.h * 0.5F;
            font.drawStringCenteredY(canvas, button.getMessage().getString(), box.x + 12F, cy, text, false);
            float end = box.x + box.w - 12F;
            int arrow = primary ? MonolithTheme.ACCENT_DARK : MonolithTheme.SUBTLE;
            SkiaRender.line(canvas, end - 2.4F, cy - 2.6F, end, cy, 1F, arrow);
            SkiaRender.line(canvas, end, cy, end - 2.4F, cy + 2.6F, 1F, arrow);
        } else {
            centered(canvas, box, font, button.getMessage().getString(), MonolithTheme.MUTED);
        }
    }

    private static void drawChip(Canvas canvas, int index, Button button, float mouseX, float mouseY) {
        Box box = BOXES[index];
        boolean active = button.isMouseOver(mouseX, mouseY) || button.isFocused();
        if (active) SkiaRender.roundRect(canvas, box.x, box.y, box.w, box.h, 5F, MonolithTheme.SURFACE_ALT);
        if (button.isFocused()) outline(canvas, box, MonolithTheme.ACCENT);
        centered(canvas, box, MonolithTheme.medium(8.8F), button.getMessage().getString(),
                active ? MonolithTheme.TEXT : MonolithTheme.MUTED);
    }

    private static void centered(Canvas canvas, Box box, SkiaFont font, String text, int color) {
        String label = MonolithTheme.fit(font, text, box.w - 14F);
        font.drawStringCenteredY(canvas, label, box.x + (box.w - font.getStringWidth(label)) * 0.5F,
                box.y + box.h * 0.5F, color, false);
    }

    private static void outline(Canvas canvas, Box box, int color) {
        SkiaRender.roundRectOutline(canvas, box.x + 0.4F, box.y + 0.4F, box.w - 0.8F, box.h - 0.8F,
                4.6F, 0.8F, color);
    }

    private MonolithMenuRenderer() {}
}
