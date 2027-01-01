package cn.leader.module.impl.movement.speed;

import java.util.ArrayDeque;

final class SetbackRun implements SetbackPlan {
    private static final double AIR_FRICTION = 0.91;
    private static final double VERTICAL_FRICTION = 0.98F;
    private static final double MIN_HELD_BACK = 0.15;
    private static final double SAFETY = 0.97;
    private static final double KEY_PUSH = 0.03;
    private static final double SHUFFLE = 0.004;
    static final double EDGE_REACH = 0.58;
    private static final double MIN_EDGE_HEIGHT = 0.05;
    private static final double EDGE_MARGIN = 0.02;
    private static final double VERTICAL_DOUBT = 0.021;
    private static final double MAX_RISE_AT_GROUND = 0.12;
    private static final double MAX_DROP = 1.9;
    private static final double NEAR_GROUND = 0.9;
    private static final double LIFT = 0.000009;
    private static final double LIFT_AT_REST = 0.0006;
    private static final double REST = 0.001;

    private static final int GLIDE_TICKS = 4;
    private static final double GLIDE_LEFT = Math.pow(AIR_FRICTION, GLIDE_TICKS);
    private static final double GLIDE_SUM = (1.0 - GLIDE_LEFT) / (1.0 - AIR_FRICTION);
    private static final double MAX_DASH = 8.0;
    private static final int SHORT_CYCLE = 2;
    private static final int LONG_CYCLE = 14;
    private static final int JUST_BOOSTED = 8;
    private static final double WALK = 0.36;
    private static final double MAX_DRIFT_ON_GROUND = 0.2;
    private static final double MAX_DRIFT_IN_AIR = 0.45;
    private static final double MIN_SIDE = 0.2;
    private static final double HOVER_FALL = -0.05;

    record Course(double x, double z, double speed, boolean leaps) {
        boolean isMoving() {
            return this.x != 0.0 || this.z != 0.0;
        }
    }

    record State(Point velocity, boolean onGround, boolean confirmable, boolean quiet) {
    }

    record Rules(double gravity, double friction, boolean jumps, boolean endsTicks, boolean hovers) {
    }

    interface Places {
        Point edge(int sideX, int sideZ);

        Point ground();

        Point reach(Point velocity);
    }

    private enum Cycle {
        PROBE,
        BOOST,
        BRAKE,
        SETTLE
    }

    private final ArrayDeque<Look> looks = new ArrayDeque<>();
    private Cycle cycle;
    private Look look;
    private boolean answered;
    private boolean startsGlide;
    private boolean jumps;
    private boolean sneaks;
    private boolean jumpHeld = true;
    private boolean hoverReturned;

    private double targetX;
    private double targetZ;
    private int sideX;
    private int sideZ;
    private double roomX;
    private double roomZ;
    private Places places;

    private double fall;
    private double fallAfter;
    private double drop;
    private double excess;
    private int waitedTicks;
    private int cycleTicks;
    private double pace = SHORT_CYCLE;
    private int movesSinceBoost = LONG_CYCLE;

    Action next(State state, Course course, Rules rules, Places places) {
        this.startsGlide = false;
        this.jumps = false;
        this.sneaks = false;
        this.look = null;
        Action action = this.cycle != null ? this.goOn(state) : this.decide(state, course, rules, places);
        this.jumpHeld = this.jumps || this.startsGlide;
        return action;
    }

    private Action goOn(State state) {
        this.cycleTicks++;

        if (!this.looks.isEmpty()) {
            this.look = this.looks.poll();
            this.sneaks = this.cycle == Cycle.BOOST;
            return Action.LOOK;
        }

        if (!state.confirmable) {
            this.sneaks = this.cycle == Cycle.BOOST;
            this.waitedTicks++;
            return Action.HOLD;
        }

        return Action.MOVE;
    }

    private Action decide(State state, Course course, Rules rules, Places places) {
        this.places = places;
        double along = state.velocity.x() * course.x + state.velocity.z() * course.z;
        double speed = Math.hypot(state.velocity.x(), state.velocity.z());
        double drift = Math.abs(state.velocity.x() * course.z - state.velocity.z() * course.x);

        if (state.onGround) {
            this.fall = 0.0;
            this.drop = 0.0;
            boolean straight = speed <= WALK || along > 0.0 && drift <= speed * MAX_DRIFT_ON_GROUND;
            this.jumps = course.leaps || rules.jumps && course.isMoving() && straight;

            if (this.jumps || !course.isMoving() || !straight) {
                return Action.PASS;
            }
        }

        Point first = this.jumpHeld || !state.quiet ? null : places.reach(state.velocity);

        if (first == null || !state.onGround && first.y() > state.velocity.y()) {
            return Action.PASS;
        }

        if (!this.answered) {
            return this.begin(Cycle.PROBE);
        }

        if (rules.hovers() && !state.onGround()) {
            return this.hover(state, course, rules, along, first, places);
        }

        if (this.drop - state.velocity.y() > MAX_DROP && !state.onGround && isHigh(places)) {
            return this.settle(places);
        }

        if (!state.onGround && speed > WALK && (!course.isMoving() || along < 0.0 || drift > speed * MAX_DRIFT_IN_AIR)) {
            return this.brake(state, places);
        }

        return course.isMoving() ? this.boost(state, course, rules, along, first, places) : Action.PASS;
    }

    private Action hover(State state, Course course, Rules rules, double along, Point first, Places places) {
        if (course.isMoving() && this.hoverReturned) {
            Action boosted = this.boost(state, course, rules, along, first, places);

            if (boosted != Action.PASS) {
                this.hoverReturned = false;
                return boosted;
            }
        }

        if (state.velocity.y() > HOVER_FALL) {
            return Action.PASS;
        }

        Action settled = this.settle(places);
        this.hoverReturned = settled != Action.PASS;
        return settled;
    }

    private Action boost(State state, Course course, Rules rules, double along, Point first, Places places) {
        boolean slides = state.onGround;
        double wanted = course.speed * (slides || rules.hovers() ? 1.0 + this.pace : (GLIDE_TICKS + this.pace) / GLIDE_SUM);
        double target = Math.min(wanted, MAX_DASH);

        if (along > target * (slides ? AIR_FRICTION : GLIDE_LEFT)) {
            return Action.PASS;
        }

        double firstFall = state.velocity.y() - VERTICAL_DOUBT;
        double secondFall = (firstFall - rules.gravity) * VERTICAL_FRICTION;
        double fallen = slides ? 0.0 : this.fall + Math.max(0.0, -firstFall);
        double height = Math.max(MIN_EDGE_HEIGHT, -secondFall + EDGE_MARGIN);

        if (fallen + height > EDGE_REACH) {
            return Action.PASS;
        }

        this.targetX = course.x * target;
        this.targetZ = course.z * target;
        Point edge = this.findEdge(this.targetX - state.velocity.x(), this.targetZ - state.velocity.z(), places);

        if (edge == null) {
            return Action.PASS;
        }

        double friction = !slides ? AIR_FRICTION : rules.endsTicks ? rules.friction : 0.0;
        this.roomX = heldBack(first.x() * this.sideX, friction);
        this.roomZ = heldBack(first.z() * this.sideZ, friction);

        if (this.faster(state.velocity) == null) {
            return Action.PASS;
        }

        this.looks.add(new Look(new Point(edge.x(), edge.y() + height, edge.z()), false));
        this.looks.add(new Look(new Point(edge.x() - this.sideX * SHUFFLE, edge.y() + height, edge.z() - this.sideZ * SHUFFLE), false));
        this.fallAfter = fallen + Math.max(0.0, -secondFall);
        return this.begin(Cycle.BOOST);
    }

    private static boolean isHigh(Places places) {
        Point down = places.reach(new Point(0.0, -NEAR_GROUND, 0.0));
        return down != null && down.y() <= -NEAR_GROUND;
    }

    private Action settle(Places places) {
        Point ground = places.ground();

        if (ground == null) {
            return Action.PASS;
        }

        this.looks.add(new Look(ground, true));
        this.looks.add(new Look(new Point(ground.x() + SHUFFLE, ground.y(), ground.z()), true));
        this.looks.add(new Look(null, false));
        this.fallAfter = 0.0;
        return this.begin(Cycle.SETTLE);
    }

    private Action brake(State state, Places places) {
        Point ground = state.velocity.y() < MAX_RISE_AT_GROUND ? places.ground() : null;

        if (ground == null) {
            return Action.PASS;
        }

        this.looks.add(new Look(ground, false));
        this.looks.add(new Look(null, true));
        this.fallAfter = this.fall + Math.max(0.0, VERTICAL_DOUBT - state.velocity.y());
        return this.begin(Cycle.BRAKE);
    }

    private Point findEdge(double missingX, double missingZ, Places places) {
        int x = Math.abs(missingX) < Math.abs(missingZ) * MIN_SIDE ? 0 : (int) Math.signum(missingX);
        int z = Math.abs(missingZ) < Math.abs(missingX) * MIN_SIDE ? 0 : (int) Math.signum(missingZ);
        Point edge = places.edge(x, z);

        if (edge == null && x != 0 && z != 0) {
            boolean first = Math.abs(missingX) > Math.abs(missingZ);
            edge = places.edge(first ? x : 0, first ? 0 : z);

            if (edge == null) {
                first = !first;
                edge = places.edge(first ? x : 0, first ? 0 : z);
            }

            x = first ? x : 0;
            z = first ? 0 : z;
        }

        this.sideX = x;
        this.sideZ = z;
        return edge;
    }

    private static double heldBack(double speed, double friction) {
        return Math.max(MIN_HELD_BACK, (speed * friction - KEY_PUSH) * friction) * SAFETY;
    }

    private Action begin(Cycle cycle) {
        this.cycle = cycle;
        this.startsGlide = true;
        this.waitedTicks = 0;
        this.cycleTicks = 1;
        this.look = this.looks.poll();
        return this.look != null ? Action.LOOK : Action.HOLD;
    }

    @Override
    public Point velocity(Point velocity) {
        if (this.cycle == Cycle.SETTLE) {
            return new Point(velocity.x(), Math.hypot(velocity.x(), velocity.z()) > REST ? LIFT : LIFT_AT_REST, velocity.z());
        }

        Point faster = this.cycle == Cycle.BOOST ? this.faster(velocity) : null;
        return faster != null ? faster : velocity;
    }

    private Point faster(Point velocity) {
        double x = released(this.targetX - velocity.x(), this.sideX, this.roomX);
        double z = released(this.targetZ - velocity.z(), this.sideZ, this.roomZ);

        for (double part = 1.0; part > 0.1; part -= 0.25) {
            Point faster = new Point(velocity.x() + x * part, velocity.y(), velocity.z() + z * part);
            Point reached = this.places.reach(faster);

            if (reached != null && isSame(x, reached.x(), faster.x()) && isSame(z, reached.z(), faster.z())) {
                return faster;
            }
        }

        return null;
    }

    private static boolean isSame(double boost, double reached, double wanted) {
        return boost == 0.0 || Math.abs(reached - wanted) < 1.0E-7;
    }

    private static double released(double missing, int side, double room) {
        return side * Math.clamp(missing * side, 0.0, room);
    }

    @Override
    public void moved(double y) {
        this.movesSinceBoost = this.cycle == Cycle.BOOST ? 0 : this.movesSinceBoost + 1;
        this.excess = this.cycle == Cycle.SETTLE ? y * VERTICAL_FRICTION : 0.0;

        if (this.cycle != null) {
            this.answered = true;

            if (this.cycle != Cycle.PROBE) {
                this.fall = this.fallAfter;
            }

            this.pace += (Math.clamp(this.cycleTicks - 1, SHORT_CYCLE, LONG_CYCLE) - this.pace) * 0.3;
            this.cycle = null;
        }

        this.fall += Math.max(0.0, -y);
        this.drop = y > 0.0 ? 0.0 : this.drop - y;
    }

    boolean hasJustBoosted() {
        return this.movesSinceBoost < JUST_BOOSTED;
    }

    @Override
    public void interrupt() {
        this.cycle = null;
        this.waitedTicks = 0;
        this.looks.clear();
        this.look = null;
        this.startsGlide = false;
        this.jumps = false;
        this.sneaks = false;
        this.jumpHeld = true;
        this.fall = EDGE_REACH;
        this.drop = MAX_DROP;
    }

    @Override
    public void reset() {
        this.interrupt();
        this.answered = false;
        this.pace = SHORT_CYCLE;
    }

    @Override
    public Look look() {
        return this.look;
    }

    @Override
    public boolean startsGlide() {
        return this.startsGlide;
    }

    @Override
    public boolean jumps() {
        return this.jumps;
    }

    @Override
    public boolean sneaks() {
        return this.sneaks;
    }

    @Override
    public double excess() {
        return this.excess;
    }

    @Override
    public boolean usesEdge() {
        return this.sideX != 0 || this.sideZ != 0;
    }

    @Override
    public boolean isGrounded() {
        return this.cycle == Cycle.BRAKE;
    }

    @Override
    public boolean isLifted() {
        return this.cycle == Cycle.BOOST;
    }

    @Override
    public boolean isAway() {
        return this.cycle != null;
    }

    @Override
    public boolean isDue() {
        return this.cycle != null && this.looks.isEmpty();
    }

    @Override
    public int waitedTicks() {
        return this.waitedTicks;
    }
}
