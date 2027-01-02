package cn.leader.module.impl.combat.killaura;

public final class GuardCycleCheck {
    public static void main(String[] args) {
        checkRecoveryGap();
        for (int gap : new int[]{0, 2, 3, 5, 8}) verifyCycle(gap);
        GuardCycle cycle = new GuardCycle();
        cycle.attacked();
        check(!cycle.canAttack(), "duplicate attack");
        cycle.requestRelease();
        check(!cycle.canRelease(), "disable during attack must defer release");
        cycle.endTick();
        check(cycle.canRelease(), "pending release lost");
        cycle.endTick();
        check(cycle.canRelease(), "cancelled release must retry");
        cycle.released();
        check(!cycle.canAttack(), "attack during cleanup release");
        check(!cycle.canUse(), "immediate re-enable after release");
        cycle.clearBlock();
        check(!cycle.canUse(), "cleanup must preserve tick boundary");
        cycle.endTick();
        check(cycle.canUse() && cycle.canAttack(), "can't re-enable");
        cycle.used(false);
        cycle.requestRelease();
        check(!cycle.canRelease(), "foreign use and release");
        cycle.endTick();
        check(!cycle.releaseDue(0), "adopted another use");
        cycle.reset();
        check(cycle.canUse() && !cycle.canRelease(), "world reset");
        System.out.println("Guard tick checks passed");
    }

    private static void checkRecoveryGap() {
        check(GuardCycle.reserveCounter(0, true, .36, true), "ground sprint counter");
        check(!GuardCycle.reserveCounter(0, true, .24, true), "short grounded impulse");
        check(!GuardCycle.reserveCounter(0, true, .36, false), "no standing sprint");
        check(!GuardCycle.reserveCounter(1, true, .36, true), "no stale ground counter");
        check(GuardCycle.reserveCounter(2, false, .12, false), "keep rising counter");
        check(!GuardCycle.reserveCounter(3, false, .12, true), "bound rising counter");
        check(!GuardCycle.reserveCounter(2, false, -.12, true), "descending recovery");
        check(GuardCycle.recoveryGap(0, 10, false) > 0, "grounded recovery");
        check(GuardCycle.recoveryGap(0, 10, true) == 0, "reserve airborne counter");
        check(GuardCycle.recoveryGap(1, 9, true) == 0, "second airborne counter");
        check(GuardCycle.recoveryGap(2, 8, true) > 0, "recover after counter");
        check(GuardCycle.recoveryGap(-1, 10, false) == 0, "reversed clock");
        check(GuardCycle.recoveryGap(7, 10, false) == 0, "stale damage");
        check(GuardCycle.recoveryGap(6, 4, false) == 1, "last recovery step");
        check(GuardCycle.recoveryGap(0, 10, false, true) == 8, "blink movement interval");
        check(GuardCycle.recoveryGap(7, 3, false, true) == 1, "extra blink movement step");
        check(GuardCycle.recoveryGap(8, 10, false, true) == 0, "blink reblock deadline");
        check(GuardCycle.recoveryGap(0, 2, false, true) == 0, "respect short hurt time");
        check(GuardCycle.recoveryGap(0, 10, true, true) == 0, "keep first counter");
        for (int age = 0; age <= 6; age++) {
            for (int hurt = 0; hurt <= 10; hurt++) {
                int gap = GuardCycle.recoveryGap(age, hurt, false);
                check(gap >= 0 && gap <= Math.max(0, hurt - 3), "reblock before next hit");
                check(age + gap <= 7, "recovery cannot extend itself");
            }
        }
    }

    private static void verifyCycle(int gap) {
        GuardCycle cycle = new GuardCycle();
        int period = gap == 0 ? 3 : gap + 1;
        int hits = 0, moving = 0;
        for (int t = 0; t < period * 100; t++) {
            check(cycle.canUse(), "stuck at " + t);
            boolean release = cycle.releaseDue(gap);
            check(release == (t % period == (gap == 0 ? 2 : 1)), "phase at " + t);
            if (release) {
                cycle.requestRelease();
                check(cycle.canRelease(), "release denied");
                cycle.released();
                cycle.startMoving(gap);
                check(!cycle.canAttack() && !cycle.canUse(), "conflicting release");
            } else {
                check(cycle.canAttack(), "missed attack opportunity");
                cycle.attacked();
                hits++;
                if (!cycle.moving()) cycle.used(true);
            }
            if (cycle.moving()) moving++;
            cycle.endTick();
        }
        check(hits == (period - 1) * 100, "attack opportunities");
        check(moving == gap * 100, "wrong movement duration");
        cycle.startMoving(5);
        cycle.reset();
        check(!cycle.moving(), "stale movement");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
