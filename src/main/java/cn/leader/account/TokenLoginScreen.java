package cn.leader.account;

import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;

public final class TokenLoginScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final Screen parent;
    private boolean refresh;
    private String status = "";
    private String clientId = System.getProperty("leadernextgen.microsoftClientId", "");
    private Thread worker;
    private Button access;
    private Button refreshToken;
    private EditBox application;
    private Button submit;
    private int panelWidth;
    private int left;
    private int top;

    public TokenLoginScreen(Screen parent) {
        super(Component.literal("Minecraft 账号"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 12, 320);
        left = (width - panelWidth) / 2;
        top = Math.max(3, (height - 164) / 2);
        int column = (panelWidth - 29) / 2;
        access = button("Access Token", left + 12, top + 43, column, () -> select(false));
        refreshToken = button("Refresh Token", left + 17 + column, top + 43, column, () -> select(true));
        application = addRenderableWidget(new EditBox(font, left + 12, top + 81, panelWidth - 24, 19,
                Component.literal("Microsoft Client ID")));
        application.setMaxLength(36);
        application.setValue(clientId);
        application.setResponder(value -> clientId = value);
        application.setHint(Component.literal("请输入 Microsoft Client ID"));
        submit = button("粘贴并切换", left + 12, top + 132, column, this::signIn);
        var back = button("返回主菜单", left + 17 + column, top + 132, column, this::onClose);
        if (status.isEmpty()) status = PendingMinecraftSession.startupMessage();
        setInitialFocus(back);
        updateWidgets();
    }

    private Button button(String label, int x, int y, int width, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(label), ignored -> click.run())
                .bounds(x, y, width, 20).build());
    }

    private void select(boolean useRefreshToken) {
        refresh = useRefreshToken;
        updateWidgets();
        setFocused(refresh ? application : submit);
    }

    private void updateWidgets() {
        boolean ready = worker == null;
        boolean available = ((MinecraftSessionSwitcher) minecraft).leader$canSwitchAccount();
        access.active = ready && refresh;
        refreshToken.active = ready && !refresh;
        application.visible = refresh;
        application.active = ready && available;
        submit.active = ready && available;
    }

    private void signIn() {
        if (!submit.active) return;
        String token = minecraft.keyboardHandler.getClipboard().strip();
        String id = clientId.strip();
        boolean useRefreshToken = refresh;
        status = "正在验证令牌和联机权限…";
        worker = Thread.ofVirtual().name("Leader Minecraft login").start(() -> {
            var request = Thread.currentThread();
            try {
                var profile = useRefreshToken
                        ? MinecraftTokenAuth.withRefreshToken(token, id) : MinecraftTokenAuth.withAccessToken(token);
                var authentication = ((MinecraftSessionSwitcher) minecraft).leader$authenticationService();
                var session = MinecraftAccountSession.prepare(authentication, minecraft.services().sessionService(), profile);
                minecraft.execute(() -> complete(request, session, ""));
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (MinecraftTokenAuth.Rejected failure) {
                minecraft.execute(() -> complete(request, null, failure.getMessage()));
            } catch (IOException failure) {
                String message = switch (failure) {
                    case HttpTimeoutException ignored -> "连接登录服务超时，请稍后重试";
                    case SSLException ignored -> "无法建立登录服务的安全连接";
                    case ConnectException ignored -> "无法连接登录服务，请检查网络";
                    default -> "登录服务连接中断，请重试";
                };
                minecraft.execute(() -> complete(request, null, message));
            } catch (JsonParseException | IllegalStateException failure) {
                minecraft.execute(() -> complete(request, null, "登录服务返回了无法读取的资料"));
            } catch (RuntimeException failure) {
                minecraft.execute(() -> complete(request, null, "令牌验证失败（" + failure.getClass().getSimpleName() + "）"));
            }
        });
        updateWidgets();
    }

    private void complete(Thread request, MinecraftAccountSession session, String failure) {
        if (worker != request) return;
        worker = null;
        status = failure;
        boolean switched = false;
        if (session != null) {
            try {
                switched = ((MinecraftSessionSwitcher) minecraft).leader$switchAccount(session);
                status = switched
                        ? "已切换至 " + session.user().getName()
                        : "请在断开游戏连接后切换账号";
            } catch (RuntimeException | LinkageError error) {
                status = "账号已验证，切换会话失败（" + error.getClass().getSimpleName() + "）";
            }
        }
        if (!switched) LOGGER.info("Minecraft Token Login: {}", status);
        updateWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fillGradient(left, top, left + panelWidth, top + 164, 0xFF263A48, 0xFF16242F);
        graphics.outline(left, top, panelWidth, 164, 0xFF476575);
        graphics.text(font, title, left + 12, top + 10, 0xFFD6F3EF, false);
        graphics.text(font, "当前账号  " + minecraft.getUser().getName(), left + 12, top + 25, 0xFFB7C8D4, false);
        if (!refresh) {
            line(graphics, "将 Minecraft Java 版 Access Token 复制到剪贴板", top + 85);
        } else {
            line(graphics, "复制 Refresh Token，并填写签发它的应用 ID", top + 67);
        }
        if (minecraft.isOfflineDeveloperMode()) {
            line(graphics, "离线开发模式无法切换至在线账号", top + 112);
        } else if (!status.isEmpty()) {
            line(graphics, status, top + 112);
        }
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void line(GuiGraphicsExtractor graphics, String text, int y) {
        var lines = font.split(Component.literal(text), panelWidth - 24);
        int limit = y == top + 112 ? Math.min(2, lines.size()) : Math.min(1, lines.size());
        for (int i = 0; i < limit; i++) {
            graphics.text(font, lines.get(i), left + 12, y + i * font.lineHeight, 0xFFD6F3EF, false);
        }
    }

    @Override
    public void removed() {
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        super.removed();
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }
}
