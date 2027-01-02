package cn.leader.module.impl.combat;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** One fixed delay per hold. An empty queue does not end the hold. */
final class BacktrackWindow<T> {
    private record Entry<T>(int due, T packet) {}
    private final ArrayDeque<Entry<T>> queue = new ArrayDeque<>();
    private int tick;
    private int delay;
    private long lastFlush;

    boolean holding() {
        return delay != 0;
    }

    boolean start(int milliseconds, double cooldown, long now) {
        if (cooldown != 0 && Math.abs(now - lastFlush) <= cooldown * 1000 - 20) return false;
        delay = Math.max(1, milliseconds / 50);
        return true;
    }

    void hold(T packet) {
        queue.addLast(new Entry<>(tick + delay, packet));
    }

    void endTick(Consumer<T> deliver) {
        // OpenB4 tests the current tick before incrementing, including tick zero.
        int current = tick++;
        while (!queue.isEmpty() && queue.getFirst().due <= current) {
            deliver.accept(queue.removeFirst().packet);
        }
    }

    void reset(long now, Consumer<T> deliver) {
        tick = delay = 0;
        lastFlush = now;
        if (deliver == null) queue.clear();
        else while (!queue.isEmpty()) deliver.accept(queue.removeFirst().packet);
    }
}
