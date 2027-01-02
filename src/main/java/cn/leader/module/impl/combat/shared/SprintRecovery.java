package cn.leader.module.impl.combat.shared;

/** Match a local hit with its horizontal impulse, in either delivery order. */
public final class SprintRecovery {
    private static final int NONE = -1;
    private int damageTick = NONE;
    private int motionTick = NONE;
    private int hurtUntil = NONE;
    private int start = NONE;
    private boolean pending;

    public boolean damage(int tick) {
        if (recent(tick, motionTick, 2)) {
            begin(tick);
            return true;
        }
        damageTick = tick;
        return false;
    }

    public boolean motion(int tick, int hurtTime) {
        // hurtTime counts down for several movement updates. Consume it once per hit,
        // but always accept a new damage/impulse pair, including delayed delivery.
        boolean freshHurt = hurtTime > 0 && tick >= hurtUntil;
        if (freshHurt || recent(tick, damageTick, 10)) {
            begin(tick);
            return true;
        }
        motionTick = tick;
        return false;
    }

    public void begin(int tick) {
        start = tick;
        hurtUntil = tick + 10;
        pending = true;
        damageTick = motionTick = NONE;
    }

    // Packets may be processed between ticks, or replayed during an update. Count the
    // first combat update in either case, even for a one-tick pause.
    public void combatTick(int tick) {
        if (pending) {
            start = tick;
            pending = false;
        }
    }

    public boolean active(int tick, int duration) {
        return pending || recent(tick, start, duration);
    }

    private static boolean recent(int tick, int since, int duration) {
        return since != NONE && tick >= since && tick - since < duration;
    }

    public void clear() {
        pending = false;
        start = damageTick = motionTick = hurtUntil = NONE;
    }
}
