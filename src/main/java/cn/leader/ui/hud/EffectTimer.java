package cn.leader.ui.hud;

/** Tracks the duration known to the client, including in-place renewals. */
public final class EffectTimer {
    private int total;
    private int last;
    private int amplifier;

    public float remaining(int ticks, int level) {
        if (ticks > last || level != amplifier || total <= 0) {
            total = ticks;
            amplifier = level;
        }
        last = ticks;
        if (ticks < 0) return 1F;
        return ticks == 0 ? 0F : (float) ticks / total;
    }
}
