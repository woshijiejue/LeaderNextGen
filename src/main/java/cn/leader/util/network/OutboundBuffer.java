package cn.leader.util.network;

import cn.leader.util.IMinecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;

import java.util.ArrayDeque;

/** One queue for the active play connection. Replay bypasses the event bus and keeps each listener. */
public final class OutboundBuffer implements IMinecraft {
    private static final ArrayDeque<Runnable> writes = new ArrayDeque<>();
    private static Connection connection;
    private static LocalPlayer player;
    private static ClientLevel level;
    // AntiVoid owns its own rollback queue. This token excludes every competing writer.
    private static final Object ANTI_VOID = new Object();
    private static Object owner;
    private static boolean reserved;
    private static boolean draining;

    private OutboundBuffer() {}

    private static boolean current() {
        return connection != null && player == mc.player && level == mc.level
                && player.connection == mc.getConnection() && player.connection.getConnection() == connection
                && player.connection.isAcceptingMessages();
    }

    public static synchronized void disconnect() {
        writes.clear();
        owner = null;
        reserved = false;
        player = null;
        level = null;
        connection = null;
    }

    private static boolean bind(Connection target) {
        if (connection != null && !current()) disconnect();
        if (target == null || mc.player == null || mc.level == null || mc.player.connection != mc.getConnection()
                || mc.player.connection.getConnection() != target || !mc.player.connection.isAcceptingMessages()) return false;
        player = mc.player;
        level = mc.level;
        connection = target;
        return true;
    }

    static synchronized boolean begin(Connection target, Object requester) {
        if (draining || !bind(target) || reserved || owner != null || requester == null) return false;
        owner = requester;
        return true;
    }

    static synchronized boolean owns(Object requester) {
        return requester != null && owner == requester && current();
    }

    static synchronized int size(Object requester) {
        return owns(requester) ? writes.size() : 0;
    }

    public static synchronized boolean beginAntiVoid(Connection target) {
        if (draining || !bind(target) || owner == ANTI_VOID) return false;
        finish(owner, true);
        if (connection != target || !current()) return false;
        reserved = false;
        owner = ANTI_VOID;
        return true;
    }

    public static synchronized void endAntiVoid(Connection target) {
        if (connection == target && owner == ANTI_VOID) owner = null;
    }

    public static synchronized void reserve(Connection target) {
        if (draining || !bind(target) || owner == ANTI_VOID) return;
        reserved = true;
        finish(owner, true);
    }

    public static synchronized boolean reserved() {
        return reserved && current();
    }

    public static synchronized void tick(boolean active) {
        if (connection != null && !current()) disconnect();
        else if (!active) reserved = false;
    }

    // Called only after every event listener had the chance to cancel the send.
    public static synchronized boolean enqueue(Connection target, Packet<?> packet, Object inventoryOwner, Runnable write) {
        if (draining || (owner == null && inventoryOwner == null) || !bind(target)
                || owner == ANTI_VOID || reserved) return false;
        if (owner == null && inventoryOwner != null) owner = inventoryOwner;
        if (owner == null) return false;
        if (owner instanceof GuardBlink guard) {
            if (!guard.accepts(packet, writes.size())) {
                finish(guard, true);
                return false;
            }
        } else if (owner instanceof BlinkUtils.Hold hold) {
            if (!hold.accepts(packet)) return false;
        } else if (owner != inventoryOwner) return false;
        writes.addLast(write);
        return true;
    }

    public static synchronized void finish(Object requester, boolean replay) {
        if (requester == null || owner != requester) return;
        // Detach before invoking any write. Even reentrant requests cannot acquire during handoff.
        owner = null;
        draining = true;
        Connection target = connection;
        try {
            if (replay) {
                while (!writes.isEmpty() && current()) writes.removeFirst().run();
            }
        } finally {
            writes.clear();
            try {
                if (replay && target.isConnected()) target.flushChannel();
            } finally {
                draining = false;
            }
        }
    }
}
