package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.impl.RenderSkiaEvent;
import cn.leader.module.Module;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.gui.screens.ChatScreen;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.PaintStrokeCap;

import java.util.LinkedHashMap;

public final class Notifications extends Drag {
    private static final int WIDTH = 116;
    private static final int HEIGHT = 26;
    private static final int GAP = 4;
    private static final int MAX_VISIBLE = 4;
    private static final int TRANSITION_MS = 180;

    private final ModeValue style = new ModeValue("Style", "Cold Mist", () -> !TerrainTheme.active(), "Classic", "Cold Mist");
    private final NumberValue duration = new NumberValue("Duration (s)", 2.5F, 1, 6, 0.5F);
    private final LinkedHashMap<Module, Notice> notices = new LinkedHashMap<>();
    private ClientLevel noticeLevel;

    public Notifications() {
        super("Notifications");
        setDescription("Shows recent module switches");
        percentX = 0.98F;
        percentY = 0.955F;
        setHidden(true);
        setEnabled(true);
    }

    public void showToggle(Module module) {
        if (mc.player == null || mc.level == null) return;
        updateLevel();
        long now = System.nanoTime();
        Notice previous = notices.remove(module);
        long start = previous == null || age(now, previous.updatedAt()) >= durationMillis()
                ? now : previous.startedAt();
        notices.put(module, new Notice(module.isEnabled(), start, now));
        while (notices.size() > MAX_VISIBLE) notices.remove(notices.keySet().iterator().next());
    }

    @Override
    public void onDisable() {
        notices.clear();
        noticeLevel = null;
    }

    @EventTarget
    @EventPriority(9)
    public void onHud(RenderSkiaEvent event) {
        if (event.getLayer() == RenderSkiaEvent.Layer.HUD) render(event.getCanvas());
    }

    @Override
    public boolean isRightAnchored() {
        return true;
    }

    @Override
    protected float verticalAnchor() {
        return 1F;
    }

    @Override
    public void render(Canvas canvas) {
        updateLevel();
        if (mc.player == null || mc.gui.hud.isHidden()) return;
        long now = System.nanoTime();
        float durationMs = durationMillis();
        notices.values().removeIf(notice -> age(now, notice.updatedAt()) >= durationMs);
        boolean terrain = TerrainTheme.active();
        boolean cold = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        boolean editing = mc.gui.screen() instanceof ChatScreen;
        width = terrain ? 107F : WIDTH;
        float cardHeight = terrain ? 17F : HEIGHT;
        float gap = terrain ? 3F : GAP;
        int count = notices.isEmpty() && editing ? 1 : notices.size();
        height = count == 0 ? 0F : count * (cardHeight + gap) - gap;
        if (height == 0F) return;

        updatePos();
        var window = mc.getWindow();
        float x = Math.clamp(getLeft(), 0F, Math.max(0F, window.getGuiScaledWidth() - width));
        float bottom = Math.clamp(renderY, Math.min(height, window.getGuiScaledHeight()), window.getGuiScaledHeight());
        if (!editing && ColdMist.sidebarBottom() > bottom - height && ColdMist.sidebarTop() < bottom
                && x + width > ColdMist.sidebarLeft()) {
            x = Math.max(4, Math.min(x, ColdMist.sidebarLeft() - width - gap));
        }
        if (notices.isEmpty()) {
            drawCard(canvas, getName(), true, x, bottom - cardHeight, cardHeight, 1F, cold, terrain, 0.65F);
            return;
        }
        for (var entry : notices.reversed().entrySet()) {
            Notice notice = entry.getValue();
            float elapsed = age(now, notice.updatedAt());
            float enter = Math.clamp(age(now, notice.startedAt()) / TRANSITION_MS, 0F, 1F);
            float exit = Math.clamp((durationMs - elapsed) / TRANSITION_MS, 0F, 1F);
            float enterEase = 1F - (1F - enter) * (1F - enter) * (1F - enter);
            float alpha = Math.min(enterEase, exit);
            if (bottom < cardHeight) break;
            float slide = terrain ? 10F : 21F;
            drawCard(canvas, entry.getKey().getName(), notice.enabled(),
                    x + (1F - alpha) * slide, bottom - cardHeight, cardHeight, alpha, cold, terrain, 1F - elapsed / durationMs);
            bottom -= (cardHeight + gap) * Math.min(enterEase, exit);
        }
    }

    private void drawCard(Canvas canvas, String name, boolean enabled, float x, float y, float cardHeight, float alpha,
                          boolean cold, boolean terrain, float remaining) {
        if (alpha <= 0.015F) return;
        if (terrain) {
            drawTerrainCard(canvas, name, enabled, x, y, cardHeight, alpha, remaining);
            return;
        }
        if (cold) ColdMist.panel(canvas, x, y, WIDTH, HEIGHT, alpha, remaining);
        else SkiaRender.roundRect(canvas, x, y, WIDTH, HEIGHT, 4F, SkiaRender.alpha(0xDA1B2029, alpha));
        int icon = SkiaRender.alpha(enabled ? 0xFFF1F7FF : 0xFFCFDCEC, alpha);
        float centerY = y + HEIGHT / 2F;
        if (enabled) {
            SkiaRender.roundRectOutline(canvas, x + 7, centerY - 5F, 10F, 10F, 5F, 1.25F, icon);
            SkiaRender.circle(canvas, x + 12, centerY, 1.45F, icon);
        } else {
            try (Paint ring = new Paint().setColor(icon).setAntiAlias(true).setStroke(true)
                    .setStrokeWidth(1.25F).setStrokeCap(PaintStrokeCap.ROUND)) {
                canvas.drawArc(x + 7, centerY - 5F, x + 17, centerY + 5F, 12, 106, false, ring);
                canvas.drawArc(x + 7, centerY - 5F, x + 17, centerY + 5F, 192, 106, false, ring);
            }
        }
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, x + 21, y, WIDTH - 26, HEIGHT, 0);
            Fonts.semibold(8.5F).drawStringCenteredY(canvas, name, x + 23, y + 8.5F,
                    SkiaRender.alpha(ColdMist.TEXT, alpha), false);
            Fonts.regular(6.5F).drawStringCenteredY(canvas, enabled ? "Enabled" : "Disabled", x + 23, y + 18,
                    SkiaRender.alpha(ColdMist.SECONDARY, alpha), false);
        } finally {
            canvas.restore();
        }
    }

    private void drawTerrainCard(Canvas canvas, String name, boolean enabled, float x, float y, float cardHeight,
                                 float alpha, float remaining) {
        PanelRenderer.terrainPanel(canvas, x, y, width, cardHeight, alpha);
        int stateColor = SkiaRender.alpha(enabled ? TerrainTheme.ACCENT : TerrainTheme.MUTED, alpha);
        float center = y + cardHeight / 2;
        SkiaRender.line(canvas, x + 5, center - 2.5F, x + 5, center + 2.5F, 0.8F, stateColor);
        if (remaining > 0) {
            SkiaRender.rect(canvas, x + 4, y + cardHeight - 1.5F, (width - 8F) * remaining, 0.5F,
                    SkiaRender.alpha(stateColor, 0.6F));
        }
        var stateFont = Fonts.regular(7F);
        String state = enabled ? "已启用" : "已关闭";
        float stateX = x + width - 5 - stateFont.getStringWidth(state);
        stateFont.drawStringCenteredY(canvas, state, stateX, center, stateColor, true);
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, x + 10, y, stateX - x - 14, cardHeight, 0);
            Fonts.medium(8F).drawStringCenteredY(canvas, name, x + 10, center,
                    SkiaRender.alpha(TerrainTheme.TEXT, alpha), true);
        } finally {
            canvas.restore();
        }
    }

    private void updateLevel() {
        if (noticeLevel == mc.level) return;
        noticeLevel = mc.level;
        notices.clear();
    }

    private float durationMillis() {
        return duration.getValue() * 1000F;
    }

    private static float age(long now, long then) {
        return (now - then) / 1_000_000F;
    }

    private record Notice(boolean enabled, long startedAt, long updatedAt) {
    }
}
