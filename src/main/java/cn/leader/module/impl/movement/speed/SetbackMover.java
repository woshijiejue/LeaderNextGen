package cn.leader.module.impl.movement.speed;

import cn.leader.module.Module;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;
import cn.leader.module.impl.movement.speed.SetbackPlan.Action;
import cn.leader.module.impl.movement.speed.SetbackPlan.Look;
import cn.leader.module.impl.movement.speed.SetbackPlan.Point;
import cn.injection.speed.LocalPlayerAccessor;

abstract class SetbackMover {
    private static final int MAX_WAITED_TICKS = 40;
    private static final int MAX_RECOVERY_TICKS = 5;
    private static final int PINGS_WITHOUT_VELOCITY = 3;
    private static final int HINT_PAUSE = 200;
    private static final double SAME_PLACE = 1.0E-8;

    private final SetbackPlan plan;
    private final String silenceHint;
    final Footholds footholds = new Footholds();
    private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
    private boolean setbackWaits;
    private boolean velocityWaits;
    private int waitingPings;
    private boolean confirming;
    private boolean confirmed;
    private int recoveryTicks;
    private boolean returned;
    private boolean pushed;

    private LocalPlayer pilot;
    private Action action = Action.PASS;
    final Module owner;
    final boolean flight;
    private boolean moving;
    private Vec3 velocity = Vec3.ZERO;
    private double startY;
    private int hintedAt;

    SetbackMover(SetbackPlan plan, Module owner, boolean flight) {
        this.owner = owner;
        this.flight = flight;
        this.plan = plan;
        this.silenceHint = owner.getName() + " disabled because Grim did not respond.";
    }

    final boolean owns(LocalPlayer player) {
        return player != null && this.pilot == player;
    }

    // PASS can set moving without ever restricting actions. Keep ownership through
    // confirmation, including the callback after the last recovery tick reached zero.
    final boolean ownsActions(LocalPlayer player) {
        return owns(player) && (isAway() || confirming);
    }

    abstract boolean canMove(LocalPlayer player, Input keys);

    abstract Action next(LocalPlayer player, Input keys, boolean ready, boolean confirmable);

    abstract void beforeReturn();

    public final void confirmInTime(Minecraft client) {
        if (!this.isWaiting(client)) {
            return;
        }

        if (this.recoveryTicks > 0) {
            if (this.isConfirmable() || --this.recoveryTicks == 0) {
                this.recoveryTicks = 0;
                this.confirm(this.pilot);
                this.returned = true;
            }
        } else if (this.isConfirmable() && this.plan.isDue()) {
            this.confirm(this.pilot);
            this.confirmed = true;
        }
    }

    public final void beginTick(Minecraft client) {
        LocalPlayer player = client.player;

        if (player == null) {
            return;
        }

        Input keys = heldKeys(client.options);

        if (player != this.pilot) {
            this.pilot = player;
            this.clearWaiting();
            this.returned = false;
            this.pushed = false;
            this.confirmed = false;
            this.recoveryTicks = 0;
            this.hintedAt = player.tickCount - HINT_PAUSE;
            this.plan.reset();
            this.footholds.follow(player);
        }

        this.action = Action.PASS;
        this.moving = false;

        if (this.recoveryTicks > 0) {
            this.velocity = player.getDeltaMovement();
            this.action = Action.HOLD;
            this.moving = true;
            return;
        }

        boolean ready = this.owner.isEnabled() && this.canMove(player, keys);

        if (!ready && !this.plan.isAway()) {
            this.plan.interrupt();
            this.pushed = false;
            return;
        }

        this.velocity = player.getDeltaMovement();
        this.startY = player.getY();
        boolean confirmable = this.confirmed;
        this.confirmed = false;
        this.action = this.next(player, keys, ready, confirmable);
        this.moving = true;

        if (this.plan.waitedTicks() > MAX_WAITED_TICKS) {
            this.giveUp(player);
        }
    }

    private static Input heldKeys(Options options) {
        return new Input(
            options.keyUp.isDown(),
            options.keyDown.isDown(),
            options.keyLeft.isDown(),
            options.keyRight.isDown(),
            options.keyJump.isDown(),
            options.keyShift.isDown(),
            options.keySprint.isDown()
        );
    }

    final boolean isPushed() {
        return this.pushed;
    }

    static boolean movesOrdinarily(LocalPlayer player) {
        return player.isAlive()
            && player.connection.hasClientLoaded()
            && !player.isPassenger()
            && !player.isSleeping()
            && !player.isSpectator()
            && !player.getAbilities().flying
            && !player.isFallFlying()
            && !player.isInWater()
            && !player.isInLava()
            && !player.onClimbable()
            && !player.hasEffect(MobEffects.LEVITATION)
            && !player.hasEffect(MobEffects.SLOW_FALLING);
    }

    static boolean wearsElytra(LocalPlayer player) {
        return EquipmentSlot.VALUES.stream().anyMatch(slot -> LivingEntity.canGlideUsing(player.getItemBySlot(slot), slot));
    }

    private void confirm(LocalPlayer player) {
        LocalPlayerAccessor sent = (LocalPlayerAccessor) player;
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        player.setYRot(sent.speed$sentYaw());
        player.setXRot(sent.speed$sentPitch());
        this.confirming = true;

        try {
            while (!this.waiting.isEmpty()) {
                this.waiting.poll().run();
            }
        } finally {
            this.confirming = false;
            this.clearWaiting();
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    private void clearWaiting() {
        this.waiting.clear();
        this.setbackWaits = false;
        this.velocityWaits = false;
        this.waitingPings = 0;
    }

    private boolean isConfirmable() {
        return this.setbackWaits && this.waitingPings >= (this.velocityWaits ? 1 : PINGS_WITHOUT_VELOCITY);
    }

    private void giveUp(LocalPlayer player) {
        this.confirm(player);
        this.plan.reset();
        this.moving = false;
        this.action = Action.PASS;
        this.owner.setEnabled(false);
        tell(player, this.silenceHint);
    }

    final void hint(LocalPlayer player, String text) {
        if (player.tickCount - this.hintedAt >= HINT_PAUSE) {
            this.hintedAt = player.tickCount;
            tell(player, text);
        }
    }

    private static void tell(LocalPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text));
    }

    public final Input press(Input keys) {
        return this.moving
            ? new Input(
                keys.forward(), keys.backward(), keys.left(), keys.right(),
                this.plan.jumps() || this.plan.startsGlide(), this.plan.sneaks(), keys.sprint()
            )
            : keys;
    }

    public final float eyeHeight(LocalPlayer player, float vanilla) {
        return this.moving && this.plan.usesEdge() ? player.getEyeHeight(Pose.STANDING) : vanilla;
    }

    public void beforeTravel(LocalPlayer player) {
        if (!this.moving) {
            return;
        }

        if (this.plan.startsGlide()) {
            player.connection.send(
                new ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING)
            );
        }

        if (this.action == Action.MOVE) {
            Point next = this.plan.velocity(point(player.getDeltaMovement()));
            player.setDeltaMovement(next.x(), next.y(), next.z());

            if (this.plan.isGrounded()) {
                player.setOnGround(true);
            } else if (this.plan.isLifted()) {
                player.setOnGround(false);
            }
        }
    }

    public final boolean looksAway() {
        return this.isHeld() && this.isAway();
    }

    public final void sendLook(LocalPlayer player) {
        Look look = this.plan.look();

        if (look != null) {
            Point feet = look.feet();
            player.connection.send(
                feet != null
                    ? new ServerboundMovePlayerPacket.Pos(feet.x(), feet.y(), feet.z(), look.onGround(), false)
                    : new ServerboundMovePlayerPacket.StatusOnly(look.onGround(), false)
            );
        }
    }

    public final boolean sendsAnyway() {
        boolean first = this.returned || this.moving && this.action == Action.MOVE;
        this.returned = false;
        return first;
    }

    public final void endTick(Minecraft client) {
        LocalPlayer player = client.player;

        if (!owns(player)) return;

        if (this.isHeld()) {
            player.setDeltaMovement(this.velocity);
        } else if (this.moving) {
            this.plan.moved(player.getY() - this.startY);
            this.pushed = false;
            player.setDeltaMovement(player.getDeltaMovement().subtract(0.0, this.plan.excess(), 0.0));
        }
    }

    public final boolean holdTeleport(int id, Vec3 position, Runnable handler) {
        if (this.confirming || this.pilot != Minecraft.getInstance().player || !this.moving && !this.isAway()) {
            return false;
        }

        if (id >= 0) {
            this.release();
            return false;
        }

        if (this.recoveryTicks == 0 && (!this.plan.isAway() || position.distanceToSqr(this.pilot.position()) > SAME_PLACE)) {
            this.beforeReturn();
            this.release();
            this.recoveryTicks = MAX_RECOVERY_TICKS;
        }

        this.setbackWaits = true;
        this.waitingPings = 0;
        return this.waiting.add(handler);
    }

    public final boolean holdVelocity(Runnable handler) {
        if (!this.isWaiting(Minecraft.getInstance())) {
            if (!this.flight || !this.confirming) this.pushed = true;
            return false;
        }

        this.velocityWaits = this.setbackWaits;
        this.waitingPings = 0;
        return this.waiting.add(handler);
    }

    public final boolean holdPing(Runnable handler) {
        if (!this.isWaiting(Minecraft.getInstance())) {
            return false;
        }

        this.waitingPings++;
        return this.waiting.add(handler);
    }

    private boolean isWaiting(Minecraft client) {
        return (this.plan.isAway() || this.recoveryTicks > 0) && !this.confirming && this.pilot == client.player;
    }

    final void suspend() {
        release();
        moving = false;
        returned = false;
        action = Action.PASS;
    }

    public void release() {
        if (this.confirming && this.flight) return;
        if (this.isWaiting(Minecraft.getInstance())) {
            this.confirm(this.pilot);
        }

        if (this.flight) {
            this.clearWaiting();
            this.returned = false;
            this.moving = false;
            this.action = Action.PASS;
        }
        this.confirmed = false;
        this.recoveryTicks = 0;
        this.plan.interrupt();
    }

    public final boolean isConfirming() {
        return this.confirming && this.plan.isAway();
    }

    public final boolean isHeld() {
        return this.moving && (this.action == Action.HOLD || this.action == Action.LOOK);
    }

    public final boolean isAway() {
        return this.plan.isAway() || this.recoveryTicks > 0;
    }

    public final boolean isMoving() {
        return this.moving;
    }

    static Point point(Vec3 vector) {
        return new Point(vector.x, vector.y, vector.z);
    }
}
