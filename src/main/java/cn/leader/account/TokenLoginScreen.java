package cn.leader.account;

import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Path;
import java.util.List;

public final class TokenLoginScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private enum Mode { ACCESS, REFRESH, OFFLINE }

    private final Screen parent;
    private Mode mode = Mode.ACCESS;
    private String offlineId = "";
    private List<String> saved;
    private String status = "";
    private String clientId = System.getProperty("leadernextgen.microsoftClientId", "");
    private Thread worker;
    private Button access;
    private Button refreshToken;
    private Button offline;
    private EditBox username;
    private Button random;
    private Button cycle;
    private Button remove;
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
        panelWidth = Math.min(width - 12, 470);
        left = (width - panelWidth) / 2;
        top = Math.max(3, (height - 164) / 2);
        int column = (panelWidth - 29) / 2;
        int tab = (panelWidth - 34) / 3;
        access = button("Access Token", left + 12, top + 43, tab, () -> select(Mode.ACCESS));
        refreshToken = button("Refresh Token", left + 17 + tab, top + 43, tab, () -> select(Mode.REFRESH));
        offline = button("Offline Account", left + 22 + tab * 2, top + 43, panelWidth - 34 - tab * 2,
                () -> select(Mode.OFFLINE));
        application = addRenderableWidget(new EditBox(font, left + 12, top + 81, panelWidth - 24, 19,
                Component.literal("Microsoft Client ID")));
        application.setMaxLength(36);
        application.setValue(clientId);
        application.setResponder(value -> clientId = value);
        application.setHint(Component.literal("请输入 Microsoft Client ID"));
        int action = Math.min(76, (panelWidth - 145) / 3);
        int end = left + panelWidth - 12;
        username = addRenderableWidget(new EditBox(font, left + 12, top + 81, panelWidth - 39 - 3 * action,
                19, Component.literal("离线 ID")));
        // Reject overlong pasted IDs instead of silently switching to a truncated name.
        username.setMaxLength(64);
        username.setHint(Component.literal("输入离线 ID"));
        username.setValue(offlineId);
        random = button("随机 ID", end - 3 * action - 10, top + 81, action, this::randomize);
        cycle = button("已存 ID", end - 2 * action - 5, top + 81, action, this::nextAccount);
        remove = button("移除", end - action, top + 81, action, this::removeAccount);
        username.setResponder(value -> {
            offlineId = value;
            status = "";
            updateWidgets();
        });
        submit = button("粘贴并切换", left + 12, top + 132, column, this::signIn);
        var back = button("返回主菜单", left + 17 + column, top + 132, panelWidth - 29 - column, this::onClose);
        if (status.isEmpty()) status = PendingMinecraftSession.startupMessage();
        setInitialFocus(back);
        updateWidgets();
    }

    private Button button(String label, int x, int y, int width, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(label), ignored -> click.run())
                .bounds(x, y, width, 20).build());
    }

    private void select(Mode selected) {
        mode = selected;
        status = "";
        if (mode == Mode.OFFLINE && saved == null) {
            try {
                saved = OfflineAccount.read(accountsFile());
                if (!saved.isEmpty()) username.setValue(saved.getFirst());
            } catch (IOException | UncheckedIOException failure) {
                saved = List.of();
                status = "无法读取离线账号列表";
            }
        }
        updateWidgets();
        setFocused(switch (mode) {
            case ACCESS -> submit;
            case REFRESH -> application;
            case OFFLINE -> username;
        });
    }

    private void updateWidgets() {
        boolean ready = worker == null;
        boolean local = mode == Mode.OFFLINE;
        boolean available = ((MinecraftSessionSwitcher) minecraft).leader$canSwitchAccount(local);
        access.active = ready && mode != Mode.ACCESS;
        refreshToken.active = ready && mode != Mode.REFRESH;
        offline.active = ready && !local;
        application.visible = mode == Mode.REFRESH;
        application.active = application.visible && ready && available;
        username.visible = random.visible = cycle.visible = remove.visible = local;
        username.active = random.active = ready && local;
        cycle.active = ready && local && !saved.isEmpty();
        remove.active = ready && local && saved.contains(offlineId);
        submit.setMessage(Component.literal(local ? (remove.active ? "切换账号" : "保存并切换") : "粘贴并切换"));
        submit.active = ready && available && (!local || OfflineAccount.valid(offlineId));
    }

    private Path accountsFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("leadernextgen/offline-accounts.txt");
    }

    private void randomize() {
        for (int attempt = 0; attempt < 16; attempt++) {
            String candidate = OfflineAccount.randomId();
            if (candidate.equals(offlineId) || saved.contains(candidate)) continue;
            username.setValue(candidate);
            setFocused(username);
            return;
        }
        status = "未生成新 ID，请重试";
    }

    private void nextAccount() {
        if (saved.isEmpty()) return;
        int index = (saved.indexOf(offlineId) + 1) % saved.size();
        username.setValue(saved.get(index));
        status = "已保存的离线账号  " + (index + 1) + " / " + saved.size();
    }

    private void removeAccount() {
        if (!saved.contains(offlineId)) return;
        try {
            saved = OfflineAccount.update(accountsFile(), offlineId, true);
            username.setValue(saved.isEmpty() ? "" : saved.getFirst());
            status = "已从列表移除，当前会话保持不变";
        } catch (IOException | UncheckedIOException failure) {
            status = "无法更新离线账号列表";
        }
        updateWidgets();
    }

    private void signIn() {
        if (!submit.active) return;
        if (mode == Mode.OFFLINE) {
            var switcher = (MinecraftSessionSwitcher) minecraft;
            try {
                var session = MinecraftAccountSession.offline(switcher.leader$authenticationService(), offlineId);
                if (!switcher.leader$switchAccount(session)) {
                    status = "请在断开游戏连接后切换账号";
                } else {
                    saved = OfflineAccount.update(accountsFile(), offlineId, false);
                    status = "已切换至离线账号 " + offlineId;
                }
            } catch (IOException | UncheckedIOException failure) {
                status = "已切换，但无法保存离线 ID";
            } catch (RuntimeException | LinkageError failure) {
                status = "离线账号切换失败（" + failure.getClass().getSimpleName() + "）";
            }
            updateWidgets();
            return;
        }
        String token = minecraft.keyboardHandler.getClipboard().strip();
        String id = clientId.strip();
        boolean useRefreshToken = mode == Mode.REFRESH;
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
        switch (mode) {
            case ACCESS -> line(graphics, "将 Minecraft Java 版 Access Token 复制到剪贴板", top + 85);
            case REFRESH -> line(graphics, "复制 Refresh Token，并填写签发它的应用 ID", top + 67);
            case OFFLINE -> line(graphics, "离线 ID   3–16 位英文字母、数字或下划线", top + 67);
        }
        if (mode != Mode.OFFLINE && minecraft.isOfflineDeveloperMode()) {
            line(graphics, "离线开发模式无法切换至在线账号", top + 112);
        } else if (!status.isEmpty()) {
            line(graphics, status, top + 112);
        } else if (mode == Mode.OFFLINE) {
            line(graphics, !offlineId.isEmpty() && !OfflineAccount.valid(offlineId)
                    ? "请检查 ID 长度和字符" : "适用于单人世界和允许离线登录的服务器", top + 112);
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
