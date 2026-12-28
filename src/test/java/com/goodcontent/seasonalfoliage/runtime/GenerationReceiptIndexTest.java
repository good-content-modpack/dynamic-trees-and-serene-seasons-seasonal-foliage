package com.goodcontent.seasonalfoliage.runtime;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GenerationReceiptIndexTest {
    @Test void overlapReplacesOnlyTheSameKindAndPositionWithoutAliasingNbt() {
        var index = GenerationReceiptIndex.from(new CompoundTag());
        index.addReviewed(rows(row(true, 8, 1), row(false, 8, 1), row(false, 9, 1)));
        for (int i = 2; i <= 100; i++) {
            var additions = rows(row(true, 8, i), row(false, 8, i));
            assertTrue(index.canAdd(additions, 3));
            index.addReviewed(additions);
            additions.getCompound(0).putInt("marker", -1);
        }
        var copy = index.detached().getList("leaves", Tag.TAG_COMPOUND);
        assertEquals(3, copy.size());
        assertEquals(9, copy.getCompound(0).getLong("pos"));
        assertEquals(1, copy.getCompound(0).getInt("marker"));
        assertTrue(copy.getCompound(1).getBoolean("header"));
        assertEquals(100, copy.getCompound(1).getInt("marker"));
        assertEquals(100, copy.getCompound(2).getInt("marker"));
        copy.remove(0);
        assertEquals(3, index.detached().getList("leaves", Tag.TAG_COMPOUND).size());
    }

    @Test void overCapacityAndAmbiguousSavedRowsAreNotAdopted() {
        var index = GenerationReceiptIndex.from(new CompoundTag());
        index.addReviewed(rows(row(false, 8, 1)));
        assertFalse(index.canAdd(rows(row(false, 8, 2), row(false, 9, 2)), 1));
        assertFalse(index.canAdd(rows(row(false, 8, 2), row(false, 8, 3)), 4));
        var conflicting = index.detached();
        conflicting.getList("leaves", Tag.TAG_COMPOUND).add(row(false, 8, 2));
        assertNull(GenerationReceiptIndex.from(conflicting));
        assertEquals(1, index.detached().getList("leaves", Tag.TAG_COMPOUND).getCompound(0).getInt("marker"));
    }

    private static CompoundTag row(boolean header, long position, int marker) {
        var row = new CompoundTag();
        if (header) row.putBoolean("header", true);
        row.putLong(header ? "root" : "pos", position);
        row.putInt("marker", marker);
        return row;
    }

    private static ListTag rows(CompoundTag... values) {
        var result = new ListTag();
        for (CompoundTag value : values) result.add(value);
        return result;
    }
}
