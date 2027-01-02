package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.WorldHighlights;
import cn.leader.util.render.WorldPalette;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ChestESP extends Module {
    private static final RenderType GLOW = glowLines("chest_glow", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final RenderType GLOW_THROUGH = glowLines("chest_glow_through", CompareOp.ALWAYS_PASS);
    private static final RenderType FILLED_THROUGH = RenderType.create("leader_chest_fill", RenderSetup.builder(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/chest_fill"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build()).createRenderSetup());
    private static final int ENDER_OUTLINE = ColorUtil.interpolate(WorldPalette.SLATE, WorldPalette.ROSE, 0.48F);
    private static final RenderType SEE_THROUGH = RenderType.create("leader_chest_overlay", RenderSetup.builder(
            RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/chest_overlay"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build()).createRenderSetup());

    private final NumberValue range = new NumberValue("Range", 28, 8, 48, 1);
    private final BoolValue enderChests = new BoolValue("Ender Chests", true);
    private final BoolValue throughWalls = new BoolValue("Through Walls", true);
    private final NumberValue glow = new NumberValue("Glow", 0.85F, 0F, 1F, 0.05F, MonolithTheme::active);
    private ClientLevel cachedLevel;
    private int lastScan;
    private List<Chest> chests = List.of();

    public ChestESP() {
        super("ChestESP", Category.Visual);
        setDescription("Highlight nearby chests and ender chests");
    }

    private static RenderType glowLines(String name, CompareOp depth) {
        return RenderType.create("leader_" + name, RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/" + name))
                .withDepthStencilState(new DepthStencilState(depth, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                .build()).createRenderSetup());
    }

    @Override
    public void onDisable() {
        cachedLevel = null;
        chests = List.of();
    }

    @EventTarget
    public void update(UpdateEvent event) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        int tick = mc.player.tickCount;
        if (cachedLevel == level && tick >= lastScan && tick - lastScan < 5) return;
        cachedLevel = level;
        lastScan = tick;

        double distance = range.getValue();
        double distanceSq = distance * distance;
        var center = mc.player.position();
        List<Chest> nearby = new ArrayList<>();
        var chunks = level.getChunkSource();
        for (int x = SectionPos.blockToSectionCoord(center.x - distance);
             x <= SectionPos.blockToSectionCoord(center.x + distance); x++) {
            for (int z = SectionPos.blockToSectionCoord(center.z - distance);
                 z <= SectionPos.blockToSectionCoord(center.z + distance); z++) {
                var chunk = chunks.getChunk(x, z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                for (BlockEntity entity : chunk.getBlockEntities().values()) {
                    boolean ender = entity instanceof EnderChestBlockEntity;
                    if (!(entity instanceof ChestBlockEntity || ender && enderChests.getValue())) continue;
                    BlockPos pos = entity.getBlockPos();
                    double square = center.distanceToSqr(Vec3.atCenterOf(pos));
                    if (square > distanceSq) continue;
                    AABB box = new AABB(pos);
                    var state = entity.getBlockState();
                    if (state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                        var direction = ChestBlock.getConnectedDirection(state);
                        BlockPos other = pos.relative(direction);
                        var neighbor = level.getBlockState(other);
                        if (neighbor.is(state.getBlock()) && neighbor.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                                && ChestBlock.getConnectedDirection(neighbor) == direction.getOpposite()) {
                            if (state.getValue(ChestBlock.TYPE) == ChestType.RIGHT
                                    && center.distanceToSqr(Vec3.atCenterOf(other)) <= distanceSq) continue;
                            box = box.minmax(new AABB(other));
                        }
                    }
                    AABB shape = new AABB(box.minX + 0.052, box.minY + 0.012, box.minZ + 0.052,
                            box.maxX - 0.052, box.minY + 0.89, box.maxZ - 0.052);
                    nearby.add(new Chest(shape, ender, square, (LidBlockEntity) entity));
                }
            }
        }
        nearby.sort(Comparator.comparingDouble(Chest::distanceSq));
        chests = List.copyOf(nearby.subList(0, Math.min(36, nearby.size())));
    }

    public void submit(LevelRenderContext context) {
        if (mc.level != cachedLevel || chests.isEmpty()) return;
        var camera = context.levelState().cameraRenderState;
        var eye = camera.pos;
        var frustum = camera.cullFrustum;
        var entries = chests;
        float distance = range.getValue();
        boolean filled = MonolithTheme.active();
        boolean through = throughWalls.getValue();
        RenderType type = filled ? (through ? FILLED_THROUGH : RenderTypes.debugQuads())
                : (through ? SEE_THROUGH : RenderTypes.linesTranslucent());
        float strength = filled ? glow.getValue() : 0F;
        if (strength > 0F) {
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), through ? GLOW_THROUGH : GLOW,
                    (pose, out) -> {
                        for (Chest chest : entries) {
                            if (frustum != null && !frustum.isVisible(chest.shape)) continue;
                            float intensity = strength * chest.opacity(distance);
                            if (intensity <= 0.01F) continue;
                            drawGlow(pose, out, chest.shape.move(-eye.x, -eye.y, -eye.z),
                                    chest.ender ? 0xFF689BFF : 0xFF29F4FF, intensity);
                        }
                    });
        }
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), type,
                (pose, out) -> {
                    // Composite translucent chests from far to near.
                    for (int i = 0; i < entries.size(); i++) {
                        Chest chest = entries.get(filled ? entries.size() - i - 1 : i);
                        if (frustum != null && !frustum.isVisible(chest.shape)) continue;
                        AABB box = chest.shape.move(-eye.x, -eye.y, -eye.z);
                        if (filled) {
                            float alpha = chest.opacity(distance);
                            if (alpha > 0.01F) drawFaces(pose, out, box, chest.ender, alpha);
                        } else {
                            drawLid(pose, out, box, chest.ender ? ENDER_OUTLINE : WorldPalette.SILVER, chest.fade(distance));
                        }
                    }
                });
    }

    /** A translucent outer shell with the same silhouette falloff as the chest overlay. */
    public static void submitBox(LevelRenderContext context, AABB worldBox, int tint, float opacity) {
        var camera = context.levelState().cameraRenderState;
        if (camera.cullFrustum != null && !camera.cullFrustum.isVisible(worldBox)) return;
        AABB box = worldBox.move(camera.pos.scale(-1));
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), GLOW_THROUGH,
                (pose, out) -> drawGlow(pose, out, box, tint, opacity));
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), FILLED_THROUGH,
                (pose, out) -> drawFaces(pose, out, box, SkiaRender.alpha(tint, .8F * opacity),
                        SkiaRender.alpha(tint, opacity), SkiaRender.alpha(tint, .9F * opacity)));
    }

    private static void drawGlow(PoseStack.Pose pose, VertexConsumer out, AABB box, int tint, float intensity) {
        float x0 = (float) box.minX, x1 = (float) box.maxX;
        float y0 = (float) box.minY, y1 = (float) box.maxY;
        float z0 = (float) box.minZ, z1 = (float) box.maxZ;
        // Each silhouette edge has exactly one face looking at the camera. Avoid back edges and seams.
        for (int i = 0; i < 4; i++) {
            boolean high = (i & 1) != 0, far = (i & 2) != 0;
            float x = high ? x1 : x0, y = far ? y1 : y0, z = far ? z1 : z0;
            boolean faceX = high ? x1 < 0 : x0 > 0;
            boolean faceY = far ? y1 < 0 : y0 > 0;
            boolean faceZ = far ? z1 < 0 : z0 > 0;
            if (faceX != faceY) glowEdge(pose, out, x, y, z0, x, y, z1, tint, intensity);
            if (faceX != faceZ) glowEdge(pose, out, x, y0, z, x, y1, z, tint, intensity);
            if ((high ? y1 < 0 : y0 > 0) != faceZ) {
                float edgeY = high ? y1 : y0;
                glowEdge(pose, out, x0, edgeY, z, x1, edgeY, z, tint, intensity);
            }
        }
    }

    private static void glowEdge(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                                 float x2, float y2, float z2, int tint, float intensity) {
        // Additive falloff in screen pixels keeps distant chests legible without enlarging the model.
        for (int layer = 0; layer < 5; layer++) {
            float width = 1.35F + 0.82F * layer * layer;
            int color = SkiaRender.alpha(tint, intensity * 0.62F / (1F + layer * layer));
            WorldHighlights.line(pose, out, x, y, z, x2, y2, z2, width, color, color);
        }
    }

    // The box is camera-relative. Emit only the facing planes so back faces never double the tint.
    private static void drawFaces(PoseStack.Pose pose, VertexConsumer out, AABB box, boolean ender, float fade) {
        drawFaces(pose, out, box, SkiaRender.alpha(ender ? 0xAA3863BA : 0xAB007F91, fade),
                SkiaRender.alpha(ender ? 0xAA579CF1 : 0xA50BAAB8, fade),
                SkiaRender.alpha(ender ? 0xAA4779CE : 0xAB0097A5, fade));
    }

    private static void drawFaces(PoseStack.Pose pose, VertexConsumer out, AABB box, int side, int top, int front) {
        float x0 = (float) box.minX, x1 = (float) box.maxX;
        float y0 = (float) box.minY, y1 = (float) box.maxY;
        float z0 = (float) box.minZ, z1 = (float) box.maxZ;
        float x = x0 > 0 ? x0 : x1, y = y0 > 0 ? y0 : y1, z = z0 > 0 ? z0 : z1;
        if (x0 > 0 || x1 < 0) {
            int color = side;
            out.addVertex(pose, x, y0, z0).setColor(color);
            out.addVertex(pose, x, y1, z0).setColor(color);
            out.addVertex(pose, x, y1, z1).setColor(color);
            out.addVertex(pose, x, y0, z1).setColor(color);
        }
        if (z0 > 0 || z1 < 0) {
            int color = front;
            out.addVertex(pose, x0, y0, z).setColor(color);
            out.addVertex(pose, x1, y0, z).setColor(color);
            out.addVertex(pose, x1, y1, z).setColor(color);
            out.addVertex(pose, x0, y1, z).setColor(color);
        }
        if (y0 > 0 || y1 < 0) {
            int color = top;
            out.addVertex(pose, x0, y, z0).setColor(color);
            out.addVertex(pose, x0, y, z1).setColor(color);
            out.addVertex(pose, x1, y, z1).setColor(color);
            out.addVertex(pose, x1, y, z0).setColor(color);
        }
    }

    private static void drawLid(PoseStack.Pose pose, VertexConsumer out, AABB box, int color, float fade) {
        float left = (float) box.minX, right = (float) box.maxX;
        float near = (float) box.minZ, far = (float) box.maxZ;
        float top = (float) box.maxY;
        float end = top - 0.18F;
        int edge = SkiaRender.alpha(color, 0.84F * fade);
        int tip = SkiaRender.alpha(color, 0.08F * fade);
        float width = 1.1F;

        WorldHighlights.line(pose, out, left, top, near, right, top, near, width, edge, edge);
        WorldHighlights.line(pose, out, right, top, near, right, top, far, width, edge, edge);
        WorldHighlights.line(pose, out, right, top, far, left, top, far, width, edge, edge);
        WorldHighlights.line(pose, out, left, top, far, left, top, near, width, edge, edge);
        WorldHighlights.line(pose, out, left, top, near, left, end, near, width, edge, tip);
        WorldHighlights.line(pose, out, right, top, near, right, end, near, width, edge, tip);
        WorldHighlights.line(pose, out, right, top, far, right, end, far, width, edge, tip);
        WorldHighlights.line(pose, out, left, top, far, left, end, far, width, edge, tip);
    }

    private record Chest(AABB shape, boolean ender, double distanceSq, LidBlockEntity lid) {
        float fade(float range) {
            return 1F - 0.7F * Math.clamp(((float) Math.sqrt(distanceSq) - 8F) / Math.max(8F, range - 8F), 0F, 1F);
        }

        float opacity(float range) {
            return (1F - lid.getOpenNess(1F)) * (0.65F + 0.35F * fade(range));
        }
    }
}
