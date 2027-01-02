package cn.leader.module.impl.combat.velocity;

import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.module.impl.movement.speed.DashSession;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.IMinecraft;
import cn.leader.util.Util;
import cn.leader.util.network.OutboundBuffer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.game.*;

/** The only installed pipeline belongs to the enabled Velocity module in Prediction mode. */
public final class Velocity implements IMinecraft {
    private static final int CORRECTION_TICKS = 2;
    private static volatile Velocity installed;

    private final BoolValue positiveYOnly;
    private final BoolValue guardPriority;
    private final BoolValue stopOnCorrection;
    private final BoolValue fakeCheck;
    private int correctionTicks;
    private boolean hurtAfterCorrection;
    private int pendingMotionTicks;
    private int delayedAttackTicks;
    private int reduceStartTick = -1;
    private boolean guardTurn;
    private final BoolValue debug;
    private int damageWait = -1;
    private int sinceMotion = 100;
    private final BoolValue reduceEnabled;
    private final BoolValue delayEnabled;
    private final NumberValue maxTicks;
    private final BoolValue untilGround;
    private final Delay delay = new Delay();
    private final AttackReduce reduce = new AttackReduce();
    private LocalPlayer player;
    private ClientLevel level;
    private boolean awaitingRotation;

    public Velocity(BoolValue reduceEnabled, BoolValue delayEnabled, NumberValue maxTicks, BoolValue untilGround,
             BoolValue positiveYOnly, BoolValue guardPriority, BoolValue stopOnCorrection,
             BoolValue fakeCheck, BoolValue debug) {
        this.positiveYOnly = positiveYOnly;
        this.guardPriority = guardPriority;
        this.stopOnCorrection = stopOnCorrection;
        this.fakeCheck = fakeCheck;
        this.debug = debug;
        this.reduceEnabled = reduceEnabled;
        this.delayEnabled = delayEnabled;
        this.maxTicks = maxTicks;
        this.untilGround = untilGround;
    }

    static void trace(String message) {
        trace(message, false);
    }

    static void skipped(String message) {
        trace(message, true);
    }

    static void trace(String message, boolean failed) {
        if (installed != null && installed.debug.getValue() && mc.player != null) {
            Util.debug(failed ? "§c" : "§b", failed ? message : "§e" + message);
        }
    }

    public boolean enabled() {
        return installed == this;
    }

    public boolean bufferingInbound() {
        return enabled() && delay.buffering();
    }

    public void enable() {
        reset();
        installed = this;
    }

    public void disable() {
        try {
            if (delay.buffering() && sameSession()) release(false, "module disabled or mode changed");
        } finally {
            reset();
            installed = null;
        }
    }

    public void reset() {
        resetResponse();
        player = null;
        level = null;
    }

    private void resetResponse() {
        clearCorrection();
        reduceStartTick = -1;
        delayedAttackTicks = 0;
        damageWait = -1;
        sinceMotion = 100;
        awaitingRotation = false;
        guardTurn = false;
        delay.reset();
        reduce.reset();
    }

    private void clearCorrection() {
        correctionTicks = 0;
        hurtAfterCorrection = false;
        pendingMotionTicks = 0;
    }

    private boolean sameSession() {
        return player != null && player == mc.player && level != null && level == mc.level
                && player.connection == mc.getConnection() && player.connection.isAcceptingMessages();
    }

    private boolean ready() {
        if (!sameSession()) {
            reset();
            if (mc.player == null || mc.level == null || mc.player.connection != mc.getConnection()
                    || !mc.player.connection.isAcceptingMessages()) return false;
            player = mc.player;
            level = mc.level;
            delay.bind(player.connection.getConnection());
        }
        if (player.isDeadOrDying() || player.isSpectator()) {
            if (delay.buffering()) release(false, "player dead or spectating");
            reset();
            return false;
        }
        if (delay.buffering() && !delayEnabled.getValue()) release(false, "Delay disabled");
        return sameSession();
    }

    public static void disconnect() {
        OutboundBuffer.disconnect();
        if (installed != null) installed.reset();
    }

    public static void yieldForAntiVoid() {
        Velocity pipeline = installed;
        if (pipeline == null) return;
        try {
            if (pipeline.delay.buffering() && pipeline.sameSession()) {
                pipeline.release(false, "AntiVoid took over");
            }
        } finally {
            // Also discard any click waiting on this tick's rotation callback.
            pipeline.reset();
        }
    }

    // Let a guard use this tick without handing its movement over to Speed or Flight.
    public static boolean reservesMovement() {
        return responseActive() || (mc.isSameThread() && OutboundBuffer.reserved());
    }

    public static boolean ownsActions() {
        return (actionWindowActive() && !installed.guardTurn) || (mc.isSameThread() && OutboundBuffer.reserved());
    }

    // Forward input still prepares sprint during Delay, independently of outgoing actions.
    public static boolean windowActive() {
        return responseActive() && !installed.guardTurn;
    }

    private boolean reducing() {
        return reduceEnabled.getValue() && reduce.active();
    }

    private void armReduce() {
        instance.getModuleManager().getModule(KillAura.class).beforeReduce();
        reduceStartTick = player.tickCount;
        reduce.arm();
    }

    // The pause starts on the opening tick and can outlast action ownership.
    public static boolean withinReducePause(int duration) {
        Velocity pipeline = installed;
        if (pipeline == null || pipeline.reduceStartTick < 0 || !pipeline.sameSession()
                || !pipeline.reduceEnabled.getValue()) return false;
        int age = pipeline.player.tickCount - pipeline.reduceStartTick;
        return age >= 0 && age < duration;
    }

    private static boolean actionWindowActive() {
        // Guard priority keeps its existing per-tick arbitration throughout both phases.
        return responseActive() && (installed.guardPriority.getValue() || installed.reducing());
    }

    private static boolean responseActive() {
        Velocity pipeline = installed;
        return pipeline != null && mc.isSameThread() && pipeline.sameSession() && !AntiVoid.controlsMovement(pipeline.player)
                && (pipeline.delay.buffering() || pipeline.reducing());
    }

    public static boolean allow(Packet<?> packet, PacketListener listener) {
        if (!(listener instanceof ClientPacketListener connection) || installed == null || !mc.isSameThread()
                || connection != mc.getConnection() || packet instanceof ClientboundBundlePacket) return true;
        if (AntiVoid.controlsMovement(mc.player)) return true;
        return installed.receive(packet);
    }

    private boolean receive(Packet<?> packet) {
        if (packet instanceof ClientboundRespawnPacket || packet instanceof ClientboundLoginPacket
                || packet instanceof ClientboundDisconnectPacket || packet instanceof ClientboundStartConfigurationPacket
                || packet instanceof ClientboundTransferPacket) {
            reset();
            return true;
        }
        if (!ready()) {
            if (mc.player != null && packet instanceof ClientboundSetEntityMotionPacket m && m.id() == mc.player.getId())
                skipped("Knockback skipped · " + (mc.player.isSpectator() ? "spectating" : mc.player.isDeadOrDying() ? "player dead" : "session unavailable"));
            return true;
        }
        // Dash handles the original packet later in ClientPacketListener. Do not
        // queue it here or let a later damage signal arm Reduce for the same hit.
        if (dashBusy()) {
            if (debug.getValue() && packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId()) {
                skipped("Delay / AttackReduce skipped · Dash took over");
            }
            return true;
        }
        // Observe the original receive order, including packets waiting in the Delay FIFO.
        if (!fakeCheck.getValue()) clearCorrection();
        if ((packet instanceof ClientboundDamageEventPacket d && d.entityId() == player.getId())
                || (packet instanceof ClientboundHurtAnimationPacket h && h.id() == player.getId())
                || (packet instanceof ClientboundSetHealthPacket s && s.getHealth() < player.getHealth())
                || (packet instanceof ClientboundEntityEventPacket e && e.getEventId() == 2 && e.getEntity(level) == player)) {
            if (correctionTicks > 0) confirmHurt();
            if (debug.getValue() && sinceMotion > 2) damageWait = 3;
        }
        if (packet instanceof ClientboundPlayerPositionPacket) {
            clearCorrection();
            damageWait = -1;
            boolean keep = !stopOnCorrection.getValue() && reduceEnabled.getValue();
            if (delay.buffering()) release(keep && !fakeCheck.getValue(), "position correction");
            if (keep && reduce.active() && canArm()) {
                trace("Position correction · keeping the AttackReduce window open");
            } else {
                if (reduce.active()) skipped("AttackReduce stopped · position correction");
                resetResponse();
            }
            // Keep the session binding so the next packet cannot erase the correction window.
            if (sameSession()) {
                delay.bind(player.connection.getConnection());
                if (fakeCheck.getValue()) correctionTicks = CORRECTION_TICKS;
            }
            return true;
        }
        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId()) {
            damageWait = -1;
            sinceMotion = 0;
            var v = motion.movement();
            if (debug.getValue()) trace(String.format(java.util.Locale.ROOT, "Local player velocity packet · horizontal %.4f Y %.4f", Math.hypot(v.x, v.z), v.y));
            int count = confirmedWindow(motion);
            if (count > 0) {
                // A clutch can bypass the first Delay. A later one must not arm Reduce
                // while its impulse is still queued behind the first.
                boolean checking = fakeCheck.getValue();
                boolean canBypass = !delay.buffering() || (guardPriority.getValue() && !checking);
                boolean direct = !delayEnabled.getValue() || (canBypass && scaffold().holdingMovement());
                // A delayed hit discarded by a correction must not resize the previous active window.
                if (direct || !checking) {
                    delayedAttackTicks = 0;
                    reduce.observe(count);
                }
                if (direct) {
                    skipped("Delay skipped · " + (!delayEnabled.getValue() ? "disabled" : "Scaffold is holding movement"));
                    if (reduceEnabled.getValue()) armReduce();
                    else skipped("AttackReduce disabled");
                } else if (!Delay.essential(packet)) {
                    trace(delay.buffering() ? "Delay · new hit updated the window without resetting the timer" :
                            "Delay started · limit " + maxTicks.getValue().intValue() + "t · " +
                            (untilGround.getValue() && !scaffold().isEnabled() ? "waiting to land" : "waiting to sprint"));
                    if (checking) delayedAttackTicks = count;
                    if (!delay.buffering()) Backtrack.yieldInbound();
                    delay.start();
                } else {
                    skipped("Delay / AttackReduce skipped · " + (player.tickCount <= 60 ? "time since spawn " + player.tickCount + "/60t" : "loading terrain"));
                }
                if (actionWindowActive()) choosePriority(true);
            }
        }
        if (!delay.buffering() || Delay.essential(packet)) return true;
        delay.enqueue(packet);
        if (delay.full()) release(true, "queue full");
        return false;
    }

    private int confirmedWindow(ClientboundSetEntityMotionPacket motion) {
        int ticks = AttackReduce.window(player, motion.movement(), positiveYOnly.getValue());
        if (correctionTicks == 0) return ticks;
        // Only the latest local impulse can match a late notification, even if
        // the newer motion is too weak or otherwise ineligible for Reduce.
        pendingMotionTicks = 0;
        if (ticks == 0) {
            hurtAfterCorrection = false;
            return 0;
        }
        if (hurtAfterCorrection) {
            clearCorrection();
            return ticks;
        }
        // A correction can carry a motion update. Let vanilla apply it once, and
        // remember only the attack window in case the damage notification follows.
        if (reduceEnabled.getValue() && (!delayEnabled.getValue() || !Delay.essential(motion))) {
            pendingMotionTicks = ticks;
            trace("Fake Check · waiting for a damage event after position correction");
        }
        return 0;
    }

    private void confirmHurt() {
        if (pendingMotionTicks == 0) {
            hurtAfterCorrection = true;
            return;
        }
        int ticks = pendingMotionTicks;
        clearCorrection();
        if (!canArm()) return;
        trace("Fake Check · late damage event received after position correction");
        reduce.observe(ticks);
        armReduce();
        choosePriority(true);
    }

    private static Scaffold scaffold() {
        return instance.getModuleManager().getModule(Scaffold.class);
    }

    // Once a guard has the turn, do not steal its release/use pair midway through the tick.
    private void choosePriority(boolean newImpulse) {
        if (guardTurn) return;
        if (guardPriority.getValue()) {
            var modules = instance.getModuleManager();
            String reason = modules.getModule(KillAura.class).needsGuardTurn() ? "AutoBlock"
                    : modules.getModule(NoSlow.class).needsGuardTurn() ? "NoSlow" : null;
            if (reason != null) {
                guardTurn = true;
                awaitingRotation = false;
                OutboundBuffer.tick(false);
                skipped("Prediction yielded this tick · " + reason + " has priority");
                return;
            }
        }
        if (!OutboundBuffer.reserved() || (newImpulse && guardPriority.getValue())) takePriority();
    }

    private void takePriority() {
        var modules = instance.getModuleManager();
        // Finish previous ordered writes before the new attack. A competing module
        // must not postpone release by withholding sprint or taking the use slot.
        OutboundBuffer.reserve(player.connection.getConnection());
        modules.getModule(NoSlow.class).yieldForAutoBlock();
        modules.getModule(KillAura.class).yieldForVelocity();
        scaffold().yieldForVelocity();
    }

    private boolean dashBusy() {
        if (!DashSession.away()) return false;
        clearCorrection();
        damageWait = -1;
        return true;
    }

    private boolean canArm() {
        return enabled() && sameSession() && !AntiVoid.controlsMovement(player)
                && !DashSession.away() && player.isAlive() && !player.isSpectator() && reduceEnabled.getValue();
    }

    private void release(boolean arm, String reason) {
        trace("Delay released · " + reason + " · " + delay.summary(), !arm);
        int ticks = delayedAttackTicks;
        delayedAttackTicks = 0;
        // Finish older outbound writes before replay can generate replies or deliver knockback.
        // Delay-only operation and cancellation paths never take over a guard's queue.
        ClientPacketListener listener = player.connection;
        if (arm && canArm()) {
            // Replay dispatches receive events before the player's UpdateEvent.
            // Hand off sprint first, but only start the clock after a successful replay.
            instance.getModuleManager().getModule(KillAura.class).beforeReduce();
            if (!guardPriority.getValue() && !guardTurn && !OutboundBuffer.reserved()) takePriority();
        }
        delay.release(listener, this::sameSession);
        // Replaying the batch can invalidate the player or connection.
        if (arm && canArm()) {
            if (ticks > 0) reduce.observe(ticks);
            armReduce();
        } else if (arm) skipped("AttackReduce skipped · " + (!reduceEnabled.getValue() ? "disabled" : "invalid player or session"));
    }

    public static void tick() {
        Velocity pipeline = installed;
        if (AntiVoid.controlsMovement(mc.player)) {
            OutboundBuffer.tick(false);
            return;
        }
        boolean staged = pipeline != null && !pipeline.guardPriority.getValue();
        // With guard priority enabled, preserve the original tick-head arbitration.
        if (!staged) OutboundBuffer.tick(responseActive());
        if (pipeline == null) return;
        pipeline.guardTurn = false;
        pipeline.advance();
        // Expiry can leave a second Delay in progress. Return the guard's turn immediately.
        boolean actions = actionWindowActive();
        if (staged) OutboundBuffer.tick(actions);
        if (actions) pipeline.choosePriority(false);
    }

    private void advance() {
        if (awaitingRotation) skipped("AttackReduce skipped · no rotation callback this tick");
        // A paused/skipped player tick cannot carry an input into the next tick.
        awaitingRotation = false;
        if (!ready() || dashBusy()) return;
        if (correctionTicks > 0 && (!fakeCheck.getValue() || --correctionTicks == 0)) {
            if (pendingMotionTicks > 0 && fakeCheck.getValue()) skipped("Fake Check · ignored velocity from position correction");
            clearCorrection();
        }
        if (debug.getValue()) {
            if (damageWait > 0 && --damageWait == 0) skipped("No local player velocity packet within 3 ticks of taking damage");
        } else damageWait = -1;
        if (sinceMotion < 100) sinceMotion++;
        // Parent advances the old response before Buffer releases a new one at age zero.
        if (!reduceEnabled.getValue()) reduceStartTick = -1;
        reduce.tick(reduceEnabled.getValue());
        if (delay.buffering()) {
            String reason = delay.releaseReason(player, maxTicks.getValue().intValue(),
                    untilGround.getValue() && !scaffold().isEnabled());
            if (reason != null) release(true, reason);
        }
    }

    public static void click() {
        Velocity pipeline = installed;
        if (!actionWindowActive()) return;
        // Key state or a target may have changed since the tick head.
        pipeline.choosePriority(false);
        if (pipeline.guardTurn || !pipeline.reduceEnabled.getValue() || !pipeline.reduce.active()
                || !pipeline.ready()) return;
        // Keybinds run before LocalPlayer.tick. After a delayed batch the previous aim may
        // already miss, so use this tick's committed rotation when KillAura is tracking.
        if (instance.getModuleManager().getModule(KillAura.class).isEnabled()) {
            pipeline.awaitingRotation = true;
        } else {
            pipeline.reduce.click(pipeline.player);
        }
    }

    public void afterRotation(boolean cancelled) {
        if (!awaitingRotation) return;
        awaitingRotation = false;
        if (cancelled || mc.gui.screen() != null) skipped("AttackReduce skipped · " + (cancelled ? "update event cancelled" : "screen open"));
        if (cancelled || !enabled() || !sameSession() || mc.gui.screen() != null
                || !reduceEnabled.getValue() || !reduce.active() || !ready()) return;
        choosePriority(false);
        if (!guardTurn) reduce.click(player);
    }

    public static void movementWritten(Connection connection, boolean ground) {
        Velocity pipeline = installed;
        if (pipeline != null) pipeline.delay.movement(connection, ground);
    }

    public static void submitted(Packet<?> packet) {
        Velocity pipeline = installed;
        if (pipeline == null || !mc.isSameThread() || !pipeline.sameSession()) return;
        pipeline.reduce.sent(packet);
    }
}
