package cn.leader.module.impl.combat.shared;

public final class SprintRecoveryCheck {
    private static void check(boolean result, String scenario) {
        if (!result) throw new AssertionError(scenario);
    }

    public static void main(String[] args) {
        var recovery = new SprintRecovery();
        recovery.damage(10);
        check(!recovery.active(10, 5), "damage without motion");
        check(recovery.motion(13, 0), "delayed damage pair starts recovery");
        recovery.combatTick(13);
        check(recovery.active(17, 5) && !recovery.active(18, 5), "delayed motion and expiration");
        recovery.motion(21, 0);
        check(!recovery.active(21, 5), "motion without damage");
        recovery.damage(22);
        recovery.combatTick(23);
        check(recovery.active(23, 1) && !recovery.active(24, 1), "reverse delivery between ticks");
        recovery.clear();
        check(recovery.motion(31, 10), "hurt fallback");
        recovery.combatTick(31);
        check(!recovery.motion(32, 9) && !recovery.motion(33, 8), "continuing velocity is not a new hit");
        check(!recovery.active(34, 3), "resume on schedule while hurtTime still positive");
        check(recovery.damage(34), "a fresh damage event can match reversed motion");
        recovery.combatTick(34);
        check(!recovery.motion(35, 9), "one pause per damage window");
        check(recovery.active(38, 5) && !recovery.active(39, 5), "second hit refreshes the timer");
        recovery.clear();
        recovery.damage(40);
        check(recovery.motion(40, 10), "hit in packet order");
        recovery.combatTick(40);
        for (int i = 1; i < 10; i++) {
            check(!recovery.motion(40 + i, 10 - i), "duplicate velocity at tick " + i);
            recovery.combatTick(40 + i);
            check(recovery.active(40 + i, 5) == (i < 5), "no sliding expiration at tick " + i);
        }
        recovery.clear();
        recovery.begin(40);
        recovery.clear();
        recovery.combatTick(41);
        check(!recovery.active(41, 20), "reset clears pending hit");
        recovery.damage(42);
        recovery.clear();
        recovery.motion(43, 0);
        check(!recovery.active(43, 5), "reset clears unmatched damage");
        for (int duration = 1; duration <= 20; duration++) {
            recovery.clear();
            recovery.begin(100);
            for (int i = 0; i <= 21; i++) {
                recovery.combatTick(101 + i);
                check(recovery.active(101 + i, duration) == (i < duration), "duration " + duration);
            }
        }
        System.out.println("Sprint recovery checks passed");
    }
}
