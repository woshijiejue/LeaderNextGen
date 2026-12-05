package cn.leader.module.impl.visual;

import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.render.ColorUtil;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.WorldHighlights;
import cn.leader.util.render.WorldPalette;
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
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ChestESP extends Module {
    private static final int ENDER_OUTLINE = ColorUtil.interpolate(WorldPalette.SLATE, WorldPalette.ROSE, 0.48F);
    private static final RenderType SEE_THROUGH = RenderType.create("leader_chest_overlay", RenderSetup.builder(
            RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/chest_overlay"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build()).createRenderSetup());

    private final NumberValue range = new NumberValue("Range", 28, 8, 48, 1);
    private final BoolValue enderChests = new BoolValue("Ender Chests", true);
    private final BoolValue throughWalls = new BoolValue("Through Walls", true);
    private ClientLevel cachedLevel;
    private int lastScan;
    private List<Chest> chests = List.of();

    public ChestESP() {
        super("ChestESP", Category.Visual);
        setDescription("Lid outlines for nearby chests");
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
                    nearby.add(new Chest(shape, ender, square));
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
        RenderType lines = throughWalls.getValue() ? SEE_THROUGH : RenderTypes.linesTranslucent();
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), lines,
                (pose, out) -> {
                    for (Chest chest : entries) {
                        if (frustum != null && !frustum.isVisible(chest.shape)) continue;
                        AABB box = chest.shape.move(-eye.x, -eye.y, -eye.z);
                        float fade = 1F - 0.7F * Math.clamp(
                                ((float) Math.sqrt(chest.distanceSq) - 8F) / Math.max(8F, distance - 8F), 0F, 1F);
                        int color = chest.ender ? ENDER_OUTLINE : WorldPalette.SILVER;
                        drawLid(pose, out, box, color, fade);
                    }
                });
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

    private record Chest(AABB shape, boolean ender, double distanceSq) {
    }
}
