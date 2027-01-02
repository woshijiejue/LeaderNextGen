package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.player.BedBreaker;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.CompareOp;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.visual.ChestESP;
import cn.leader.module.impl.visual.TargetESP;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;

public final class WorldHighlights {
    public static final RenderType GLOW = glowLines("chest_glow_through", CompareOp.ALWAYS_PASS);
    public static final RenderType FILL = RenderType.create("leader_chest_fill", RenderSetup.builder(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/chest_fill"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build()).createRenderSetup());

    public static RenderType glowLines(String name, CompareOp depth) {
        return RenderType.create("leader_" + name, RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/" + name))
                .withDepthStencilState(new DepthStencilState(depth, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                .build()).createRenderSetup());
    }

    public static void submit(LevelRenderContext context) {
        var manager = Client.instance.getModuleManager();
        if (!context.levelState().cameraRenderState.initialized) return;
        var breaker = manager.getModule(BedBreaker.class);
        if (breaker.isEnabled()) breaker.submit(context);
        var chests = manager.getModule(ChestESP.class);
        if (chests.isEnabled()) chests.submit(context);
        var target = manager.getModule(TargetESP.class);
        if (target.isEnabled()) target.submit(context);
        var backtrack = manager.getModule(Backtrack.class);
        if (backtrack.isEnabled()) backtrack.submit(context);
    }

    public static float glowWidth(int layer) {
        return 1.35F + .82F * layer * layer;
    }

    public static float glowOpacity(int layer) {
        return .62F / (1F + layer * layer);
    }

    public static void line(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                            float x2, float y2, float z2, float width, int start, int end) {
        float dx = x2 - x, dy = y2 - y, dz = z2 - z;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length <= 0F) return;
        out.addVertex(pose, x, y, z).setColor(start).setNormal(pose, dx / length, dy / length, dz / length)
                .setLineWidth(width);
        out.addVertex(pose, x2, y2, z2).setColor(end).setNormal(pose, dx / length, dy / length, dz / length)
                .setLineWidth(width);
    }

    private WorldHighlights() {
    }
}
