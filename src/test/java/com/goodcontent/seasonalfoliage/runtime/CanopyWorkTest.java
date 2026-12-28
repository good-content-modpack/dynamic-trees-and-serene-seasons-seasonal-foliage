package com.goodcontent.seasonalfoliage.runtime;

import java.util.LinkedHashMap;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CanopyWorkTest {
    @Test void fullUnpublishedPrefixCannotSpendTheNextTicksFirstProbe() {
        var pending = new LinkedHashMap<Integer, Integer>();
        for (int key = 0; key < 32; key++) pending.put(key, key * 17);
        pending.put(32, 99);
        for (int i = 0; i < 32; i++) {
            var unpublished = CanopyWork.takeFirst(pending);
            assertEquals(i, unpublished.getKey());
            pending.put(unpublished.getKey(), unpublished.getValue());
        }
        var ready = CanopyWork.takeFirst(pending);
        assertEquals(32, ready.getKey());
        assertEquals(99, ready.getValue());
        assertEquals(0, pending.get(0));
        assertEquals(31 * 17, pending.get(31));
    }

    @Test void minimumBudgetCoversSnowAndWebInOneLeafOperation() {
        assertEquals(1, CanopyWork.mutationReserve(false, false));
        assertEquals(2, CanopyWork.mutationReserve(false, true));
        assertEquals(3, CanopyWork.mutationReserve(true, false));
        assertEquals(CanopyWork.MINIMUM_MUTATIONS, CanopyWork.mutationReserve(true, true));
    }

    @Test void snowDestinationIsAboveTakenHeightEvenBelowZero() {
        assertEquals(65, CanopyWork.snowDestinationY(64));
        assertEquals(-31, CanopyWork.snowDestinationY(-32));
    }
}
