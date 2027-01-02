package cn.leader.module.impl.movement.scaffold;

import java.util.ArrayDeque;
import java.util.HashSet;

/** Search outwards from possible landing cells. Return only the first real placement. */
public final class SnapRescuePath {
    private SnapRescuePath() {}

    @FunctionalInterface
    public interface Space {
        boolean open(int x, int drop, int z);
    }

    @FunctionalInterface
    public interface Placement<T> {
        T probe(int x, int drop, int z);
    }

    private record Cell(int x, int drop, int z) {}
    private record Step(Cell cell, int cost) {}

    public static <T> T find(int minX, int maxX, int minZ, int maxZ, int maxDrop, int radius, int budget,
                      Space space, Placement<T> placement) {
        if (budget < 1) return null;
        var queue = new ArrayDeque<Step>();
        var seen = new HashSet<Cell>();
        // A single block below either foot beats building sideways, even if it is one level lower.
        for (int drop = 0; drop <= maxDrop; drop++) {
            queue.addLast(new Step(new Cell(0, drop, 0), 1));
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (x != 0 || z != 0) queue.addLast(new Step(new Cell(x, drop, z), 1));
                }
            }
        }
        while (!queue.isEmpty()) {
            Step step = queue.removeFirst();
            Cell cell = step.cell;
            int x = cell.x, d = cell.drop, z = cell.z;
            if (Math.abs(x) > radius || Math.abs(z) > radius
                    || !seen.add(cell) || !space.open(x, d, z)) continue;
            T candidate = placement.probe(x, d, z);
            if (candidate != null) return candidate;
            if (step.cost >= budget) continue;
            // Diagonal neighbours cannot support each other. Every intermediate step
            // must expose a face towards the landing cell for the next tick.
            int cost = step.cost + 1;
            queue.addLast(new Step(new Cell(x - 1, d, z), cost));
            queue.addLast(new Step(new Cell(x + 1, d, z), cost));
            queue.addLast(new Step(new Cell(x, d, z - 1), cost));
            queue.addLast(new Step(new Cell(x, d, z + 1), cost));
        }
        return null;
    }
}
