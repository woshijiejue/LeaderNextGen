package cn.leader.module.impl.visual;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.IMinecraft;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.RaindropTheme;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WaterFilm extends Module implements IMinecraft {
    private static final double LIFT = 0.004D;
    private static final double FILM_HEIGHT = 0.016D;
    private static final int MAX_IMPACTS = 96;
    private static final int SUBDIVISIONS = 6;
    private static final int DISPLACEMENT_BIT = 0x80;
    private static final int DISPLACEMENT_MASK = 0x80808080;
    private static final int WAVE_UNIFORM_BYTES = (5 + 2 * MAX_IMPACTS) * 4 * Float.BYTES;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("leadernextgen", "core/water_film");
    private static final RenderPipeline WATER_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withSampler("Sampler0")
                    .withSampler("Sampler1")
                    .withUniform("WaterFilm", UniformType.UNIFORM_BUFFER)
                    .build())
            .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/water_film"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .build();

    private final NumberValue range = new NumberValue("Range", 17F, 8F, 28F, 1F);
    private final NumberValue opacity = new NumberValue("Opacity", 0.68F, 0.15F, 1F, 0.05F);
    private final BoolValue rainImpacts = new BoolValue("Rain Impacts", true);
    private final BoolValue playerImpacts = new BoolValue("Player Waves", true);
    private final Map<UUID, Footfall> footfalls = new HashMap<>();
    private final Deque<Impact> impacts = new ArrayDeque<>();
    private ClientLevel lastLevel;
    private BlockPos lastCenter;
    private int lastScan;
    private int lastRange;
    private List<AABB> surfaces = List.of();
    private Map<Long, List<AABB>> columns = Map.of();
    private TextureTarget sceneCopy;
    private boolean loggedRenderFailure;

    public WaterFilm() {
        super("Water Film", Category.Visual);
        setDescription("An animated shallow water layer with rain and jump waves");
    }

    public boolean rainImpacts() {
        return active() && rainImpacts.getValue();
    }

    private boolean active() {
        return isEnabled() || RaindropTheme.wetGround();
    }

    private float renderRange() {
        // Limit the implicit pass to the area around the camera. The standalone module keeps its full range.
        return isEnabled() ? range.getValue() : 14F;
    }

    public boolean rainImpact(ClientLevel level, double x, double y, double z) {
        if (!rainImpacts() || level != lastLevel || mc.player == null) return false;
        if (mc.player.position().distanceToSqr(x, y, z) > 16 * 16) return false;
        var random = level.getRandom();
        return addImpact(new Vec3(x, y, z), mc.player.tickCount, 0.70F + random.nextFloat() * 0.36F,
                16 + random.nextInt(9), 0.68F + random.nextFloat() * 0.24F, 0.04D, false);
    }

    @Override
    public void onDisable() {
        if (!RaindropTheme.wetGround()) reset();
    }

    private void reset() {
        close();
        lastLevel = null;
        lastCenter = null;
        surfaces = List.of();
        columns = Map.of();
        footfalls.clear();
        impacts.clear();
    }

    public void close() {
        releaseSceneCopy();
        loggedRenderFailure = false;
    }

    public void tick() {
        var player = mc.player;
        var level = mc.level;
        if (!active() || player == null || level == null) {
            if (lastLevel != null || sceneCopy != null) reset();
            return;
        }
        if (mc.isPaused()) return;
        if (level != lastLevel) {
            lastLevel = level;
            lastCenter = null;
            footfalls.clear();
            impacts.clear();
            close();
        }
        BlockPos center = player.blockPosition();
        int tick = player.tickCount;
        int radius = (int) renderRange();
        if (lastCenter == null || radius != lastRange || tick - lastScan >= 12
                || Math.abs(center.getX() - lastCenter.getX()) >= 4
                || Math.abs(center.getZ() - lastCenter.getZ()) >= 4
                || Math.abs(center.getY() - lastCenter.getY()) >= 3) {
            surfaces = collect(level, center, radius + 4);
            Map<Long, List<AABB>> byColumn = new HashMap<>();
            for (AABB face : surfaces) {
                byColumn.computeIfAbsent(column((int) Math.floor(face.minX), (int) Math.floor(face.minZ)),
                        ignored -> new ArrayList<>()).add(face);
            }
            columns = byColumn;
            lastCenter = center.immutable();
            lastScan = tick;
            lastRange = radius;
        }
        impacts.removeIf(impact -> tick < impact.start() || tick - impact.start() >= impact.duration());
        if (!playerImpacts.getValue()) {
            footfalls.clear();
            return;
        }
        footfalls.values().removeIf(step -> tick - step.seen() > 12);
        int spawned = 0;
        for (var nearby : level.players()) {
            if (!nearby.isAlive() || nearby.isSpectator() || nearby.isPassenger()
                    || player.distanceToSqr(nearby) > 18 * 18) continue;
            boolean grounded = nearby.onGround();
            Vec3 feet = nearby.position();
            Footfall old = footfalls.get(nearby.getUUID());
            double dy = old == null ? 0.0D : feet.y - old.position().y;
            footfalls.put(nearby.getUUID(), new Footfall(grounded, feet, dy, tick));
            if (old == null || old.grounded() == grounded || spawned >= 4) continue;
            if (Math.abs(dy) > 3F) continue;
            if (grounded || dy > 0.1D) {
                float speed = (float) Math.clamp(-Math.min(dy, old.verticalSpeed()), 0D, 1.5D);
                float reach = grounded ? 2.25F + speed * 0.84F : 1.65F;
                float strength = grounded ? 0.90F + speed * 0.32F : 0.68F;
                if (addImpact(grounded ? feet : old.position(), tick, reach, grounded ? 38 : 28,
                        strength, 0.11D, true)) spawned++;
            }
        }
    }

    private boolean addImpact(Vec3 point, int tick, float reach, int duration, float strength, double tolerance,
                              boolean playerWave) {
        double nearest = tolerance;
        double plane = Double.NaN;
        for (AABB face : columns.getOrDefault(column((int) Math.floor(point.x), (int) Math.floor(point.z)), List.of())) {
            double gap = Math.abs(point.y - face.minY);
            if (gap <= nearest && point.x >= face.minX && point.x <= face.maxX
                    && point.z >= face.minZ && point.z <= face.maxZ) {
                plane = face.minY;
                nearest = gap;
            }
        }
        if (!Double.isFinite(plane)) return false;
        if (impacts.size() >= MAX_IMPACTS) impacts.removeFirst();
        impacts.addLast(new Impact(point.x, plane, point.z, tick, duration, reach, strength, playerWave));
        return true;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static List<AABB> collect(ClientLevel level, BlockPos center, int radius) {
        List<AABB> surfaces = new ArrayList<>();
        var source = level.getChunkSource();
        int minY = Math.max(level.getMinY(), center.getY() - 8);
        int maxY = center.getY() + 5;
        var pos = new BlockPos.MutableBlockPos();
        for (int chunkX = SectionPos.blockToSectionCoord(center.getX() - radius);
             chunkX <= SectionPos.blockToSectionCoord(center.getX() + radius); chunkX++) {
            for (int chunkZ = SectionPos.blockToSectionCoord(center.getZ() - radius);
                 chunkZ <= SectionPos.blockToSectionCoord(center.getZ() + radius); chunkZ++) {
                var chunk = source.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                int startX = Math.max(chunkX * 16, center.getX() - radius);
                int endX = Math.min(chunkX * 16 + 15, center.getX() + radius);
                int startZ = Math.max(chunkZ * 16, center.getZ() - radius);
                int endZ = Math.min(chunkZ * 16 + 15, center.getZ() + radius);
                for (int x = startX; x <= endX; x++) {
                    for (int z = startZ; z <= endZ; z++) {
                        int dx = x - center.getX(), dz = z - center.getZ();
                        if (dx * dx + dz * dz > radius * radius) continue;
                        int top = Math.min(maxY, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1);
                        boolean open = !chunk.getBlockState(pos.set(x, top + 1, z)).isSolidRender();
                        for (int y = top; y >= minY; y--) {
                            pos.set(x, y, z);
                            var state = chunk.getBlockState(pos);
                            if (open && !state.isAir() && state.getFluidState().isEmpty()
                                    && !state.is(BlockTags.LEAVES)) {
                                var shape = state.getCollisionShape(level, pos);
                                if (Block.isShapeFullBlock(shape)) {
                                    surfaces.add(new AABB(x, y + 1 + LIFT, z, x + 1, y + 1 + LIFT, z + 1));
                                } else if (!shape.isEmpty()) {
                                    var boxes = shape.toAabbs();
                                    for (AABB box : boxes) {
                                        if (box.getXsize() * box.getZsize() < 0.16 || box.maxY > 1.001
                                                || covered(box, boxes)) continue;
                                        surfaces.add(new AABB(x + box.minX, y + box.maxY + LIFT, z + box.minZ,
                                                x + box.maxX, y + box.maxY + LIFT, z + box.maxZ));
                                    }
                                }
                            }
                            open = !state.isSolidRender();
                        }
                    }
                }
            }
        }
        return List.copyOf(surfaces);
    }

    private static boolean covered(AABB face, List<AABB> boxes) {
        for (AABB other : boxes) {
            if (other.maxY <= face.maxY || other.minY > face.maxY + 0.001) continue;
            if (other.minX <= face.minX && other.maxX >= face.maxX
                    && other.minZ <= face.minZ && other.maxZ >= face.maxZ) return true;
        }
        return false;
    }

    public void render(LevelTerrainRenderContext context) {
        if (!active() || surfaces.isEmpty() || mc.level != lastLevel || mc.player == null) return;
        try {
            drawWater(context.levelState(), mc.gameRenderer.mainRenderTarget());
        } catch (RuntimeException error) {
            if (!loggedRenderFailure) {
                loggedRenderFailure = true;
                cn.leader.Client.logger.warn("Water Film rendering failed", error);
            }
        }
    }

    private void copyScene(RenderTarget target, CommandEncoder encoder) {
        var color = target.getColorTexture();
        if (sceneCopy == null || sceneCopy.width != target.width || sceneCopy.height != target.height
                || sceneCopy.getColorTexture().getFormat() != color.getFormat()) {
            releaseSceneCopy();
            sceneCopy = new TextureTarget("Leader water scene", target.width, target.height, true, color.getFormat());
        }
        encoder.copyTextureToTexture(color, sceneCopy.getColorTexture(), 0, 0, 0, 0, 0, target.width, target.height);
        encoder.copyTextureToTexture(target.getDepthTexture(), sceneCopy.getDepthTexture(),
                0, 0, 0, 0, 0, target.width, target.height);
    }

    private void releaseSceneCopy() {
        if (sceneCopy != null) {
            sceneCopy.destroyBuffers();
            sceneCopy = null;
        }
    }

    private void drawWater(LevelRenderState state, RenderTarget target) {
        Vec3 eye = state.cameraRenderState.pos;
        float radius = renderRange();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        List<Wave> waves = activeWaves(mc.player.tickCount, partial);
        Map<AABB, Integer> waveSlots = assignWaves(waves);
        var lightPos = new BlockPos.MutableBlockPos();

        try (ByteBufferBuilder bytes = new ByteBufferBuilder(256 * 1024)) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS,
                    DefaultVertexFormat.POSITION_TEX_COLOR);
            for (AABB face : surfaces) {
                double centerX = (face.minX + face.maxX) * 0.5D;
                double centerZ = (face.minZ + face.maxZ) * 0.5D;
                double dx = centerX - mc.player.getX(), dz = centerZ - mc.player.getZ();
                if (dx * dx + dz * dz > (radius + 1F) * (radius + 1F) || face.minY >= eye.y - 0.018D) continue;
                lightPos.set(Mth.floor(centerX), Mth.floor(face.minY + 0.06D), Mth.floor(centerZ));
                float sky = lastLevel.getBrightness(LightLayer.SKY, lightPos) / 15F;
                float block = lastLevel.getBrightness(LightLayer.BLOCK, lightPos) / 15F;
                addSurface(builder, eye, face, waveSlots.getOrDefault(face, 0), sky, block);
            }

            try (MeshData mesh = builder.build()) {
                if (mesh == null) return;
                CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
                copyScene(target, encoder);
                var drawState = mesh.drawState();
                GpuBufferSlice vertices = encoder.transientMemory().uploadGpu(
                        mesh.vertexBuffer(), drawState.format().getVertexSize(), GpuBuffer.USAGE_VERTEX);
                GpuBufferSlice uniforms = uploadUniforms(encoder, state, waves, partial);
                var indices = RenderSystem.getSequentialBuffer(drawState.primitiveTopology());
                GpuBuffer indexBuffer = indices.getBuffer(drawState.indexCount());
                var samplers = RenderSystem.getSamplerCache();
                try (RenderPass pass = encoder.createRenderPass(() -> "Leader water film",
                        target.getColorTextureView(), java.util.Optional.empty(), target.getDepthTextureView(),
                        java.util.OptionalDouble.empty())) {
                    pass.setPipeline(WATER_PIPELINE);
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.setUniform("DynamicTransforms",
                            RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
                    pass.setUniform("WaterFilm", uniforms);
                    pass.bindTexture("Sampler0", sceneCopy.getColorTextureView(), samplers.getClampToEdge(FilterMode.LINEAR));
                    pass.bindTexture("Sampler1", sceneCopy.getDepthTextureView(), samplers.getClampToEdge(FilterMode.NEAREST));
                    pass.setVertexBuffer(0, vertices);
                    pass.setIndexBuffer(indexBuffer, indices.type());
                    pass.drawIndexed(drawState.indexCount(), 1, 0, 0, 0);
                }
            }
        }
    }

    private List<Wave> activeWaves(int tick, float partial) {
        List<Wave> waves = new ArrayList<>(impacts.size());
        for (Impact impact : impacts) {
            float progress = (tick - impact.start() + partial) / impact.duration();
            if (progress <= 0F || progress >= 1F) continue;

            float age = progress * impact.duration() / 20F;
            boolean playerWave = impact.playerWave();
            float front = impact.radius() * progress;
            float wavelength = (playerWave ? 0.70F : 0.27F) * (1F + 0.23F * progress);
            float spread = wavelength * (0.48F + 0.30F * progress);
            float rise = smoothstep(0F, playerWave ? 0.13F : 0.075F, age);
            float fade = 1F - smoothstep(0.65F, 1F, progress);
            // Radial spreading and damping reduce amplitude as the wave travels.
            float amplitude = (float) ((playerWave ? 0.092F : 0.047F) * impact.strength() * rise * fade
                    * Math.exp(-(playerWave ? 1.05F : 2.2F) * age) / Math.sqrt(1F + front / wavelength));
            waves.add(new Wave(impact, front, spread, amplitude, Mth.TWO_PI / wavelength));
        }
        waves.sort(Comparator.comparingDouble(Wave::amplitude).reversed());
        return waves;
    }

    private Map<AABB, Integer> assignWaves(List<Wave> waves) {
        Map<AABB, Integer> slots = new IdentityHashMap<>();
        for (int i = 0; i < waves.size(); i++) {
            Wave wave = waves.get(i);
            Impact impact = wave.impact();
            double outer = wave.front() + 3F * wave.spread();
            double inner = Math.max(0F, wave.front() - 3F * wave.spread() - 0.02F);
            int index = (i + 1) | (impact.playerWave() ? DISPLACEMENT_BIT : 0);
            int lastX = Mth.floor(impact.x() + outer);
            int lastZ = Mth.floor(impact.z() + outer);
            for (int x = Mth.floor(impact.x() - outer); x <= lastX; x++) {
                for (int z = Mth.floor(impact.z() - outer); z <= lastZ; z++) {
                    var faces = columns.get(column(x, z));
                    if (faces == null) continue;
                    for (AABB face : faces) {
                        if (Math.abs(face.minY - impact.y()) > 0.019D) continue;
                        double nearX = Math.clamp(impact.x(), face.minX, face.maxX) - impact.x();
                        double nearZ = Math.clamp(impact.z(), face.minZ, face.maxZ) - impact.z();
                        if (nearX * nearX + nearZ * nearZ >= outer * outer) continue;
                        double farX = Math.max(Math.abs(face.minX - impact.x()), Math.abs(face.maxX - impact.x()));
                        double farZ = Math.max(Math.abs(face.minZ - impact.z()), Math.abs(face.maxZ - impact.z()));
                        if (farX * farX + farZ * farZ <= inner * inner) continue;
                        // Four strongest intersecting waves fit in the vertex's four color bytes.
                        int packed = slots.getOrDefault(face, 0);
                        if ((packed >>> 24) == 0) slots.put(face, packed << 8 | index);
                    }
                }
            }
        }
        return slots;
    }

    private GpuBufferSlice uploadUniforms(CommandEncoder encoder, LevelRenderState state, List<Wave> waves, float partial) {
        Vec3 eye = state.cameraRenderState.pos;
        var device = RenderSystem.getDevice().getDeviceInfo();
        var sky = state.skyRenderState;
        boolean hasSun = sky.skybox == DimensionType.Skybox.OVERWORLD;
        float rain = hasSun ? Math.clamp(Math.max(1F - sky.rainBrightness,
                Atmosphere.sceneRainStrength(lastLevel, lastLevel.getRainLevel(partial))), 0F, 1F) : 0F;
        boolean day = Math.cos(sky.sunAngle) > 0D;
        float angle = day ? sky.sunAngle : sky.moonAngle;
        int lightColor = day ? ARGB.srgbLerp(ARGB.alphaFloat(sky.sunriseAndSunsetColor),
                0xFFFFF4DE, sky.sunriseAndSunsetColor) : 0xFFB8C9FF;
        float intensity = hasSun ? (day ? 1.3F : 0.20F) * (1F - rain * 0.86F) : 0F;
        boolean cinematic = RaindropTheme.wetGround();
        int skyColor = cinematic && rain > 0F ? RaindropTheme.SKY : sky.skyColor;
        float phase = (Math.floorMod(state.gameTime, 2400) + partial) * Mth.TWO_PI / 2400F;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder data = Std140Builder.onStack(stack, WAVE_UNIFORM_BYTES)
                    .putVec4(isEnabled() ? opacity.getValue() : 0.78F, renderRange(), phase, device.isZZeroToOne() ? 1F : 0F)
                    .putVec4((float) (eye.x - Math.floor(eye.x / 64D) * 64D),
                            (float) (eye.z - Math.floor(eye.z / 64D) * 64D),
                            (float) (mc.player.getX() - eye.x), (float) (mc.player.getZ() - eye.z))
                    .putVec4(-Mth.sin(angle), Mth.cos(angle), 0F, intensity)
                    .putVec4(ARGB.redFloat(lightColor), ARGB.greenFloat(lightColor), ARGB.blueFloat(lightColor), cinematic ? 1F : 0F)
                    .putVec4(ARGB.redFloat(skyColor), ARGB.greenFloat(skyColor), ARGB.blueFloat(skyColor), rain);
            for (Wave wave : waves) {
                Impact impact = wave.impact();
                data.putVec4((float) (impact.x() - eye.x), (float) (impact.z() - eye.z), wave.front(), 1F / wave.spread())
                        .putVec4(wave.amplitude(), wave.frequency(), 0F, 0F);
            }
            for (int i = waves.size(); i < MAX_IMPACTS; i++) {
                data.putVec4(0F, 0F, 0F, 0F).putVec4(0F, 0F, 0F, 0F);
            }
            return encoder.transientMemory().uploadGpu(data.get(), device.limits().minUniformOffsetAlignment(),
                    GpuBuffer.USAGE_UNIFORM);
        }
    }

    private static void addSurface(BufferBuilder builder, Vec3 eye, AABB face, int waves, float sky, float block) {
        int divisions = (waves & DISPLACEMENT_MASK) == 0 ? 1 : SUBDIVISIONS;
        float y = (float) (face.minY + FILM_HEIGHT - eye.y);
        for (int x = 0; x < divisions; x++) {
            float x0 = (float) (Mth.lerp((double) x / divisions, face.minX, face.maxX) - eye.x);
            float x1 = (float) (Mth.lerp((double) (x + 1) / divisions, face.minX, face.maxX) - eye.x);
            for (int z = 0; z < divisions; z++) {
                float z0 = (float) (Mth.lerp((double) z / divisions, face.minZ, face.maxZ) - eye.z);
                float z1 = (float) (Mth.lerp((double) (z + 1) / divisions, face.minZ, face.maxZ) - eye.z);
                builder.addVertex(x0, y, z0).setUv(sky, block).setColor(waves);
                builder.addVertex(x0, y, z1).setUv(sky, block).setColor(waves);
                builder.addVertex(x1, y, z1).setUv(sky, block).setColor(waves);
                builder.addVertex(x1, y, z0).setUv(sky, block).setColor(waves);
            }
        }
    }

    private static float smoothstep(float start, float end, float value) {
        float t = Math.clamp((value - start) / (end - start), 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    private record Wave(Impact impact, float front, float spread, float amplitude, float frequency) {
    }

    private record Footfall(boolean grounded, Vec3 position, double verticalSpeed, int seen) {
    }

    private record Impact(double x, double y, double z, int start, int duration, float radius, float strength,
                          boolean playerWave) {
    }
}
