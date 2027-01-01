package cn.leader.module.impl.movement.speed;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import cn.leader.module.impl.movement.speed.SetbackPlan.Point;

final class Footholds {
    private static final double HALF_WIDTH = 0.3;
    private static final double HEIGHT = 1.8;
    private static final double OVERHANG = 0.78;
    private static final double EDGE_STEP = 0.05;
    private static final double MAX_LOOKAHEAD = 16.0;

    private static final int RANGE = 40;
    private static final int INDOOR_RANGE = 10;
    private static final int BORDER_ROWS = 4;
    private static final int GROUND_PAUSE = 20;
    private static final int LEDGE_PAUSE = 5;
    private static final int DISTRUST_TICKS = 200;

    private LocalPlayer player;
    private final BlockPos[] ledges = new BlockPos[9];
    private final int[] ledgeSearchedAt = new int[9];
    private BlockPos lastLedge;
    private BlockPos distrusted;
    private int distrustedUntil;
    private BlockPos ground;
    private int groundSearchedAt;

    void follow(LocalPlayer newPlayer) {
        this.player = newPlayer;
        this.groundSearchedAt = newPlayer.tickCount - GROUND_PAUSE;
        Arrays.fill(this.ledgeSearchedAt, newPlayer.tickCount - LEDGE_PAUSE);
        this.ground = null;
        Arrays.fill(this.ledges, null);
        this.lastLedge = null;
        this.distrusted = null;
    }

    Point ground() {
        if ((this.ground == null || !this.isStandable(this.ground)) && this.player.tickCount - this.groundSearchedAt >= GROUND_PAUSE) {
            this.ground = this.findNearest(this::isStandable);
            this.groundSearchedAt = this.player.tickCount;
        }

        return this.ground != null && this.isStandable(this.ground) ? onBlock(this.ground) : null;
    }

    private boolean isStandable(BlockPos block) {
        AABB box = box(onBlock(block));
        return this.isPlain(block) && this.isFree(box) && this.isQuiet(box);
    }

    private static Point onBlock(BlockPos block) {
        return new Point(block.getX() + 0.5, block.getY() + 1.0, block.getZ() + 0.5);
    }

    Point ledge(int sideX, int sideZ) {
        int index = (sideX + 1) * 3 + sideZ + 1;
        BlockPos known = this.ledges[index];

        if (known == null || !this.isLedge(known, sideX, sideZ)) {
            if (this.player.tickCount - this.ledgeSearchedAt[index] < LEDGE_PAUSE) {
                return null;
            }

            this.ledgeSearchedAt[index] = this.player.tickCount;
            known = this.findNearest(block -> this.isLedge(block, sideX, sideZ));
            known = known != null ? known : this.findBorder(sideX, sideZ);
            this.ledges[index] = known;
        }

        this.lastLedge = known;
        return known != null ? onEdge(known, sideX, sideZ) : null;
    }

    void distrustLastLedge() {
        this.distrusted = this.lastLedge;
        this.distrustedUntil = this.player.tickCount + DISTRUST_TICKS;
    }

    private static Point onEdge(BlockPos block, int sideX, int sideZ) {
        return new Point(block.getX() + 0.5 + sideX * OVERHANG, block.getY() + 1.0, block.getZ() + 0.5 + sideZ * OVERHANG);
    }

    private boolean isLedge(BlockPos block, int sideX, int sideZ) {
        if (!this.isPlain(block)
            || block.equals(this.distrusted) && this.player.tickCount < this.distrustedUntil
            || sideX != 0 && !this.isOpenAt(block.offset(sideX, 0, 0))
            || sideZ != 0 && !this.isOpenAt(block.offset(0, 0, sideZ))) {
            return false;
        }

        Point feet = onEdge(block, sideX, sideZ);
        AABB box = box(feet).expandTowards(0.0, SetbackRun.EDGE_REACH, 0.0);
        return this.isFree(box)
            && this.isQuiet(box)
            && (sideX == 0 || this.hasDrop(box, sideX, 0, (feet.x() - this.player.getX()) * sideX))
            && (sideZ == 0 || this.hasDrop(box, 0, sideZ, (feet.z() - this.player.getZ()) * sideZ));
    }

    private boolean hasDrop(AABB box, int sideX, int sideZ, double way) {
        double far = EDGE_STEP + Math.clamp(way, 0.0, MAX_LOOKAHEAD);
        AABB below = box.move(0.0, -this.player.maxUpStep(), 0.0);
        return this.isFree(below.move(sideX * EDGE_STEP, 0.0, sideZ * EDGE_STEP)) && this.isFree(below.move(sideX * far, 0.0, sideZ * far));
    }

    private BlockPos findBorder(int sideX, int sideZ) {
        ChunkPos center = this.player.chunkPosition();
        int range = Minecraft.getInstance().options.getEffectiveRenderDistance() + 1;

        if (sideX != 0 && sideZ != 0) {
            for (int x = center.x(); this.isLoadedChunk(x, center.z()) && Math.abs(x - center.x()) <= range; x += sideX) {
                int z = center.z();

                while (this.isLoadedChunk(x, z + sideZ)) {
                    z += sideZ;
                }

                BlockPos corner = this.surface(outermost(x, sideX), outermost(z, sideZ));

                if (Math.abs(z - center.z()) <= range && this.isLedge(corner, sideX, sideZ)) {
                    return corner;
                }
            }

            return null;
        }

        for (int row = 0; row <= BORDER_ROWS * 2; row++) {
            int aside = (row + 1) / 2 * (row % 2 == 0 ? 1 : -1);
            int x = center.x() + (sideX == 0 ? aside : 0);
            int z = center.z() + (sideZ == 0 ? aside : 0);

            if (!this.isLoadedChunk(x, z)) {
                continue;
            }

            while (this.isLoadedChunk(x + sideX, z + sideZ)) {
                x += sideX;
                z += sideZ;
            }

            if (Math.abs(x - center.x()) > range || Math.abs(z - center.z()) > range) {
                continue;
            }

            for (int i = 0; i < SectionPos.SECTION_SIZE; i++) {
                BlockPos block = this.surface(
                    sideX != 0 ? outermost(x, sideX) : SectionPos.sectionToBlockCoord(x, i),
                    sideZ != 0 ? outermost(z, sideZ) : SectionPos.sectionToBlockCoord(z, i)
                );

                if (this.isLedge(block, sideX, sideZ)) {
                    return block;
                }
            }
        }

        return null;
    }

    private static int outermost(int chunk, int side) {
        return SectionPos.sectionToBlockCoord(chunk, side > 0 ? SectionPos.SECTION_SIZE - 1 : 0);
    }

    private boolean isLoadedChunk(int x, int z) {
        return this.level().getChunkSource().getChunkNow(x, z) != null;
    }

    boolean isLoaded(double x, double z) {
        return this.chunk((int) Math.floor(x), (int) Math.floor(z)) != null;
    }

    private BlockPos surface(int x, int z) {
        return new BlockPos(x, this.chunk(x, z).getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
    }

    boolean isQuiet(AABB box) {
        return this.level().getBlockStates(box.inflate(1.0)).allMatch(state -> state.isAir() || isOrdinary(state));
    }

    private static boolean isOrdinary(BlockState state) {
        Block block = state.getBlock();
        return state.getFluidState().isEmpty()
            && !state.is(BlockTags.CLIMBABLE)
            && !(block instanceof BedBlock)
            && block.getFriction() == 0.6F
            && block.getSpeedFactor() == 1.0F
            && block != Blocks.COBWEB
            && block != Blocks.SWEET_BERRY_BUSH
            && block != Blocks.POWDER_SNOW;
    }

    private boolean isPlain(BlockPos pos) {
        LevelChunk chunk = this.chunk(pos.getX(), pos.getZ());

        if (chunk == null) {
            return false;
        }

        BlockState state = chunk.getBlockState(pos);
        Block block = state.getBlock();
        return state.isCollisionShapeFullBlock(this.level(), pos)
            && block.getFriction() == 0.6F
            && block.getSpeedFactor() == 1.0F
            && chunk.getBlockState(pos.above()).isAir();
    }

    private boolean isOpenAt(BlockPos pos) {
        LevelChunk chunk = this.chunk(pos.getX(), pos.getZ());
        return chunk == null || chunk.getBlockState(pos).isAir();
    }

    private LevelChunk chunk(int x, int z) {
        return this.level().getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
    }

    private BlockPos findNearest(Predicate<BlockPos> wanted) {
        BlockPos center = this.player.blockPosition();

        for (int range = 0; range <= RANGE; range++) {
            for (BlockPos column : ring(center, range)) {
                LevelChunk chunk = this.chunk(column.getX(), column.getZ());

                if (chunk != null) {
                    BlockPos top = column.atY(chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ()));

                    if (wanted.test(top)) {
                        return top;
                    }
                }
            }
        }

        for (int range = 0; range <= INDOOR_RANGE; range++) {
            for (BlockPos column : ring(center, range)) {
                for (int y = INDOOR_RANGE / 2; y >= -INDOOR_RANGE; y--) {
                    BlockPos block = column.above(y);

                    if (wanted.test(block)) {
                        return block;
                    }
                }
            }
        }

        return null;
    }

    private static List<BlockPos> ring(BlockPos center, int range) {
        if (range == 0) {
            return List.of(center);
        }

        List<BlockPos> columns = new ArrayList<>(range * 8);

        for (int i = -range; i < range; i++) {
            columns.add(center.offset(i, 0, -range));
            columns.add(center.offset(range, 0, i));
            columns.add(center.offset(-i, 0, range));
            columns.add(center.offset(-range, 0, -i));
        }

        return columns;
    }

    private boolean isFree(AABB box) {
        return this.level().noBlockCollision(null, box);
    }

    private static AABB box(Point feet) {
        return new AABB(
            feet.x() - HALF_WIDTH, feet.y(), feet.z() - HALF_WIDTH, feet.x() + HALF_WIDTH, feet.y() + HEIGHT, feet.z() + HALF_WIDTH
        );
    }

    private Level level() {
        return this.player.level();
    }
}
