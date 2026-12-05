package cn.leader.ui.menu;

import cn.leader.module.impl.client.ClientSetting;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import org.jetbrains.skija.Canvas;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class BailuMenuScreen extends Screen implements IMinecraft {
    private final List<Button> buttons = new ArrayList<>();
    private final float[] hover = new float[GlassMenuRenderer.LABELS.length];
    private final TerrainMenuRenderer terrainRenderer = new TerrainMenuRenderer();
    private ClientSetting setting;
    private Button styleButton;
    private GlassMenuRenderer.Layout layout;
    private TerrainMenuRenderer.Layout terrainLayout;
    private long openedAt;
    private long lastFrameNanos;
    private float smoothMouseX;
    private float smoothMouseY;

    public BailuMenuScreen() {
        super(Component.literal("Leader NextGen"));
    }

    @Override
    protected void init() {
        openedAt = System.nanoTime();
        lastFrameNanos = 0L;
        smoothMouseX = smoothMouseY = 0;
        buttons.clear();
        Runnable[] actions = {
                () -> mc.setScreenAndShow(new SelectWorldScreen(this)),
                () -> mc.setScreenAndShow(new JoinMultiplayerScreen(this)),
                () -> mc.setScreenAndShow(new LegacyPackScreen(this)),
                () -> mc.setScreenAndShow(new OptionsScreen(this, mc.options, true)),
                mc::stop
        };
        for (int i = 0; i < actions.length; i++) {
            Runnable action = actions[i];
            String label = GlassMenuRenderer.LABELS[i];
            buttons.add(addRenderableWidget(Button.builder(Component.literal(label), button -> action.run())
                    .build()));
        }
        setting = instance.getModuleManager().getModule(ClientSetting.class);
        styleButton = addRenderableWidget(Button.builder(styleLabel(setting), button -> {
            String[] styles = setting.style.getModes();
            int current = Arrays.asList(styles).indexOf(setting.style.getValue());
            setting.style.setValue(styles[(current + 1) % styles.length]);
            positionWidgets();
            instance.getConfigManager().saveAll();
        }).build());
        positionWidgets();
    }

    private void positionWidgets() {
        styleButton.setMessage(styleLabel(setting));
        Arrays.fill(hover, 0);
        if (setting.style.is(TerrainTheme.NAME)) {
            terrainLayout = TerrainMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) terrainLayout.placeAction(buttons.get(i), i);
            terrainLayout.placeTheme(styleButton);
        } else {
            terrainLayout = null;
            layout = GlassMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).setRectangle(layout.buttonWidth(i), layout.buttonHeight(), layout.buttonX(i), layout.buttonY(i));
            }
            styleButton.setRectangle(Math.round(140 * layout.scale()), Math.round(19 * layout.scale()),
                    Math.round(layout.x() + 22 * layout.scale()), Math.round(layout.y() + 44 * layout.scale()));
        }
    }

    private static Component styleLabel(ClientSetting setting) {
        return Component.literal("主题  " + setting.style.getValue() + "  ›");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    public void renderSkia(Canvas canvas) {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 1.0F / 60.0F
                : Math.min(0.1F, Math.max(0.0F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        float smoothing = 1.0F - (float) Math.exp(-dt * 10.0F);
        float mouseX = (float) mc.mouseHandler.getScaledXPos(mc.getWindow());
        float mouseY = (float) mc.mouseHandler.getScaledYPos(mc.getWindow());
        smoothMouseX += (mouseX / Math.max(1, width) - 0.5F - smoothMouseX) * smoothing;
        smoothMouseY += (mouseY / Math.max(1, height) - 0.5F - smoothMouseY) * smoothing;
        for (int i = 0; i < buttons.size(); i++) {
            Button button = buttons.get(i);
            boolean highlighted = button.isFocused() || button.isMouseOver(mouseX, mouseY);
            hover[i] += ((highlighted ? 1 : 0) - hover[i]) * smoothing;
        }
        if (terrainLayout != null) {
            terrainRenderer.render(canvas, width, height, terrainLayout, buttons, styleButton, setting.style.getValue(),
                    hover, mouseX, mouseY, smoothMouseX * -12, smoothMouseY * -7);
            return;
        }
        float progress = Math.min(1, Math.max(0.01F, (now - openedAt) / 240_000_000.0F));
        GlassMenuRenderer.render(canvas, width, height, layout, Fonts.semibold(22), Fonts.medium(11),
                smoothMouseX * -8, smoothMouseY * -5, progress, hover);
        float scale = layout.scale();
        canvas.save();
        try {
            canvas.translate(layout.x(), layout.y());
            canvas.scale(scale, scale);
            boolean highlighted = styleButton.isFocused() || styleButton.isMouseOver(mouseX, mouseY);
            Fonts.medium(8.5F).drawStringCenteredY(canvas, styleButton.getMessage().getString(),
                    25, 54, highlighted ? 0xFFFFFFFF : 0xFFD5E5F2, true);
        } finally {
            canvas.restore();
        }
    }

    @Override
    public void removed() {
        terrainRenderer.close();
        super.removed();
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        LegacyPackScreen screen = new LegacyPackScreen(this);
        mc.setScreenAndShow(screen);
        screen.onFilesDrop(paths);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
