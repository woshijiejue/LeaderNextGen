package cn.leader.module.impl.visual;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.WorldPalette;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

public final class TargetESP extends Module {
    private static final int SEGMENTS = 64;
    private static final float ARC = Mth.TWO_PI * 0.70F;
    private final BoolValue outline = new BoolValue("Silhouette Glow", true);
    private final NumberValue speed = new NumberValue("Orbit Speed", 1F, 0.25F, 2F, 0.05F);
    private final NumberValue opacity = new NumberValue("Opacity", 0.78F, 0.15F, 1F, 0.05F);

    public TargetESP() {
        super("TargetESP", Category.Visual);
        setDescription("A thin silver arc around the current target");
    }

    private LivingEntity currentTarget() {
        if (mc.player == null || mc.level == null) return null;
        LivingEntity target = getModule(KillAura.class).getTarget();
        if (target == null && mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof LivingEntity living) target = living;
        return target == null || target == mc.player || !target.isAlive() || target.level() != mc.level
                ? null : target;
    }

    public boolean shouldOutline(LivingEntity entity) {
        return outline.getValue() && currentTarget() == entity && mc.player.hasLineOfSight(entity);
    }

    public void submit(LevelRenderContext context) {
        LivingEntity target = currentTarget();
        if (target == null) return;

        var camera = context.levelState().cameraRenderState;
        if (camera.cullFrustum != null && !camera.cullFrustum.isVisible(target.getBoundingBox().inflate(0.45))) return;
        float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        var position = target.getPosition(partialTick).subtract(camera.pos);
        double time = (mc.player.tickCount + (double) partialTick) / 20;
        double angle = time * 1.7 * speed.getValue();
        float phase = (float) (angle % Mth.TWO_PI);
        float wave = (float) (angle * 0.35 % Mth.TWO_PI);
        float radius = 0.12F + target.getBbWidth() * 0.66F;
        float height = target.getBbHeight();
        float center = height * (0.28F + 0.04F * Mth.sin(wave));
        float tilt = Math.min(0.12F, height * 0.08F);
        float ribbonWidth = Math.min(0.07F, height * 0.11F);
        float strength = opacity.getValue();
        context.poseStack().pushPose();
        try {
            context.poseStack().translate(position.x, position.y, position.z);
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.debugQuads(),
                    (pose, out) -> drawOrbit(pose, out, phase, wave, radius, center, tilt, ribbonWidth, strength));
        } finally {
            context.poseStack().popPose();
        }
    }

    private static void drawOrbit(PoseStack.Pose pose, VertexConsumer out, float phase, float wave, float radius,
                                  float height, float tilt, float ribbonWidth, float opacity) {
        int fadeColor = WorldPalette.MIST & 0x00FFFFFF;
        for (int index = 0; index < SEGMENTS; index++) {
            float start = index / (float) SEGMENTS;
            float end = (index + 1) / (float) SEGMENTS;
            float angle = phase - start * ARC;
            float next = phase - end * ARC;
            float x = radius * Mth.cos(angle), z = radius * Mth.sin(angle);
            float x2 = radius * Mth.cos(next), z2 = radius * Mth.sin(next);
            float y = height + tilt * Mth.sin(wave - start * ARC);
            float y2 = height + tilt * Mth.sin(wave - end * ARC);
            float a = opacity * strength(start);
            float b = opacity * strength(end);
            float width = ribbonWidth * (1F - 0.77F * start);
            float width2 = ribbonWidth * (1F - 0.77F * end);
            int core = SkiaRender.alpha(WorldPalette.SILVER, a);
            int core2 = SkiaRender.alpha(WorldPalette.SILVER, b);
            strip(pose, out, x, y, z, x2, y2, z2, width, width2, core, core2, fadeColor, fadeColor);
            strip(pose, out, x, y, z, x2, y2, z2, -width * 0.42F, -width2 * 0.42F,
                    core, core2, fadeColor, fadeColor);
        }
    }

    private static float strength(float fraction) {
        float tail = 1F - fraction;
        return Math.min(1F, fraction * 18F) * tail * tail;
    }

    private static void strip(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                              float x2, float y2, float z2, float width, float width2,
                              int start, int end, int lowStart, int lowEnd) {
        out.addVertex(pose, x, y, z).setColor(start);
        out.addVertex(pose, x2, y2, z2).setColor(end);
        out.addVertex(pose, x2, y2 - width2, z2).setColor(lowEnd);
        out.addVertex(pose, x, y - width, z).setColor(lowStart);
    }
}
