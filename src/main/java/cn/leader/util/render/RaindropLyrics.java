package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.visual.HUD;
import cn.leader.module.impl.visual.MusicOverlay;
import cn.leader.ui.music.CloudMusic;
import cn.leader.util.IMinecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class RaindropLyrics implements IMinecraft {
    public static final FontDescription FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("leadernextgen", "raindrop"));
    private static CachedLine current = new CachedLine("", List.of());
    private static CachedLine previous = current;

    public static void submit(LevelRenderContext context) {
        if (!RaindropTheme.active() || mc.player == null || mc.gui.hud.isHidden()
                || mc.getCameraEntity() != mc.player || mc.player.isSpectator()) return;
        var manager = Client.instance.getModuleManager();
        var hud = manager.getModule(HUD.class);
        var camera = context.levelState().cameraRenderState;
        if (!hud.isEnabled() || !camera.initialized) return;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 center = mc.player.getPosition(partial).subtract(camera.pos);
        if (hud.ownNameTag.getValue() && !mc.options.getCameraType().isFirstPerson() && !mc.player.isSleeping()) {
            submitPlayerLabel(context, center);
        }
        if (!RaindropTheme.worldLyrics() || !manager.getModule(MusicOverlay.class).isEnabled()) return;
        var frame = CloudMusic.lyricFrame();
        if (frame.current().isBlank() && (frame.previous().isBlank() || frame.transition() >= 1F)) return;

        CachedLine old = current;
        current = cache(frame.current(), current);
        previous = cache(frame.previous(), frame.previous().equals(old.text()) ? old : previous);
        float time = (mc.player.tickCount + partial) / 20F;
        float height = mc.player.getEyeHeight() + 0.20F;
        float t = frame.transition();
        submitLine(context, previous, center, time, height + 0.18F * t, 1F - t);
        submitLine(context, current, center, time, height - 0.18F * (1F - t), t);
    }

    private static void submitPlayerLabel(LevelRenderContext context, Vec3 center) {
        var camera = context.levelState().cameraRenderState;
        Vec3 anchor = center.add(0, mc.player.getBbHeight() + 0.32D, 0);
        var view = camera.viewRotationMatrix;
        float depth = -(float) (view.m02() * anchor.x + view.m12() * anchor.y + view.m22() * anchor.z);
        if (depth < 0.8F) return;
        int health = Math.max(0, Math.round(mc.player.getHealth()));
        float fraction = health / Math.max(1F, mc.player.getMaxHealth());
        int hpColor = fraction > 0.6F ? 0x76FF83 : fraction > 0.3F ? 0xFFCE64 : 0xFF7B73;
        String direction = mc.player.getDirection().name().substring(0, 1);
        var label = Component.literal(mc.player.getName().getString())
                .withStyle(style -> style.withFont(FONT))
                .append(Component.literal(" " + health).withColor(hpColor))
                .append(Component.literal(" " + direction).withColor(0xFFE572)).getVisualOrderText();
        float scale = 0.0028F * depth / Math.max(0.1F, Math.abs(camera.projectionMatrix.m11()));
        var pose = context.poseStack();
        pose.pushPose();
        try {
            pose.translate(anchor.x, anchor.y, anchor.z);
            pose.mulPose(camera.orientation);
            pose.scale(scale, -scale, scale);
            context.submitNodeCollector().submitText(pose, -mc.font.width(label) * 0.5F, -4F, label, false,
                    Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, 0xFFF2F8FF, 0x3A172438, 0);
        } finally {
            pose.popPose();
        }
    }

    private static void submitLine(LevelRenderContext context, CachedLine line, Vec3 center, float time,
                                   float height, float opacity) {
        if (opacity < 0.025F || line.phrases().isEmpty()) return;
        PoseStack pose = context.poseStack();
        var camera = context.levelState().cameraRenderState;
        var view = camera.viewRotationMatrix;
        var projection = camera.projectionMatrix;
        int count = line.phrases().size();
        int slots = count >= 5 ? count : count == 3 ? 6 : count == 4 ? 8 : 4;
        float angleOffset = Math.floorMod(line.text().hashCode(), 360) * (float) Math.PI / 180F;
        for (int slot = 0; slot < slots; slot++) {
            var phrase = line.phrases().get(slot % count);
            float angle = angleOffset + slot * ((float) Math.PI * 2F / slots) + time * 0.17F;
            float radius = 4.95F + (slot % 2) * 0.9F;
            double x = center.x + Math.cos(angle) * radius;
            double z = center.z + Math.sin(angle) * radius;
            double y = center.y + height + Math.sin(time * 1.05F + slot * 1.7F) * 0.24F;
            // Use camera-space depth, not radial distance. A side-on pass can otherwise fill the viewport.
            float depth = -(float) (view.m02() * x + view.m12() * y + view.m22() * z);
            if (depth <= 1.15F) continue;
            float width = mc.font.width(phrase);
            float scale = RaindropTextLayout.scale(depth, projection.m00(), projection.m11(), width);
            float alpha = opacity * Math.clamp((depth - 1.15F) / 0.85F, 0F, 1F);
            if (scale <= 0F || alpha < 0.025F) continue;

            pose.pushPose();
            try {
                pose.translate(x, y, z);
                pose.mulPose(camera.orientation);
                pose.mulPose(Axis.ZP.rotationDegrees((float) Math.sin(angle) * 3.6F));
                pose.scale(scale, -scale, scale);
                context.submitNodeCollector().submitText(pose, -width * 0.5F, -4F, phrase, false, Font.DisplayMode.NORMAL,
                        LightCoordsUtil.FULL_BRIGHT, SkiaRender.alpha(0xFFF7FCFF, alpha), 0, 0);
            } finally {
                pose.popPose();
            }
        }
    }

    private static CachedLine cache(String text, CachedLine cached) {
        if (text.equals(cached.text())) return cached;
        return new CachedLine(text, RaindropTextLayout.split(text).stream()
                .map(value -> styled(Component.literal(value)).getVisualOrderText()).toList());
    }

    public static Component styled(Component text) {
        return text.copy().withStyle(style -> style.withFont(FONT));
    }

    private record CachedLine(String text, List<FormattedCharSequence> phrases) {}

    private RaindropLyrics() {}
}
