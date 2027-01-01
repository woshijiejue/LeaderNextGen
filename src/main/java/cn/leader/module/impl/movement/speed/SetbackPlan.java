package cn.leader.module.impl.movement.speed;


interface SetbackPlan {
    record Point(double x, double y, double z) {
    }

    record Look(Point feet, boolean onGround) {
    }

    enum Action {
        PASS,
        HOLD,
        LOOK,
        MOVE
    }

    Look look();

    boolean startsGlide();

    default boolean jumps() {
        return false;
    }

    boolean sneaks();

    boolean usesEdge();

    boolean isGrounded();

    default boolean isLifted() {
        return false;
    }

    boolean isAway();

    boolean isDue();

    int waitedTicks();

    Point velocity(Point velocity);

    void moved(double y);

    default double excess() {
        return 0.0;
    }

    void interrupt();

    void reset();
}
