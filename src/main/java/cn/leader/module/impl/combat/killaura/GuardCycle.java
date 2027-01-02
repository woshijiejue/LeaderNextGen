package cn.leader.module.impl.combat.killaura;

/** Tracks accepted client actions until the actual tick-end packet, not Motion POST. */
public final class GuardCycle {
    GuardCycle() {}

    private boolean occupied;
    private boolean attacked;
    private boolean released;
    private boolean pendingRelease;
    private int heldTicks;
    private boolean guarding;
    private int moveTicksLeft;

    static int recoveryGap(int age, int hurtTime, boolean airborneCounter) {
        return recoveryGap(age, hurtTime, airborneCounter, false);
    }

    public static int recoveryGap(int age, int hurtTime, boolean airborneCounter, boolean blinkRecovery) {
        // Leave time to raise the sword before the next hit. Keep the first two
        // airborne ticks available for a reachable counterattack.
        int reserve = blinkRecovery ? 2 : 3;
        if (age < 0 || age >= 10 - reserve || hurtTime <= reserve || (airborneCounter && age < 2)) return 0;
        return Math.min(10 - reserve - age, hurtTime - reserve);
    }

    // A release would occupy the attack tick. Hold only while a real counter
    // is possible, and never extend the normal recovery window.
    public static boolean reserveCounter(int age, boolean grounded, double vertical, boolean sprinting) {
        if (grounded) return age == 0 && sprinting && vertical > 0.34D;
        return age >= 0 && age < 3 && vertical > 0D;
    }

    boolean canUse() {
        return !occupied && !pendingRelease;
    }

    boolean canAttack() {
        return !released && !attacked && !pendingRelease;
    }

    boolean releaseDue(int moveTicks) {
        return heldTicks >= (moveTicks > 0 ? 1 : 2);
    }

    boolean canRelease() {
        return pendingRelease && !occupied && !attacked;
    }

    void startMoving(int ticks) {
        moveTicksLeft = ticks;
    }

    boolean moving() {
        return moveTicksLeft > 0;
    }

    void used(boolean own) {
        occupied = true;
        if (own) guarding = true;
    }

    void attacked() {
        attacked = true;
    }

    void requestRelease() {
        pendingRelease = true;
    }

    void clearBlock() {
        pendingRelease = guarding = false;
        heldTicks = moveTicksLeft = 0;
    }

    void released() {
        occupied = released = true;
        clearBlock();
    }

    void endTick() {
        occupied = released = attacked = false;
        if (moveTicksLeft > 0) moveTicksLeft--;
        if (guarding && heldTicks < 2) heldTicks++;
    }

    void reset() {
        clearBlock();
        endTick();
    }
}
