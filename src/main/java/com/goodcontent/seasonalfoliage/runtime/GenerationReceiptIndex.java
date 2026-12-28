package com.goodcontent.seasonalfoliage.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Chunk-local receipt ownership. Callers serialize updates on the carrier lock. */
final class GenerationReceiptIndex {
    private record Key(boolean header, long position) {}
    private final CompoundTag envelope;
    private final Map<Key, CompoundTag> rows;

    private GenerationReceiptIndex(CompoundTag envelope, Map<Key, CompoundTag> rows) {
        this.envelope = envelope;
        this.rows = rows;
    }

    private static Key key(CompoundTag row) {
        boolean header = row.getBoolean("header");
        String field = header ? "root" : "pos";
        return row.contains(field, Tag.TAG_LONG) ? new Key(header, row.getLong(field)) : null;
    }

    static GenerationReceiptIndex from(CompoundTag data) {
        if (!data.isEmpty() && (!data.contains("version", Tag.TAG_INT) || data.getInt("version") != 1
                || !(data.get("leaves") instanceof ListTag))) return null;
        var rows = new LinkedHashMap<Key, CompoundTag>();
        if (data.get("leaves") instanceof ListTag raw) {
            for (Tag value : raw) {
                if (!(value instanceof CompoundTag row)) return null;
                Key key = key(row);
                if (key == null || rows.putIfAbsent(key, row.copy()) != null) return null;
            }
        }
        var envelope = new CompoundTag();
        for (String name : data.getAllKeys()) if (!name.equals("leaves")) envelope.put(name, data.get(name).copy());
        return new GenerationReceiptIndex(envelope, rows);
    }

    boolean canAdd(ListTag additions, long limit) {
        var seen = new java.util.HashSet<Key>();
        long projected = rows.size();
        for (Tag value : additions) {
            if (!(value instanceof CompoundTag row)) return false;
            Key key = key(row);
            if (key == null || !seen.add(key)) return false;
            if (!rows.containsKey(key)) projected++;
        }
        return projected <= limit;
    }

    void addReviewed(ListTag additions) {
        for (Tag value : additions) {
            CompoundTag row = (CompoundTag) value;
            Key key = key(row);
            rows.remove(key);
            rows.put(key, row.copy());
        }
    }

    CompoundTag detached() {
        CompoundTag data = envelope.copy();
        data.putInt("version", 1);
        ListTag list = new ListTag();
        for (CompoundTag row : rows.values()) list.add(row.copy());
        data.put("leaves", list);
        return data;
    }
}
