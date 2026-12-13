package cn.leader.ui.hud;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.misc.MouseUtil;
import org.jetbrains.skija.Canvas;
import com.mojang.blaze3d.platform.Window;

public abstract class Drag extends Module {
    private final EasingAnimation xAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 300);
    private final EasingAnimation yAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 300);
    public float percentX;
    public float percentY;
    private float lastMouseX;
    private float lastMouseY;
    protected float renderX;
    protected float renderY;
    public float width;
    public float height;
    private float drawingScale = 1F;

    public boolean dragging;

    public Drag(String name) {
        super(name, Category.Visual);
        this.width = 100;
        this.height = 100;
    }

    public void updatePos() {
        Window window = mc.getWindow();
        float scaledWidth = (float) window.getGuiScaledWidth();
        float scaledHeight = (float) window.getGuiScaledHeight();

        float targetX = this.percentX * scaledWidth;
        float targetY = this.percentY * scaledHeight;

        if (this.dragging) {
            this.xAnimation.setValue(targetX);
            this.yAnimation.setValue(targetY);
        } else {
            this.xAnimation.run(targetX);
            this.yAnimation.run(targetY);
        }

        this.renderX = (float) this.xAnimation.getValue();
        this.renderY = (float) this.yAnimation.getValue();
    }

    public float getRenderX() {
        return this.renderX;
    }

    public float getRenderY() {
        return this.renderY;
    }

    public boolean isRightAnchored() {
        return false;
    }

    public boolean positionLocked() {
        return false;
    }

    protected void moveHorizontal(float delta, float widthFraction) {
        percentX += delta;
    }

    protected float horizontalAnchor() {
        return isRightAnchored() ? 1F : 0F;
    }

    protected float verticalAnchor() {
        return 0F;
    }

    public final float getLeft() {
        return renderX - width * horizontalAnchor();
    }

    public final float getTop() {
        return renderY - height * verticalAnchor();
    }

    protected final void fitToScreen() {
        float left = Math.clamp(getLeft(), 0F, Math.max(0F, screenWidth() - width));
        float top = Math.clamp(getTop(), 0F, Math.max(0F, screenHeight() - height));
        renderX = left + width * horizontalAnchor();
        renderY = top + height * verticalAnchor();
    }

    protected final float screenWidth() {
        return mc.getWindow().getGuiScaledWidth() / drawingScale;
    }

    protected final float screenHeight() {
        return mc.getWindow().getGuiScaledHeight() / drawingScale;
    }

    protected final float drawingScale() {
        return drawingScale;
    }

    /** Draw in design units, then restore GUI-space coordinates for dragging and hit testing. */
    public final void renderAtScale(Canvas canvas, float scale) {
        if (scale == 1F) {
            render(canvas);
            return;
        }
        canvas.save();
        drawingScale = scale;
        renderX /= scale;
        renderY /= scale;
        width /= scale;
        height /= scale;
        try {
            canvas.scale(scale, scale);
            render(canvas);
        } finally {
            renderX *= scale;
            renderY *= scale;
            width *= scale;
            height *= scale;
            drawingScale = 1F;
            canvas.restore();
        }
    }

    public final void onChatGUI(double mouseX, double mouseY, boolean dragAllowed) {
        if (positionLocked()) {
            dragging = false;
            return;
        }
        this.updatePos();

        float currentMouseX = (float) mouseX;
        float currentMouseY = (float) mouseY;

        if (!dragAllowed) {
            this.dragging = false;
        }

        if (dragAllowed && !this.dragging && this.isHovered(currentMouseX, currentMouseY)) {
            this.dragging = true;
            this.lastMouseX = currentMouseX;
            this.lastMouseY = currentMouseY;
        }

        if (this.dragging) {
            Window window = mc.getWindow();
            float scaledWidth = (float) window.getGuiScaledWidth();
            float scaledHeight = (float) window.getGuiScaledHeight();
            float deltaPercentX = ((float)mouseX - this.lastMouseX) / scaledWidth;
            float deltaPercentY = ((float)mouseY - this.lastMouseY) / scaledHeight;

            float xFraction = Math.min(1F, width / scaledWidth);
            float yFraction = Math.min(1F, height / scaledHeight);
            moveHorizontal(deltaPercentX, xFraction);
            this.percentY += deltaPercentY;
            this.percentX = Math.clamp(this.percentX, xFraction * horizontalAnchor(),
                    1F - xFraction * (1F - horizontalAnchor()));
            this.percentY = Math.clamp(this.percentY, yFraction * verticalAnchor(),
                    1F - yFraction * (1F - verticalAnchor()));
            this.lastMouseX = (float)mouseX;
            this.lastMouseY = (float)mouseY;
            this.updatePos();
        }
    }

    protected boolean isHovered(float mouseX, float mouseY) {
        if (width <= 0F || height <= 0F) return false;
        return MouseUtil.isHovered(mouseX, mouseY, getLeft(), getTop(), width, height);
    }

    public abstract void render(Canvas canvas);
}
