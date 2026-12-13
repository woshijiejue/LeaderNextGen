package cn.leader.ui.menu;

import cn.leader.Client;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.components.Button;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Picture;
import org.jetbrains.skija.Shader;

import java.util.List;

final class TerrainMenuRenderer implements AutoCloseable {
    private static final float HEIGHT = 310F;
    private static final float LEFT = 22F;
    private static final float ACTION_WIDTH = 172F;
    private static final float ACTION_HEIGHT = 25F;
    private static final float ACTION_TOP = 99F;
    private static final float ACTION_STEP = 30F;
    private Picture landscape;

    record Layout(float x, float y, float width, float scale, boolean compact) {
        void placeAction(Button button, int index) {
            float half = (ACTION_WIDTH - 8F) / 2F;
            place(button, LEFT + (index == 4 ? half + 8F : 0F), ACTION_TOP + Math.min(index, 3) * ACTION_STEP,
                    index < 3 ? ACTION_WIDTH : half, ACTION_HEIGHT);
        }

        void placeTheme(Button button) {
            place(button, LEFT, 225F, ACTION_WIDTH, 23F);
        }

        void placeAccount(Button button) {
            place(button, LEFT, 253F, ACTION_WIDTH, 23F);
        }

        private void place(Button button, float left, float top, float width, float height) {
            button.setRectangle(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)),
                    Math.round(x + left * scale), Math.round(y + top * scale));
        }
    }

    static Layout layout(int width, int height) {
        boolean compact = width < height * 1.52F;
        float designWidth = compact ? 318F : 650F;
        float margin = Math.min(20F, Math.min(width, height) * 0.045F);
        float scale = Math.max(0.01F, Math.min(1F,
                Math.min((width - 2 * margin) / designWidth, (height - 2 * margin) / HEIGHT)));
        return new Layout((width - designWidth * scale) / 2, (height - HEIGHT * scale) / 2,
                designWidth, scale, compact);
    }

    void render(Canvas canvas, int width, int height, Layout layout, List<Button> actions, Button theme, Button account,
                String themeName, float[] hover, float mouseX, float mouseY, float driftX, float driftY) {
        SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0, 0xFF101A23, 0xFF1A2D37);
        canvas.save();
        try {
            canvas.translate(layout.x(), layout.y());
            canvas.scale(layout.scale(), layout.scale());
            drawScenery(canvas, layout.compact(), driftX, driftY);
            if (layout.compact()) {
                float left = -layout.x() / layout.scale();
                float top = -layout.y() / layout.scale();
                float bottom = top + height / layout.scale();
                SkiaRender.horizontalGradient(canvas, left, top, layout.width() - left, height / layout.scale(), 0,
                        0xF0101A23, 0x00101A23);
                SkiaRender.verticalGradient(canvas, left, 92, width / layout.scale(), bottom - 92,
                        0, 0x00101A23, 0xE2101A23);
            }

            TerrainTheme.mark(canvas, LEFT, 52, 14);
            Fonts.semibold(29).drawStringCenteredY(canvas, "Leader NextGen", LEFT + 22, 59, TerrainTheme.TEXT, false);
            TerrainTheme.mono(10).drawStringCenteredY(canvas, "Minecraft " + Client.minecraftVersion,
                    LEFT + 22, 80, TerrainTheme.MUTED, false);
            for (int i = 0; i < actions.size(); i++) drawAction(canvas, layout, actions.get(i), i, hover[i]);
            drawTheme(canvas, layout, theme, themeName, mouseX, mouseY);
            drawAction(canvas, layout, account, actions.size(), account.isMouseOver(mouseX, mouseY) ? 1 : 0);
        } finally {
            canvas.restore();
        }
    }

    private void drawScenery(Canvas canvas, boolean compact, float driftX, float driftY) {
        float x = compact ? 241F : 439F;
        float y = compact ? 83F : 109F;
        float sunX = x + (compact ? 21F : 75F);
        float sunY = compact ? 45F : 56F;
        float glow = compact ? 100F : 182F;
        try (Shader haze = Shader.makeRadialGradient(sunX, sunY + 45, glow, new int[]{
                0x365D8D91, 0x183B6374, 0x003B6374}); Paint paint = new Paint().setShader(haze)) {
            canvas.drawCircle(sunX, sunY + 45, glow, paint);
        }
        SkiaRender.circle(canvas, sunX, sunY, compact ? 9 : 15, 0xD6BDD1C4);
        if (landscape == null) landscape = TerrainLandscape.record();
        canvas.save();
        try {
            canvas.translate(x + driftX * 0.5F, y + driftY * 0.5F);
            float sceneScale = compact ? 0.52F : 0.69F;
            canvas.scale(sceneScale, sceneScale);
            canvas.drawPicture(landscape);
        } finally {
            canvas.restore();
        }
    }

    private static void drawAction(Canvas canvas, Layout layout, Button button, int index, float hover) {
        float scale = layout.scale();
        float x = (button.getX() - layout.x()) / scale;
        float y = (button.getY() - layout.y()) / scale;
        float w = button.getWidth() / scale;
        float h = button.getHeight() / scale;
        boolean primary = index == 0;
        int fg = primary ? TerrainTheme.ACCENT : TerrainTheme.TEXT;
        float center = y + h / 2;
        float fill = primary ? 0.48F + hover * 0.28F : hover * 0.52F;
        if (fill > 0.01F) SkiaRender.roundRect(canvas, x, y, w, h, 3, SkiaRender.alpha(TerrainTheme.HOVER, fill));
        if (primary) SkiaRender.rect(canvas, x, center - 5, 1, 10, TerrainTheme.ACCENT);
        if (index == 1 || index == 2) SkiaRender.line(canvas, x + 9, y + h, x + w - 8, y + h, 0.6F, TerrainTheme.RULE);
        if (button.isFocused()) SkiaRender.roundRectOutline(canvas, x, y, w, h, 3, 0.8F, TerrainTheme.ACCENT);

        SkiaFont label = primary ? Fonts.semibold(12.5F) : Fonts.medium(12.5F);
        String text = button.getMessage().getString();
        float textX = index < 3 ? x + 9 : x + (w - label.getStringWidth(text)) / 2;
        label.drawStringCenteredY(canvas, text, textX, center, fg, false);
        if (index < 3) {
            float arrow = x + w - 11 + hover;
            int arrowColor = primary ? fg : TerrainTheme.MUTED;
            SkiaRender.line(canvas, arrow - 2.5F, center - 2.5F, arrow, center, 0.8F, arrowColor);
            SkiaRender.line(canvas, arrow, center, arrow - 2.5F, center + 2.5F, 0.8F, arrowColor);
        }
    }

    private static void drawTheme(Canvas canvas, Layout layout, Button button, String themeName, float mouseX, float mouseY) {
        float scale = layout.scale();
        float x = (button.getX() - layout.x()) / scale;
        float y = (button.getY() - layout.y()) / scale;
        float w = button.getWidth() / scale;
        float h = button.getHeight() / scale;
        float center = y + h / 2;
        boolean highlighted = button.isFocused() || button.isMouseOver(mouseX, mouseY);
        if (highlighted) SkiaRender.roundRect(canvas, x, y, w, h, 3, TerrainTheme.SURFACE);
        SkiaRender.line(canvas, x, y, x + w, y, 0.6F, TerrainTheme.RULE);
        if (button.isFocused()) SkiaRender.roundRectOutline(canvas, x, y, w, h, 3, 0.8F, TerrainTheme.ACCENT);
        Fonts.medium(10).drawStringCenteredY(canvas, "主题", x + 7, center, TerrainTheme.MUTED, false);
        SkiaFont font = TerrainTheme.mono(10);
        font.drawStringCenteredY(canvas, themeName, x + w - 19 - font.getStringWidth(themeName), center,
                TerrainTheme.TEXT, false);
        SkiaRender.line(canvas, x + w - 12, center - 2.5F, x + w - 9.5F, center, 1, TerrainTheme.ACCENT);
        SkiaRender.line(canvas, x + w - 9.5F, center, x + w - 12, center + 2.5F, 1, TerrainTheme.ACCENT);
    }

    @Override
    public void close() {
        if (landscape != null) {
            landscape.close();
            landscape = null;
        }
    }
}
