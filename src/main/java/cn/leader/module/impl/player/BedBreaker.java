package cn.leader.module.impl.player;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.RenderSkiaEvent;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.phys.AABB;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

import java.util.*;

public final class BedBreaker extends Module {
    private final NumberValue range = new NumberValue("Scan Range", 6, 2, 10, .5F);
    private final NumberValue layers = new NumberValue("Max Layers", 3, 1, 5);
    private final ModeValue team = new ModeValue("Own Bed", "Auto", "Auto", "white", "orange", "magenta",
            "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue",
            "brown", "green", "red", "black");

    private final ModeValue render = new ModeValue("Render", "Both", "World", "Bar", "Both", "Off");
    private final ModeValue barStyle = new ModeValue("Bar Style", "Liquid",
            () -> render.is("Bar") || render.is("Both"), "Liquid", "Flow");
    private final NumberValue glowStrength = new NumberValue("Glow Strength", 100, 0, 200, 5,
            () -> !render.is("Off"));
    private final BedRender visual = new BedRender();

    private record Bed(BlockPos foot, BlockPos head) {
        double distance(Vec3 eye) {
            return Math.min(eye.distanceToSqr(Vec3.atCenterOf(foot)), eye.distanceToSqr(Vec3.atCenterOf(head)));
        }
    }
    private record Tool(int slot, double cost) {}

    private final List<Bed> beds = new ArrayList<>();
    private int nextScan;
    private LocalPlayer owner;
    private Bed target;
    private BedAim.Look planned;
    private BlockPos mining;
    private boolean dispatching;
    private long lastMine;
    private int saved = -1, selected = -1;

    public BedBreaker() {
        super("BedBreaker", Category.Player);
        setDescription("Mine exposed enemy beds or their cover. Set Own Bed if the scoreboard lacks a team color.");
    }

    private boolean enemy(DyeColor color) {
        if (!team.is("Auto")) return !team.is(color.getSerializedName());
        PlayerTeam group = null;
        if (mc.player != null) {
            group = mc.player.getTeam();
        }
        if (group == null || group.getColor().isEmpty()) return false;
        // Protect both common wool variants for ambiguous scoreboard colors.
        return switch (group.getColor().get()) {
            case RED, DARK_RED -> color != DyeColor.RED;
            case BLUE, DARK_BLUE -> color != DyeColor.BLUE && color != DyeColor.LIGHT_BLUE;
            case AQUA, DARK_AQUA -> color != DyeColor.CYAN && color != DyeColor.LIGHT_BLUE;
            case GREEN, DARK_GREEN -> color != DyeColor.GREEN && color != DyeColor.LIME;
            case LIGHT_PURPLE -> color != DyeColor.PINK && color != DyeColor.MAGENTA;
            case DARK_PURPLE -> color != DyeColor.PURPLE && color != DyeColor.MAGENTA;
            case GRAY, DARK_GRAY -> color != DyeColor.LIGHT_GRAY && color != DyeColor.GRAY;
            case GOLD -> color != DyeColor.ORANGE && color != DyeColor.YELLOW;
            case YELLOW -> color != DyeColor.YELLOW;
            case WHITE -> color != DyeColor.WHITE;
            case BLACK -> color != DyeColor.BLACK;
        };
    }

    private boolean valid(Bed bed) {
        if (bed == null) return false;
        BlockState foot = mc.level.getBlockState(bed.foot), head = mc.level.getBlockState(bed.head);
        return foot.getBlock() instanceof BedBlock block && enemy(block.getColor())
                && head.is(block) && foot.getValue(BedBlock.PART) == BedPart.FOOT
                && head.getValue(BedBlock.PART) == BedPart.HEAD
                && foot.getValue(BedBlock.FACING) == head.getValue(BedBlock.FACING)
                && bed.foot.relative(foot.getValue(BedBlock.FACING)).equals(bed.head)
                && bed.distance(mc.player.getEyePosition()) <= range.getValue() * range.getValue();
    }

    private void scan() {
        beds.clear();
        int r = (int) Math.ceil(range.getValue()) + 1;
        BlockPos center = BlockPos.containing(mc.player.getEyePosition());
        int minX = SectionPos.blockToSectionCoord(center.getX() - r);
        int maxX = SectionPos.blockToSectionCoord(center.getX() + r);
        int minZ = SectionPos.blockToSectionCoord(center.getZ() - r);
        int maxZ = SectionPos.blockToSectionCoord(center.getZ() + r);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = mc.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                // Block updates may arrive before a bed entity is present in the client chunk.
                int x0 = Math.max(x * 16, center.getX() - r), x1 = Math.min(x * 16 + 15, center.getX() + r);
                int z0 = Math.max(z * 16, center.getZ() - r), z1 = Math.min(z * 16 + 15, center.getZ() + r);
                for (BlockPos pos : BlockPos.betweenClosed(x0, center.getY() - r, z0, x1, center.getY() + r, z1)) {
                    BlockState state = chunk.getBlockState(pos);
                    if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART) != BedPart.FOOT) continue;
                    Bed bed = new Bed(pos.immutable(), pos.relative(state.getValue(BedBlock.FACING)));
                    if (valid(bed)) beds.add(bed);
                }
            }
        }
        beds.sort(Comparator.comparingDouble(b -> b.distance(mc.player.getEyePosition())));
        nextScan = mc.player.tickCount + 5;
    }

    private Tool tool(BlockState state, BlockPos pos) {
        var inv = mc.player.getInventory();
        int current = inv.getSelectedSlot(), best = current;
        double fastest = 0;
        var efficiency = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY);
        for (int i = 0; i < 9; i++) {
            int slot = (current + i) % 9;
            var item = inv.getItem(slot);
            double speed = item.getDestroySpeed(state);
            if (speed > 1) {
                int level = EnchantmentHelper.getItemEnchantmentLevel(efficiency, item);
                if (level > 0) speed += level * level + 1;
            }
            speed /= state.requiresCorrectToolForDrops() && !item.isCorrectToolForDrops(state) ? 100 : 30;
            if (speed > fastest) {
                best = slot;
                fastest = speed;
            }
        }
        return new Tool(best, state.getDestroySpeed(mc.level, pos) / fastest);
    }

    private boolean breakable(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return !state.isAir() && state.getDestroySpeed(mc.level, pos) >= 0
                && mc.level.getWorldBorder().isWithinBounds(pos)
                && !mc.player.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode());
    }

    // Only mine connected cover above or beside the bed, never the floor or a detached wall.
    private boolean cover(Bed bed, BlockPos start) {
        if (start.getY() < bed.foot.getY() || mc.level.getBlockState(start).getBlock() instanceof BedBlock) return false;
        int limit = layers.getValue().intValue();
        int distance = Math.min(start.distManhattan(bed.foot), start.distManhattan(bed.head));
        if (distance > limit) return false;
        if (distance == 1) return true;
        Set<BlockPos> seen = new HashSet<>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(start);
        seen.add(start);
        for (int depth = 0; depth < limit; depth++) {
            for (int n = queue.size(); n > 0; n--) {
                BlockPos from = queue.remove();
                for (Direction dir : Direction.values()) {
                    BlockPos p = from.relative(dir);
                    if (p.equals(bed.foot) || p.equals(bed.head)) return true;
                    if (p.getY() < bed.foot.getY() || !seen.add(p)) continue;
                    BlockState s = mc.level.getBlockState(p);
                    if (!(s.getBlock() instanceof BedBlock) && !s.getShape(mc.level, p).isEmpty()
                            && s.getDestroySpeed(mc.level, p) >= 0) queue.add(p);
                }
            }
        }
        return false;
    }

    private record Route(BlockPos first, int blocks, double ticks, int height) {
        boolean betterThan(Route other) {
            if (other == null) return true;
            if (blocks != other.blocks) return blocks < other.blocks;
            if (ticks != other.ticks) return ticks < other.ticks;
            return height < other.height;
        }
    }

    private static final double[] ACROSS = {.5, .02, .98};
    private static final double[] HEIGHTS = {.21, .38, .55};

    private BedAim.Look plan(Bed bed, Vec3 eye) {
        double reach = mc.player.blockInteractionRange();
        var aim = new BedAim(eye, reach);
        for (BlockPos half : List.of(bed.foot, bed.head)) {
            BedAim.Look look = aim.find(half);
            if (look != null && breakable(half)) return look;
        }
        // Compare complete sight lines to the mattress. A ray through the upper block
        // can also pass through the lower one, even when a lower ray needs only one cut.
        if (aim.obstacles().isEmpty()) return null;
        Map<BlockPos, Double> costs = new HashMap<>();
        Map<BlockPos, Route> routes = new LinkedHashMap<>();
        for (BlockPos half : List.of(bed.foot, bed.head)) {
            for (double y : HEIGHTS) for (double x : ACROSS) for (double z : ACROSS) {
                Vec3 end = Vec3.atLowerCornerOf(half).add(x, y, z);
                Route route = route(bed, eye, end, costs);
                if (route != null && route.betterThan(routes.get(route.first))) routes.put(route.first, route);
            }
        }
        Route best = null;
        BedAim.Look chosen = null;
        for (Route route : routes.values()) {
            if (!route.betterThan(best)) continue;
            var look = new BedAim(eye, reach).find(route.first);
            if (look != null) {
                best = route;
                chosen = look;
            }
        }
        return chosen;
    }

    private Route route(Bed bed, Vec3 eye, Vec3 end, Map<BlockPos, Double> costs) {
        var context = new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player);
        var path = new ArrayList<BlockPos>(4);
        boolean reachesBed = BlockGetter.traverseBlocks(eye, end, context, (ray, cell) -> {
            BlockState state = mc.level.getBlockState(cell);
            if (state.isAir()) return null;
            var shape = ray.getBlockShape(state, mc.level, cell);
            if (shape.isEmpty()) return null;
            if (cell.equals(bed.foot) || cell.equals(bed.head)) return true;
            if (shape.clip(eye, end, cell) == null) return null;
            BlockPos pos = cell.immutable();
            double cost = costs.computeIfAbsent(pos, p -> {
                if (!breakable(p) || !cover(bed, p)) return Double.POSITIVE_INFINITY;
                return Math.ceil(tool(state, p).cost);
            });
            if (!Double.isFinite(cost)) return false;
            path.add(pos);
            return null;
        }, ray -> false);
        if (!reachesBed || path.isEmpty()) return null;
        double ticks = 0;
        for (BlockPos p : path) ticks += costs.get(p);
        BlockPos first = path.getFirst();
        if (first.equals(mining) && ownsMining())
            ticks -= costs.get(first) * ((MultiPlayerGameModeAccessor) mc.gameMode).leader$destroyProgress();
        return new Route(first, path.size(), ticks, first.getY() - bed.foot.getY());
    }

    private boolean ready() {
        return mc.player != null && mc.level != null && mc.gameMode != null && mc.gui.screen() == null
                && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isCreative() && !mc.player.isPassenger()
                && !mc.player.isUsingItem() && !mc.options.keyUse.isDown() && !mc.options.keyAttack.isDown()
                && !BlinkUtils.blinking() && !ActionWindow.isUsed() && !ActionWindow.attackedThisWindow()
                && !ActionWindow.releasedThisWindow() && (!mc.gameMode.isDestroying() || ownsMining());
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (owner != mc.player) reset();
        owner = mc.player;
        planned = null;
        if (event.isCancelled() || !ready()) {
            release();
            return;
        }
        if (mc.player.tickCount >= nextScan) scan();
        Vec3 eye = mc.player.getEyePosition();
        Vec3 velocity = mc.player.getDeltaMovement();
        // Include fresh knockback before movement. Ground friction has already been applied to horizontal speed.
        Vec3 predicted = eye.add(velocity.x, mc.player.onGround() ? Math.max(0, velocity.y) : velocity.y, velocity.z);
        if (valid(target)) planned = plan(target, predicted);
        if (planned == null) {
            for (Bed bed : beds) {
                if ((bed.equals(target) && eye.equals(predicted)) || !valid(bed)) continue;
                planned = plan(bed, eye);
                if (planned != null) {
                    target = bed;
                    break;
                }
            }
        }
        if (planned == null) {
            release();
            return;
        }
        if (mining != null && !mining.equals(planned.pos())) abort();
        instance.getRotationManager().request(this, new float[]{planned.yaw(), planned.pitch()}, 180,
                MovementCorrection.Silent, SmoothMode.LINEAR, Priority.LOW);
    }

    boolean controlsTool() {
        return dispatching || ownsMining();
    }

    private boolean ownsMining() {
        return owner == mc.player && mining != null && mc.gameMode != null
                && mining.equals(((MultiPlayerGameModeAccessor) mc.gameMode).leader$destroyPosition());
    }

    // Called once in vanilla's held-attack slot, after the preceding movement packet.
    public boolean mine(boolean held) {
        var rotations = instance.getRotationManager();
        if (held || planned == null || owner != mc.player || !ready() || !rotations.isActiveFor(this)
                || !valid(target) || !breakable(planned.pos())) {
            release();
            return false;
        }
        BlockPos pos = planned.pos();
        if (!pos.equals(target.head) && !pos.equals(target.foot) && !cover(target, pos)) {
            release();
            return false;
        }
        float[] sent = rotations.getServerRotation();
        var hit = new BedAim(mc.player.getEyePosition(), mc.player.blockInteractionRange()).confirm(pos, sent[0], sent[1]);
        if (hit == null) {
            release();
            return false;
        }
        var inv = mc.player.getInventory();
        if (selected != -1 && inv.getSelectedSlot() != selected) {
            release();
            return false;
        }
        // A stalled frame can run several catch-up ticks together. Do not advance
        // the local destroy counter multiple times in a single burst.
        long now = System.nanoTime();
        if (now - lastMine < 40_000_000L) return true;
        lastMine = now;
        // Keep tracking the face through knockback, but start a new block after landing.
        if (mining == null && !mc.player.onGround() && mc.player.hurtTime > 0) return true;
        int slot = tool(mc.level.getBlockState(pos), pos).slot;
        if (slot != inv.getSelectedSlot()) {
            if (saved == -1) saved = inv.getSelectedSlot();
            select(slot);
            selected = slot;
        }
        var state = mc.level.getBlockState(pos);
        var shape = state.getShape(mc.level, pos);
        mining = pos;
        dispatching = true;
        try {
            if (mc.gameMode.continueDestroyBlock(pos, hit.getDirection())) mc.player.swing(InteractionHand.MAIN_HAND);
        } finally {
            dispatching = false;
        }
        if (!render.is("Off") && !shape.isEmpty()) {
            if (mc.gameMode.isDestroying() && ownsMining()) {
                visual.sample(pos, shape.bounds().move(pos), ((MultiPlayerGameModeAccessor) mc.gameMode).leader$destroyProgress());
            } else if (mc.level.getBlockState(pos).isAir()) {
                visual.sample(pos, shape.bounds().move(pos), 1F);
            }
        }
        if (!mc.gameMode.isDestroying()) mining = null;
        return true;
    }

    @EventTarget
    public void onHud(RenderSkiaEvent event) {
        if (event.getLayer() == RenderSkiaEvent.Layer.HUD && owner != null && owner == mc.player
                && (render.is("Both") || render.is("Bar"))) {
            visual.hud(event.getCanvas(), barStyle.is("Liquid"), glowStrength.getValue() / 100F);
        }
    }

    public void submit(LevelRenderContext context) {
        if (owner == null || owner != mc.player || mc.level == null || mc.gui.hud.isHidden()
                || !(render.is("World") || render.is("Both"))) return;
        Bed bed = valid(target) ? target : null;
        if (bed == null) {
            for (Bed nearby : beds) {
                if (valid(nearby)) {
                    bed = nearby;
                    break;
                }
            }
        }
        AABB box = null;
        if (bed != null) {
            AABB full = new AABB(bed.foot).minmax(new AABB(bed.head));
            box = full.setMaxY(full.minY + 9D / 16D);
        }
        visual.world(context, box, glowStrength.getValue() / 100F);
    }

    private void select(int slot) {
        mc.player.getInventory().setSelectedSlot(slot);
        ((MultiPlayerGameModeAccessor) mc.gameMode).callSyncSelectedSlot();
    }

    private void abort() {
        if (mining != null) visual.clear();
        if (ownsMining() && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        mining = null;
    }

    private void release() {
        abort();
        if (saved >= 0 && owner != null && owner == mc.player && mc.gameMode != null
                && owner.getInventory().getSelectedSlot() == selected) {
            // Let the vanilla game mode sync restoration on its next input tick, even
            // if the module was disabled by a GUI or an end-of-tick callback.
            owner.getInventory().setSelectedSlot(saved);
        }
        saved = selected = -1;
        target = null;
        planned = null;
        instance.getRotationManager().clearRequest(this);
    }

    private void reset() {
        release();
        visual.clear();
        owner = null;
        beds.clear();
        nextScan = 0;
        lastMine = 0;
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }
}
