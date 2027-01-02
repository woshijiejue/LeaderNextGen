package cn.leader.module.impl.combat;

import cn.leader.Client;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.backtrack.BacktrackGeometry;
import cn.leader.module.impl.combat.backtrack.BacktrackWindow;
import cn.leader.module.impl.combat.killaura.AuraTeams;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.module.impl.player.AntiBot;
import cn.leader.module.impl.visual.ChestESP;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.clickgui.ClickGUIScreen;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;

/** OpenB4's inbound hold, evaluated on the client thread after both Velocity gates. */
public final class Backtrack extends Module {
    private final NumberValue delay = new NumberValue("Delay", 150, 50, 1500, 50);
    private final NumberValue distanceMin = new NumberValue("Distance (min)", 2.7F, 0, 8, .1F);
    private final NumberValue distanceMax = new NumberValue("Distance (max)", 5, 2, 8, .1F);
    private final NumberValue cooldown = new NumberValue("Cooldown", 0, 0, 8, .1F);
    private final NumberValue fov = new NumberValue("FOV", 360, 20, 360, 5);
    private final BoolValue disableAdventure = new BoolValue("Disable adventure", true);
    private final BoolValue disableWhileChasing = new BoolValue("Disable while chasing", false);
    private final BoolValue flushOnDamage = new BoolValue("Flush on damage", true);
    private final BoolValue ignoreTeammates = new BoolValue("Ignore teammates", true);
    private final BoolValue render = new BoolValue("Render", false);
    private final ColorValue boxColor = new ColorValue("Box Color", new Color(0x29F4FF), render::getValue);
    private final NumberValue opacity = new NumberValue("Box Opacity", .37F, .05F, 1, .05F, render::getValue);
    private final BoolValue onlyHittable = new BoolValue("Only hittable", false);
    private final BoolValue onlyMovement = new BoolValue("Only movement", false);
    private final BoolValue weaponOnly = new BoolValue("Weapon only", false);
    // These two belong to Settings in OpenB4.
    private final NumberValue hittableHurtTime = new NumberValue("Hittable hurt time", 3, 0, 8, 1, onlyHittable::getValue);
    private final NumberValue aimClosestPoint = new NumberValue("Aim closest point", 90, 0, 100, 2);

    private static Backtrack active;
    // The only state read by Netty. Never inspect the world, the queue or settings there.
    private static volatile ClientPacketListener directListener;
    private final BacktrackWindow<Packet<? super ClientGamePacketListener>> window = new BacktrackWindow<>();
    private final VecDeltaCodec server = new VecDeltaCodec();
    private ClientPacketListener listener;
    private LivingEntity target;
    private boolean ready, movementMode;

    public Backtrack() {
        super("Backtrack", Category.Combat);
        setDescription("Delay incoming packets while a target moves out of reach");
    }

    @Override
    public void onEnable() {
        active = this;
        movementMode = onlyMovement.getValue();
        updateSettings();
    }

    @Override
    public void onDisable() {
        active = null;
        reset(true);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        disconnect();
    }

    public static void disconnect() {
        if (active != null && active.listener != null) active.reset(false);
    }

    public static void yieldInbound() {
        if (active != null && active.window.holding()) active.reset(true);
    }

    public static void velocityClaimed(Packet<?> packet, boolean buffering) {
        ClientPacketListener bound = directListener;
        if (bound == null) return;
        mc.execute(() -> {
            if (active == null || active.listener != bound || mc.player == null) return;
            if (buffering || active.flushOnDamage.getValue() && packet instanceof ClientboundSetEntityMotionPacket motion
                    && motion.id() == mc.player.getId()) yieldInbound();
        });
    }

    public LivingEntity getTarget() {
        return target;
    }

    public boolean isHolding() {
        return window.holding();
    }

    // Keep-alives and disconnects normally skip PacketProcessor. Preserve their place in
    // the stream when armed, after the legacy Netty gate has had first refusal.
    @SuppressWarnings("unchecked")
    public static boolean scheduleDirect(Packet<?> packet, PacketListener recipient) {
        ClientPacketListener bound = directListener;
        if (bound == null || bound != recipient || !(packet instanceof ClientboundKeepAlivePacket
                || packet instanceof ClientboundDisconnectPacket) || mc.isSameThread()) return false;
        mc.packetProcessor().scheduleIfPossible(bound, (Packet<ClientPacketListener>) packet);
        return true;
    }

    public static boolean allow(Packet<?> packet, PacketListener recipient) {
        Backtrack module = active;
        if (module == null || module.listener != recipient || !mc.isSameThread()
                || packet instanceof ClientboundBundlePacket) return true;
        return module.receive(packet);
    }

    private boolean sameSession(ClientPacketListener connection) {
        return connection != null && mc.player != null && mc.level != null
                && connection == mc.getConnection() && connection.getLevel() == mc.level
                && connection.getConnection().isConnected();
    }

    private void updateSettings() {
        setSuffix(delay.getValue().intValue() + "ms");
        if (distanceMin.getValue() > distanceMax.getValue()) {
            float min = distanceMin.getValue();
            distanceMin.setValue(distanceMax.getValue());
            distanceMax.setValue(min);
        }
        if (movementMode != onlyMovement.getValue()) {
            movementMode = onlyMovement.getValue();
            reset(true);
        }
    }

    public void endTick() {
        updateSettings();
        ClientPacketListener connection = mc.getConnection();
        if (!sameSession(connection) || listener != null && listener != connection) {
            disconnect();
            return;
        }
        if (mc.hasSingleplayerServer() || AntiVoid.controlsMovement(mc.player)
                || getModule(Velocity.class).bufferingInbound()) {
            yieldInbound();
            ready = false;
            directListener = null;
            return;
        }
        LivingEntity found = findTarget();
        if (window.holding()) {
            if (found != target || !targetValid() || serverCloser(server.getBase())) {
                reset(true);
                return;
            }
            window.endTick(packet -> deliver(connection, packet));
        } else {
            // OpenB4 refreshes an idle target only when the scan found a candidate.
            if (found != null) {
                target = found;
                server.setBase(found.getPositionCodec().getBase());
            }
            listener = connection;
            ready = target != null && targetValid();
            directListener = ready ? connection : null;
        }
    }

    private boolean targetValid() {
        if (mc.level.getEntity(target.getId()) != target || target.deathTime != 0) return false;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ClickGUIScreen)) return false;
        if (mc.player.isDeadOrDying() || mc.player.getAbilities().mayfly
                || disableAdventure.getValue() && !mc.player.getAbilities().mayBuild) return false;
        return !weaponOnly.getValue() || mc.player.getMainHandItem().is(ItemTags.SWORDS);
    }

    private boolean valid(LivingEntity entity) {
        if (onlyHittable.getValue() && entity.hurtTime > hittableHurtTime.getValue()) return false;
        return !disableWhileChasing.getValue() || mc.player.distanceToSqr(entity) <= 1
                || BacktrackGeometry.yawDifference(entity.position(), entity.getYRot(), mc.player.position()) <= 90;
    }

    private LivingEntity findTarget() {
        KillAura aura = getModule(KillAura.class);
        LivingEntity preferred = aura.isEnabled() ? aura.getTarget() : null;
        if (preferred != null && valid(preferred)) return preferred;
        AntiBot bots = getModule(AntiBot.class);
        double range = distanceMax.getValue() + 2.5;
        double best = Double.POSITIVE_INFINITY;
        Player found = null;
        for (Player player : mc.level.players()) {
            if (player == mc.player || player.deathTime != 0 || player.isRemoved() || player.getId() == -170
                    || !valid(player) || mc.player.distanceToSqr(player) > range * range) continue;
            double yaw = BacktrackGeometry.yawDifference(mc.player.position(), mc.player.getYRot(), player.position());
            if (yaw > fov.getValue() * .5 || yaw >= best || mc.getPlayerSocialManager().isFriend(player.getUUID())
                    || bots.isEnabled() && bots.isBot(player)
                    || ignoreTeammates.getValue() && AuraTeams.sameTeam(mc.player, player)) continue;
            best = yaw;
            found = player;
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    private boolean receive(Packet<?> packet) {
        if (!sameSession(listener)) {
            reset(false);
            return true;
        }
        if (movementMode != onlyMovement.getValue()) updateSettings();
        if (!ready) return true;
        Velocity velocity = getModule(Velocity.class);
        if (velocity.bufferingInbound() || AntiVoid.controlsMovement(mc.player)
                || packet instanceof ClientboundDisconnectPacket || packet instanceof ClientboundStartConfigurationPacket
                || packet instanceof ClientboundTransferPacket || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket) {
            reset(true);
            return true;
        }
        boolean ownMotion = packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == mc.player.getId();
        if (window.holding() && (packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundSetHealthPacket health && health.getHealth() <= 0
                || flushOnDamage.getValue() && ownMotion)) {
            reset(true);
            return true;
        }
        // Jump Reset and Grim observe local impulses in PacketEvent, downstream of this hook.
        if (velocity.isEnabled() && (ownMotion || packet instanceof ClientboundExplodePacket explosion
                && explosion.playerKnockback().isPresent())) return true;

        Vec3 next = null;
        boolean teleport = false;
        if (packet instanceof ClientboundMoveEntityPacket move && move.hasPosition() && move.getEntity(mc.level) == target) {
            next = server.decode(move.getXa(), move.getYa(), move.getZa());
        } else if (packet instanceof ClientboundEntityPositionSyncPacket sync && sync.id() == target.getId()) {
            next = sync.values().position();
            teleport = true;
        } else if (packet instanceof ClientboundTeleportEntityPacket warp && warp.id() == target.getId()) {
            PositionMoveRotation base = new PositionMoveRotation(server.getBase(), Vec3.ZERO, 0, 0);
            next = PositionMoveRotation.calculateAbsolute(base, warp.change(), warp.relatives()).position();
            teleport = true;
        }
        if (next != null) {
            AABB box = target.getBoundingBox().move(target.position().scale(-1));
            if (!target.isPickable() || serverCloser(next) || !BacktrackGeometry.receding(mc.player.position(),
                    mc.player.getEyePosition(), mc.player.getLookAngle(), box, server.getBase(), next, teleport,
                    distanceMin.getValue(), distanceMax.getValue(), aimClosestPoint.getValue() / 100D)) {
                if (window.holding()) reset(true);
                // A second relative movement can arrive in the same bundle before endTick.
                else server.setBase(next);
                return true;
            }
            if (!window.holding()) window.start(delay.getValue().intValue(), cooldown.getValue(), System.currentTimeMillis());
            server.setBase(next);
        }
        if (!window.holding() || (movementMode ? next == null : passesThrough(packet))) return true;
        window.hold((Packet<? super ClientGamePacketListener>) packet);
        return false;
    }

    static boolean passesThrough(Packet<?> packet) {
        return packet instanceof ClientboundPlayerChatPacket || packet instanceof ClientboundSystemChatPacket
                || packet instanceof ClientboundDisguisedChatPacket || packet instanceof ClientboundSetActionBarTextPacket
                || packet instanceof ClientboundSetHealthPacket || packet instanceof ClientboundMoveEntityPacket.Rot
                || packet instanceof ClientboundEntityEventPacket || packet instanceof ClientboundDamageEventPacket
                || packet instanceof ClientboundHurtAnimationPacket || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundBlockUpdatePacket || packet instanceof ClientboundSoundPacket
                || packet instanceof ClientboundSoundEntityPacket || packet instanceof ClientboundLevelParticlesPacket
                || packet instanceof ClientboundSetObjectivePacket || packet instanceof ClientboundSetScorePacket
                || packet instanceof ClientboundResetScorePacket || packet instanceof ClientboundSetDisplayObjectivePacket
                || packet instanceof ClientboundSetPlayerTeamPacket;
    }

    private void reset(boolean release) {
        ClientPacketListener connection = listener;
        listener = directListener = null;
        ready = false;
        target = null;
        window.reset(System.currentTimeMillis(), release ? packet -> deliver(connection, packet) : null);
    }

    private void deliver(ClientPacketListener connection, Packet<? super ClientGamePacketListener> packet) {
        if (!sameSession(connection) || !connection.shouldHandleMessage(packet)) return;
        try {
            // Direct delivery bypasses both admission hooks. Vanilla and PacketEvent see it once.
            packet.handle(connection);
        } catch (Exception error) {
            Client.logger.warn("Backtrack failed to replay {}", packet.getClass().getSimpleName(), error);
        }
    }

    private AABB boxAt(Vec3 position) {
        return target.getBoundingBox().move(position.subtract(target.position()));
    }

    private boolean serverCloser(Vec3 position) {
        Vec3 eyes = mc.player.getEyePosition();
        return boxAt(position).distanceToSqr(eyes) < target.getBoundingBox().distanceToSqr(eyes);
    }

    public AABB serverBox() {
        return window.holding() && sameSession(listener) ? boxAt(server.getBase()) : null;
    }

    public void submit(LevelRenderContext context) {
        if (!render.getValue()) return;
        AABB box = serverBox();
        if (box != null) ChestESP.submitBox(context, box, boxColor.getValue().getRGB(), opacity.getValue());
    }
}
