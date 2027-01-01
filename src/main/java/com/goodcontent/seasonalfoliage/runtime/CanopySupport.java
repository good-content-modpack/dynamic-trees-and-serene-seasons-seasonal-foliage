package com.goodcontent.seasonalfoliage.runtime;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Temporary support links for one rooted traversal. Never persisted. */
final class CanopySupport {
    private final Map<BlockPos, Direction> parents = new HashMap<>();
    private final Set<BlockPos> required = new HashSet<>();

    void link(BlockPos child, Direction fromParent) {
        parents.put(child, fromParent);
    }

    /** A retained tip must also have a viable immediate support. Otherwise a single
     * lucky tip pins every bridge to the trunk even when its supporting leaf is due
     * to shed. Actual surviving children and vine pins still protect the entire path. */
    boolean selected(BlockPos child, Predicate<BlockPos> keep) {
        if (!keep.test(child)) return false;
        BlockPos parent = child.relative(parents.get(child).getOpposite());
        return !parents.containsKey(parent) || keep.test(parent);
    }

    /** Children are processed before their parents, including leaves retained for vines. */
    boolean retain(BlockPos child, boolean keep) {
        if (!keep && !required.contains(child)) return false;
        required.add(child.relative(parents.get(child).getOpposite()));
        return true;
    }

    enum Path { CONNECTED, BROKEN, DEFER }
    interface Edge { boolean valid(BlockPos parent, Direction toChild, boolean wood); }

    /** Recheck the entire leaf chain after a tick boundary. Only wood discovered
     * from the living trunk can terminate it. Never rely on a stale leaf frontier. */
    Path check(BlockPos source, int available, int limit, Edge edge) {
        Direction direction = parents.get(source);
        if (direction == null) return Path.BROKEN;
        while (direction != null) {
            if (limit-- == 0) return Path.BROKEN;
            if (available-- == 0) return Path.DEFER;
            BlockPos parent = source.relative(direction.getOpposite());
            Direction next = parents.get(parent);
            if (!edge.valid(parent, direction, next == null)) return Path.BROKEN;
            source = parent;
            direction = next;
        }
        return Path.CONNECTED;
    }

    /** Flood inward from external supports. An isolated cycle cannot support itself. */
    static Set<BlockPos> detached(Set<BlockPos> leaves, Predicate<BlockPos> externalSupport) {
        Set<BlockPos> remaining = new HashSet<>(leaves);
        var queue = new ArrayDeque<BlockPos>();
        Direction[] sides = Direction.values();
        for (BlockPos pos : leaves) {
            for (Direction side : sides) {
                BlockPos neighbor = pos.relative(side);
                if (!leaves.contains(neighbor) && externalSupport.test(neighbor)) {
                    remaining.remove(pos);
                    queue.add(pos);
                    break;
                }
            }
        }
        while (!queue.isEmpty()) {
            BlockPos pos = queue.remove();
            for (Direction side : sides) {
                BlockPos neighbor = pos.relative(side);
                if (remaining.remove(neighbor)) queue.add(neighbor);
            }
        }
        return remaining;
    }
}
