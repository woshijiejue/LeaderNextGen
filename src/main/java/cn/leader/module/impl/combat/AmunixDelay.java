package cn.leader.module.impl.combat;

import net.minecraft.network.Connection;
import cn.leader.util.IMinecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;

/** Client-thread FIFO, entered before Packet.handle (also for individual bundle entries). */
final class AmunixDelay implements IMinecraft {
    private static final int CAPACITY = 131072;
    private final ArrayDeque<Packet<? super ClientGamePacketListener>> packets = new ArrayDeque<>();
    private int ticks = -1;
    // Netty only touches this session snapshot, never the player or the inbound FIFO.
    private volatile GroundReport report;

    private static final class GroundReport {
        final Connection connection;
        volatile boolean grounded;

        GroundReport(Connection connection) {
            this.connection = connection;
        }
    }

    void bind(Connection connection) {
        report = new GroundReport(connection);
    }

    boolean buffering() {
        return ticks >= 0;
    }

    void start() {
        if (!buffering()) ticks = 0;
    }

    void movement(Connection connection, boolean onGround) {
        GroundReport current = report;
        if (current != null && current.connection == connection) current.grounded = onGround;
    }

    String summary() {
        return ticks + "t / " + packets.size() + " 包";
    }

    String releaseReason(LocalPlayer player, int limit, boolean untilGround) {
        if (++ticks >= limit) return "达到上限";
        if (cantSprint(player)) return "无法疾跑";
        if (!untilGround) return AmunixAttackReduce.sprinting(player) ? "疾跑就绪" : null;
        GroundReport current = report;
        return current != null && current.grounded && player.onGround() ? "本地和上报均落地" : null;
    }

    private static boolean cantSprint(LocalPlayer player) {
        return player.hasEffect(MobEffects.BLINDNESS) || player.hasEffect(MobEffects.SLOWNESS)
                || player.isCrouching() || player.isVisuallyCrawling()
                || (!player.isPassenger() && player.getFoodData().getFoodLevel() <= 6 && !player.getAbilities().mayfly);
    }

    boolean full() {
        return packets.size() >= CAPACITY;
    }

    @SuppressWarnings("unchecked")
    void enqueue(Packet<?> packet) {
        // Both injections check the original listener and only pass packets addressed to it.
        packets.addLast((Packet<? super ClientGamePacketListener>) packet);
    }

    void release(ClientPacketListener listener, BooleanSupplier sameSession) {
        try {
            while (!packets.isEmpty() && sameSession.getAsBoolean()) {
                var packet = packets.removeFirst();
                if (!listener.shouldHandleMessage(packet)) continue;
                try {
                    // Bypass the queue hook, keeping vanilla delivery and Leader's receive event exactly once.
                    packet.handle(listener);
                } catch (Exception error) {
                    listener.onPacketError(packet, error);
                }
            }
        } finally {
            packets.clear();
            ticks = -1;
        }
    }

    void reset() {
        packets.clear();
        ticks = -1;
        report = null;
    }

    static boolean essential(Packet<?> packet) {
        return mc.gui.screen() instanceof LevelLoadingScreen || mc.player.tickCount <= 60
                || packet instanceof ClientboundServerDataPacket || packet instanceof ClientboundPlayerInfoUpdatePacket
                || packet instanceof ClientboundLevelChunkWithLightPacket || packet instanceof ClientboundMapItemDataPacket
                || packet instanceof ClientboundSetDefaultSpawnPositionPacket || packet instanceof ClientboundSystemChatPacket
                || packet instanceof ClientboundSetTitleTextPacket || packet instanceof ClientboundSetSubtitleTextPacket
                || packet instanceof ClientboundRemoveEntitiesPacket || packet instanceof ClientboundSetHealthPacket
                || packet instanceof ClientboundSoundPacket || packet instanceof ClientboundSetPlayerTeamPacket
                || packet instanceof ClientboundAddEntityPacket
                || packet instanceof ClientboundEntityEventPacket event && event.getEventId() == 2
                    && event.getEntity(mc.level) instanceof LivingEntity;
    }
}
