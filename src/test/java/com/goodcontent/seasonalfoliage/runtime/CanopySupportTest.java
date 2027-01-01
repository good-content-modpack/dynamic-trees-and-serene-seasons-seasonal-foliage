package com.goodcontent.seasonalfoliage.runtime;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CanopySupportTest {
    private final BlockPos wood = new BlockPos(5, 80, 5);
    private final BlockPos inner = wood.east();
    private final BlockPos outer = inner.above();

    @Test void clusterCannotSupportItselfOrBorrowDiagonalSupport() {
        var cluster = Set.of(outer, outer.east(), outer.above(), outer.east().above());
        assertEquals(cluster, CanopySupport.detached(cluster, wood::equals));
        assertTrue(CanopySupport.detached(cluster, inner::equals).isEmpty());
        assertEquals(Set.of(outer), CanopySupport.detached(Set.of(outer), wood::equals));
    }

    @Test void recordedEdgeProtectsOnlyItsOwnComponent() {
        var edge = new BlockPos(15, 80, 5);
        var leaves = Set.of(inner, outer, edge, edge.west());
        assertEquals(leaves, CanopySupport.detached(leaves, p -> false));
        assertEquals(Set.of(inner, outer), CanopySupport.detached(leaves, edge.east()::equals));
    }

    @Test void queuedLeafNeedsEveryLiveLinkAndCanResumeAfterBudgetExhaustion() {
        var tree = new CanopySupport();
        tree.link(inner, Direction.EAST);
        tree.link(outer, Direction.UP);
        CanopySupport.Edge valid = (p, dir, branch) -> branch
                ? p.equals(wood) && dir == Direction.EAST : p.equals(inner) && dir == Direction.UP;
        assertEquals(CanopySupport.Path.DEFER, tree.check(outer, 1, 8, valid));
        assertEquals(CanopySupport.Path.CONNECTED, tree.check(outer, 2, 8, valid));
        assertEquals(CanopySupport.Path.BROKEN, tree.check(outer, 2, 8, (p,d,b) -> !p.equals(inner)));
        assertEquals(CanopySupport.Path.BROKEN, tree.check(outer, 2, 8, (p,d,b) -> !b));
        assertEquals(CanopySupport.Path.BROKEN, tree.check(outer.east(), 2, 8, valid));
    }

    @Test void isolatedTipDoesNotPinASheddingBranch() {
        var tree = new CanopySupport();
        tree.link(inner, Direction.EAST);
        tree.link(outer, Direction.UP);
        assertFalse(tree.selected(outer, outer::equals));
        assertTrue(tree.selected(inner, inner::equals));
        assertTrue(tree.selected(outer, Set.of(inner, outer)::contains));
        assertFalse(tree.selected(outer, inner::equals));
    }

    @Test void sheddingPreservesBridgeForRetainedDescendantsOnly() {
        var tree = new CanopySupport();
        tree.link(inner, Direction.EAST);
        tree.link(outer, Direction.UP);
        tree.link(outer.east(), Direction.EAST);
        tree.link(inner.south(), Direction.SOUTH);
        assertTrue(tree.retain(outer.east(), true));
        assertFalse(tree.retain(inner.south(), false));
        assertTrue(tree.retain(outer, false));
        assertTrue(tree.retain(inner, false));
    }
}
