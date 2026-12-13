package cn.leader.ui.music;

import com.google.zxing.common.BitMatrix;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.net.URI;

final class MusicAccountScreen extends MusicPage {
    private Font type;
    private static final Identifier CODE = Identifier.fromNamespaceAndPath("leadernextgen", "music/account_qr");
    private final MusicScreen parent;
    private BitMatrix uploaded;
    private Button action;
    private Button resume;
    private Button qrMode;
    private Button webLogin;
    private URI openedVerification;
    private boolean opened;

    MusicAccountScreen(MusicScreen parent) {
        super(Component.literal("网易云账号"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        type = MusicFont.from(font);
        if (!opened) {
            opened = true;
            CloudAccount.open();
        }
        int y = bottom() - 28;
        int gap = 4;
        int left = width / 2 - halfWidth() + 10;
        int buttonWidth = (halfWidth() * 2 - 20 - gap * 2) / 3;
        action = addRenderableWidget(new AccountButton("重新获取", left, y, buttonWidth, this::accountAction));
        webLogin = addRenderableWidget(new AccountButton("官网登录", left + buttonWidth + gap, y, buttonWidth,
                CloudAccount::openWebLogin));
        qrMode = addRenderableWidget(new AccountButton(qrModeLabel(), width / 2 + 4, top() + 8, 91,
                () -> {
                    openedVerification = null;
                    CloudAccount.switchQrType();
                }));
        resume = addRenderableWidget(new AccountButton("验证完成，继续登录", width / 2 - 74,
                (top() + bottom()) / 2 + 10, 148, this::verificationAction));
        var back = addRenderableWidget(new AccountButton("返回", left + 2 * (buttonWidth + gap), y, buttonWidth, this::onClose));
        setInitialFocus(back);
        tick();
    }

    private void accountAction() {
        var verification = CloudAccount.verification();
        if (verification.required() && verification.page() != null) {
            openedVerification = verification.page();
            Util.getPlatform().openUri(openedVerification);
        } else if (verification.required()) {
            if (NetEaseWebLogin.available()) CloudAccount.open();
            else Util.getPlatform().openUri(CloudAccount.OFFICIAL_LOGIN);
        } else {
            openedVerification = null;
            if (CloudAccount.signedIn()) CloudAccount.logout();
            else CloudAccount.open();
        }
    }

    private void verificationAction() {
        var verification = CloudAccount.verification();
        if (verification.required() && verification.page() != null
                && verification.page().equals(openedVerification)) CloudAccount.resumeVerification();
    }

    private int top() { return Math.max(3, (height - 236) / 2); }
    private int bottom() { return height - top(); }
    private int halfWidth() { return Math.min(111, width / 2 - 5); }

    private static String qrModeLabel() {
        return CloudAccount.qrTypeLabel();
    }

    @Override
    public void tick() {
        super.tick();
        boolean signed = CloudAccount.signedIn();
        var verification = CloudAccount.verification();
        if (!verification.required()) openedVerification = null;
        boolean canVerify = verification.page() != null;
        boolean canWebLogin = NetEaseWebLogin.available();
        String buttonLabel = signed ? "退出登录" : canVerify ? "网易验证"
                : verification.required() && !canWebLogin ? "打开官网" : "重新扫码";
        if (!buttonLabel.equals(action.getMessage().getString())) action.setMessage(Component.literal(buttonLabel));
        action.active = !CloudAccount.webLoginPending && (signed || canVerify || !CloudAccount.polling || CloudAccount.qr != null);
        webLogin.visible = !signed && canWebLogin;
        webLogin.active = !CloudAccount.webLoginPending;
        qrMode.visible = !signed;
        String modeLabel = qrModeLabel();
        if (!modeLabel.equals(qrMode.getMessage().getString())) qrMode.setMessage(Component.literal(modeLabel));
        qrMode.active = !signed && !CloudAccount.webLoginPending;
        resume.visible = canVerify;
        resume.active = canVerify && verification.page().equals(openedVerification);
        BitMatrix current = CloudAccount.qr;
        if (uploaded != current) updateCode(current);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        boolean signed = CloudAccount.signedIn();
        var verification = CloudAccount.verification();
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int center = width / 2;
        int left = center - halfWidth();
        graphics.fill(left + 12, top() + 10, left + 14, top() + 19, 0xFF99DADB);
        MusicFont.heading(graphics, type, title.getString(), left + 20, top() + 8);
        BitMatrix matrix = uploaded;
        if (matrix != null) {
            int available = Math.min(halfWidth() * 2 - 26, bottom() - top() - 81);
            int module = Math.clamp(available / matrix.getWidth(), 1, 4);
            int size = matrix.getWidth() * module;
            int y = (bottom() + top() - size - 25) / 2;
            graphics.outline(center - size / 2 - 2, y - 2, size + 4, size + 4, 0xAC78919C);
            graphics.blit(CODE, center - size / 2, y, center - size / 2 + size, y + size, 0, 1, 0, 1);
        } else if (signed) {
            String name = CloudAccount.nickname.isBlank() ? "网易云音乐账号" : CloudAccount.nickname;
            graphics.centeredText(type, type.plainSubstrByWidth(name, 170), center, (bottom() + top()) / 2 - 8, 0xFFA2E2DE);
        } else if (verification.required()) {
            int middle = (top() + bottom()) / 2;
            graphics.centeredText(type, "网易云要求额外安全验证", center, middle - 17, 0xFFA2E2DE);
            String explanation = verification.page() == null
                    ? "请选择下方的官网登录"
                    : "请在浏览器完成网易验证";
            graphics.centeredText(type, explanation, center, middle - 3, 0xFFBFCFD8);
        }
        String status = signed && CloudAccount.message.isEmpty() ? "已登录" : CloudAccount.message;
        graphics.centeredText(type, type.plainSubstrByWidth(status, 2 * halfWidth() - 20), center, bottom() - 46, 0xFFBFCFD8);
    }

    private void updateCode(BitMatrix matrix) {
        if (uploaded != null) minecraft.getTextureManager().release(CODE);
        uploaded = matrix;
        if (matrix == null) return;
        NativeImage pixels = new NativeImage(matrix.getWidth(), matrix.getHeight(), false);
        for (int row = 0; row < matrix.getHeight(); row++) {
            for (int col = 0; col < matrix.getWidth(); col++) {
                pixels.setPixel(col, row, matrix.get(col, row) ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        minecraft.getTextureManager().register(CODE, new DynamicTexture(() -> "NetEase sign-in", pixels));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        int left = width / 2 - halfWidth();
        int right = width / 2 + halfWidth();
        graphics.fill(left + 3, top() + 4, right + 3, bottom() + 4, 0x64101926);
        graphics.fillGradient(left, top(), right, bottom(), 0xF31E303F, 0xFA15232F);
        graphics.outline(left, top(), right - left, bottom() - top(), 0x99718E9E);
        graphics.horizontalLine(left + 12, right - 12, top() + 27, 0x44688794);
        graphics.horizontalLine(left + 12, right - 12, bottom() - 34, 0x44688794);
    }

    private final class AccountButton extends Button {
        AccountButton(String label, int x, int y, int width, Runnable pressed) {
            super(x, y, width, 19, Component.literal(label), button -> pressed.run(), DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int x = getX(), y = getY();
            boolean lit = active && isHoveredOrFocused();
            graphics.fill(x, y, x + getWidth(), y + getHeight(), lit ? 0xCA4F6D7F : 0x80354D5B);
            if (isFocused()) graphics.outline(x, y, getWidth(), getHeight(), 0xFF99DADB);
            graphics.text(type, getMessage(), x + (getWidth() - type.width(getMessage())) / 2,
                    y + (getHeight() - type.lineHeight) / 2, active ? 0xFFF1F5F5 : 0xFF95A4AE, false);
        }
    }

    @Override
    public void removed() {
        opened = false;
        openedVerification = null;
        CloudAccount.cancel();
        updateCode(null);
        super.removed();
    }

    @Override
    public void onClose() { minecraft.setScreenAndShow(parent); }
}
