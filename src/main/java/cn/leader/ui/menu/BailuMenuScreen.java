package cn.leader.ui.menu;

import cn.leader.account.TokenLoginScreen;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AlertScreen;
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
    private Button accountButton;
    private GlassMenuRenderer.Layout layout;
    private AuroraMenuRenderer.Layout auroraLayout;
    private MonolithMenuRenderer.Layout monolithLayout;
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
        if (openedAt == 0L) openedAt = System.nanoTime();
        lastFrameNanos = 0L;
        smoothMouseX = smoothMouseY = 0;
        buttons.clear();
        Runnable[] actions = {
                () -> mc.setScreenAndShow(new SelectWorldScreen(this)),
                this::openMultiplayer,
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
        accountButton = addRenderableWidget(Button.builder(Component.literal("Minecraft 账号"),
                button -> mc.setScreenAndShow(new TokenLoginScreen(this))).build());
        positionWidgets();
    }

    private void openMultiplayer() {
        if (mc.allowsMultiplayer()) {
            mc.setScreenAndShow(new JoinMultiplayerScreen(this));
            return;
        }
        String key = "title.multiplayer.disabled";
        if (mc.isNameBanned()) {
            key = "title.multiplayer.disabled.banned.name";
        } else {
            var ban = mc.multiplayerBan();
            if (ban != null) key = ban.expires() == null
                    ? "title.multiplayer.disabled.banned.permanent" : "title.multiplayer.disabled.banned.temporary";
        }
        mc.setScreenAndShow(new AlertScreen(() -> mc.setScreenAndShow(this),
                Component.literal("多人游戏"), Component.translatable(key)));
    }

    private void positionWidgets() {
        styleButton.setMessage(styleLabel(setting));
        Arrays.fill(hover, 0);
        monolithLayout = null;
        if (MonolithTheme.active()) {
            terrainLayout = null;
            auroraLayout = null;
            monolithLayout = MonolithMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) monolithLayout.place(buttons.get(i), i);
            monolithLayout.place(styleButton, MonolithMenuRenderer.STYLE);
            monolithLayout.place(accountButton, MonolithMenuRenderer.ACCOUNT);
        } else if (setting.style.is(TerrainTheme.NAME)) {
            auroraLayout = null;
            terrainLayout = TerrainMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) terrainLayout.placeAction(buttons.get(i), i);
            terrainLayout.placeTheme(styleButton);
            terrainLayout.placeAccount(accountButton);
        } else if (AuroraTheme.active()) {
            terrainLayout = null;
            auroraLayout = AuroraMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).setRectangle(auroraLayout.buttonWidth(i), auroraLayout.buttonHeight(),
                        auroraLayout.buttonX(i), auroraLayout.buttonY(i));
            }
            styleButton.setRectangle(auroraLayout.chipWidth(0), auroraLayout.chipHeight(),
                    auroraLayout.chipX(0), auroraLayout.chipY());
            accountButton.setRectangle(auroraLayout.chipWidth(1), auroraLayout.chipHeight(),
                    auroraLayout.chipX(1), auroraLayout.chipY());
        } else {
            terrainLayout = null;
            auroraLayout = null;
            layout = GlassMenuRenderer.layout(width, height);
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).setRectangle(layout.buttonWidth(i), layout.buttonHeight(), layout.buttonX(i), layout.buttonY(i));
            }
            styleButton.setRectangle(Math.round(140 * layout.scale()), Math.round(19 * layout.scale()),
                    Math.round(layout.x() + 22 * layout.scale()), Math.round(layout.y() + 44 * layout.scale()));
            accountButton.setRectangle(Math.round(80 * layout.scale()), Math.round(19 * layout.scale()),
                    Math.round(layout.x() + 176 * layout.scale()), Math.round(layout.y() + 44 * layout.scale()));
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
        if (monolithLayout != null) {
            MonolithMenuRenderer.render(canvas, width, height, monolithLayout, buttons, styleButton, accountButton,
                    hover, mouseX, mouseY);
            return;
        }
        if (terrainLayout != null) {
            terrainRenderer.render(canvas, width, height, terrainLayout, buttons, styleButton, accountButton, setting.style.getValue(),
                    hover, mouseX, mouseY, smoothMouseX * -12, smoothMouseY * -7);
            return;
        }
        if (auroraLayout != null) {
            float progress = Math.min(1F, Math.max(0.001F, (now - openedAt) / 700_000_000.0F));
            int rise = Math.round(AuroraMenuRenderer.rise(progress));
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).setRectangle(auroraLayout.buttonWidth(i), auroraLayout.buttonHeight(),
                        auroraLayout.buttonX(i), auroraLayout.buttonY(i) + rise);
            }
            styleButton.setRectangle(auroraLayout.chipWidth(0), auroraLayout.chipHeight(),
                    auroraLayout.chipX(0), auroraLayout.chipY() + rise);
            accountButton.setRectangle(auroraLayout.chipWidth(1), auroraLayout.chipHeight(),
                    auroraLayout.chipX(1), auroraLayout.chipY() + rise);
            AuroraMenuRenderer.render(canvas, width, height, auroraLayout, smoothMouseX * -10F, smoothMouseY * -6F,
                    progress, hover, mouseX, mouseY,
                    styleButton.getMessage().getString(), accountButton.getMessage().getString());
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
            boolean accountHighlighted = accountButton.isFocused() || accountButton.isMouseOver(mouseX, mouseY);
            var accountFont = Fonts.medium(8.5F);
            String accountLabel = accountButton.getMessage().getString();
            accountFont.drawStringCenteredY(canvas, accountLabel, 255 - accountFont.getStringWidth(accountLabel),
                    54, accountHighlighted ? 0xFFFFFFFF : 0xFFD5E5F2, true);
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
