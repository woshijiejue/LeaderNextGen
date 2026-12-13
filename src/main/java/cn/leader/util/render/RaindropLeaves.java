package cn.leader.util.render;

import cn.leader.util.IMinecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class RaindropLeaves implements IMinecraft {
    private static final int MAX_LEAVES = 24;
    private static final int[] COLORS = {0xFF202C2B, 0xFF303B2E, 0xFF42372D, 0xFF333E44};
    private static final List<Particle> leaves = new ArrayList<>(MAX_LEAVES);
    private static final Random wind = new Random();
    private static ClientLevel activeLevel;
    private static int cameraCut;

    public static void tick() {
        var level = mc.level;
        var player = mc.player;
        if (!RaindropTheme.leaves() || player == null || level == null || player.isSpectator()
                || Atmosphere.sceneRainStrength(level, level.getRainLevel(1F)) <= 0F) {
            clear();
            return;
        }
        if (level != activeLevel || cameraCut != Atmosphere.cameraCut()) {
            clear();
            activeLevel = level;
            cameraCut = Atmosphere.cameraCut();
        }
        if (mc.isPaused()) return;
        leaves.removeIf(particle -> !particle.isAlive());
        var camera = mc.gameRenderer.mainCamera();
        if (camera.getFluidInCamera() != FogType.NONE || player.tickCount % 5 != 0 || leaves.size() >= MAX_LEAVES) return;

        Vec3 eye = camera.position();
        for (int attempt = 0; attempt < 5; attempt++) {
            double angle = wind.nextDouble() * Math.PI * 2D;
            double radius = 4.5D + wind.nextDouble() * 11D;
            double x = eye.x + Math.cos(angle) * radius - 1.8D;
            double z = eye.z + Math.sin(angle) * radius;
            double y = eye.y + 1D + wind.nextDouble() * 4.8D;
            BlockPos pos = BlockPos.containing(x, y, z);
            if (!level.isLoaded(pos) || level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY()
                    || !level.getBlockState(pos).isAir()) continue;
            var tint = ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, COLORS[wind.nextInt(COLORS.length)]);
            Particle leaf = mc.particleEngine.createParticle(tint, x, y, z, 0, 0, 0);
            if (leaf == null) return;
            leaf.scale(0.34F + wind.nextFloat() * 0.40F);
            leaf.setParticleSpeed(0.032D + wind.nextDouble() * 0.045D, -0.012D - wind.nextDouble() * 0.02D,
                    -0.017D + wind.nextDouble() * 0.026D);
            leaves.add(leaf);
            return;
        }
    }

    private static void clear() {
        if (activeLevel == null && leaves.isEmpty()) return;
        for (Particle leaf : leaves) leaf.remove();
        leaves.clear();
        activeLevel = null;
    }

    private RaindropLeaves() {}
}
