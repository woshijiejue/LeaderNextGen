package cn.leader.module.impl.movement.speed;

import cn.leader.module.Module;
import cn.leader.module.impl.combat.AmunixVelocity;
import cn.leader.module.impl.misc.Timer;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.module.impl.movement.Flight;
import cn.leader.module.impl.movement.Speed;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.BlinkUtils;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import cn.leader.module.impl.movement.speed.SetbackPlan.Action;
import cn.leader.module.impl.movement.speed.SetbackPlan.Point;
import cn.leader.module.impl.movement.speed.SetbackRun.Course;
import cn.leader.module.impl.movement.speed.SetbackRun.Rules;
import cn.leader.module.impl.movement.speed.SetbackRun.State;

public final class DashSession extends SetbackMover {
    private static final int TICKS_PER_SECOND = 20;
    private static final double GROUND_FRICTION = 0.6F * 0.91F;
    private static final double KEY_PUSH = 0.13;
    private static final double SAME = 1.0E-7;
    private static final int TICKS_AFTER_ITEM = 2;
    private static final Course STANDING = new Course(0.0, 0.0, 0.0, false);

    // Both modules drive the same local player and must share a single packet queue.
    private static DashSession active;

    private final SetbackRun run;
    private final CrowdPush crowd = new CrowdPush();
    private final NumberValue speed;
    private int itemTicks;

    private DashSession(Module owner, NumberValue speed, SetbackRun run) {
        super(run, owner, owner instanceof Flight);
        this.speed = speed;
        this.run = run;
    }

    public static void start(Module owner, NumberValue speed) {
        if (active != null) active.owner.setEnabled(false);
        active = new DashSession(owner, speed, new SetbackRun());
    }

    public static void stop(Module owner) {
        if (active == null || active.owner != owner) return;
        try {
            active.release();
        } finally {
            active = null;
        }
    }

    public static DashSession current() {
        DashSession session = active;
        if (session == null) return null;
        LocalPlayer player = Minecraft.getInstance().player;
        return session.owns(player) && !session.blocked(player) ? session : null;
    }

    public static boolean moving() {
        DashSession session = current();
        return session != null && session.isMoving();
    }

    public static boolean away() {
        DashSession session = active;
        return session != null && session.ownsActions(Minecraft.getInstance().player);
    }

    private boolean blocked(LocalPlayer player) {
        return AntiVoid.controlsMovement(player)
                || (!ownsActions(player) && AmunixVelocity.reservesMovement());
    }

    // AntiVoid alone may interrupt a running cycle before it snapshots the player.
    public static void yieldForAntiVoid(LocalPlayer player) {
        DashSession session = active;
        if (session != null && session.owns(player) && (session.isMoving() || session.isAway())) {
            session.suspend();
        }
    }

    private boolean crowdMode() {
        return owner instanceof Speed module && module.mode.is("Crowd");
    }

    public static void register() {
        Identifier first = Identifier.fromNamespaceAndPath("leader", "dash");
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(first, Event.DEFAULT_PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(first, client -> {
            if (active != null) active.confirmInTime(client);
        });
        ClientTickEvents.START_LEVEL_TICK.register(level -> {
            DashSession session = active;
            if (session == null) return;
            Minecraft client = Minecraft.getInstance();
            if (session.blocked(client.player) || (!session.crowdMode()
                    && (BlinkUtils.blinking() || BlinkUtils.delaying || session.owner.getModule(Timer.class).isEnabled()))) {
                session.suspend();
                return;
            }
            session.beginTick(client);
        });
        ClientTickEvents.END_LEVEL_TICK.register(level -> {
            DashSession session = current();
            if (session != null) session.endTick(Minecraft.getInstance());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
            // Never replay callbacks from an old connection into the next world.
            if (active != null) active = new DashSession(active.owner, active.speed, new SetbackRun());
        });
    }

    @Override
    boolean canMove(LocalPlayer player, Input keys) {
        this.itemTicks = player.isUsingItem() ? TICKS_AFTER_ITEM : Math.max(0, this.itemTicks - 1);

        if (this.crowdMode() || !movesOrdinarily(player)) {
            return false;
        }

        if (player.getAbilities().mayfly) {
            if (this.course(player, keys).isMoving()) {
                this.hint(player, this.owner.getName() + " is unavailable in Creative mode or with /fly.");
            }

            return false;
        }

        return this.itemTicks == 0
            && !keys.shift()
            && (player.onGround() || !wearsElytra(player));
    }

    @Override
    Action next(LocalPlayer player, Input keys, boolean ready, boolean confirmable) {
        Course course = ready ? this.course(player, keys) : STANDING;
        Vec3 velocity = player.getDeltaMovement();
        State state = new State(point(velocity), player.onGround(), confirmable, !this.isPushed() && this.isQuiet(player, velocity));
        boolean leaps = (this.flight || ((Speed) this.owner).jumps.getValue()) && !wearsElytra(player);
        Rules rules = new Rules(player.getGravity(), GROUND_FRICTION, leaps, ServerProtocol.version() >= ServerProtocol.V1_21_2, this.flight);
        return this.run.next(state, course, rules, new Surroundings(player, course));
    }

    private Course course(LocalPlayer player, Input keys) {
        double forward = direction(keys.forward(), keys.backward());
        double left = direction(keys.left(), keys.right());
        Vec3 way = turned(player, left, forward);
        return new Course(way.x, way.z, this.speed.getValue() / TICKS_PER_SECOND, keys.jump());
    }

    private static double direction(boolean positive, boolean negative) {
        return (positive ? 1.0 : 0.0) - (negative ? 1.0 : 0.0);
    }

    private static Vec3 turned(LocalPlayer player, double left, double forward) {
        double sin = Mth.sin(player.getYRot() * Mth.DEG_TO_RAD);
        double cos = Mth.cos(player.getYRot() * Mth.DEG_TO_RAD);
        return new Vec3(left * cos - forward * sin, 0.0, forward * cos + left * sin).normalize();
    }

    private boolean isQuiet(LocalPlayer player, Vec3 velocity) {
        return this.footholds.isQuiet(standing(player).expandTowards(velocity.x, player.onGround() ? 0.0 : velocity.y, velocity.z));
    }

    private static AABB standing(LocalPlayer player) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(player.position());
    }

    @Override
    public void beforeTravel(LocalPlayer player) {
        super.beforeTravel(player);

        if (this.crowdMode() && movesOrdinarily(player)) {
            this.crowd.push(player, turned(player, player.xxa, player.zza), this.speed.getValue() / TICKS_PER_SECOND);
        }
    }

    public void afterTravel(LocalPlayer player) {
        if (!this.flight) this.crowd.remember(player);
    }

    @Override
    void beforeReturn() {
        if (this.run.hasJustBoosted()) {
            this.footholds.distrustLastLedge();
        }
    }

    @Override
    public void release() {
        super.release();
        this.crowd.forget();
    }

    private final class Surroundings implements SetbackRun.Places {
        private final LocalPlayer player;
        private final Course course;

        private Surroundings(LocalPlayer player, Course course) {
            this.player = player;
            this.course = course;
        }

        @Override
        public Point edge(int sideX, int sideZ) {
            if (flight && sideX == 0 && sideZ == 0) return null;
            return DashSession.this.footholds.ledge(sideX, sideZ);
        }

        @Override
        public Point ground() {
            return DashSession.this.footholds.ground();
        }

        @Override
        public Point reach(Point velocity) {
            AABB box = standing(this.player);
            Vec3 wanted = new Vec3(velocity.x() + this.course.x() * KEY_PUSH, velocity.y(), velocity.z() + this.course.z() * KEY_PUSH);
            Vec3 moved = this.collide(box, wanted);
            boolean blockedX = Math.abs(moved.x - wanted.x) > SAME;
            boolean blockedZ = Math.abs(moved.z - wanted.z) > SAME;

            if (!DashSession.this.footholds.isLoaded(box.getCenter().x + wanted.x, box.getCenter().z + wanted.z)) {
                return null;
            }

            if (blockedX || blockedZ) {
                Vec3 raised = this.collide(box.move(0.0, this.player.maxUpStep(), 0.0), new Vec3(wanted.x, 0.0, wanted.z));

                if (raised.horizontalDistanceSqr() > moved.horizontalDistanceSqr() + SAME) {
                    return null;
                }
            }

            return new Point(blockedX ? 0.0 : velocity.x(), moved.y, blockedZ ? 0.0 : velocity.z());
        }

        private Vec3 collide(AABB box, Vec3 movement) {
            return Entity.collideBoundingBox(this.player, movement, box, this.player.level(), List.of());
        }
    }
}
