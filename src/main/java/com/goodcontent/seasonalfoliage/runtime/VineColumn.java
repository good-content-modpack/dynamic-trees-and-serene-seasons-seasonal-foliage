package com.goodcontent.seasonalfoliage.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/** Pure bounded walk. A missing or oversized suffix never authorizes a partial column write. */
final class VineColumn {
    static final int MAX_SEGMENTS = 26;
    enum Admission { EDIT, END, UNKNOWN }
    record Step<T>(Admission admission, T edit) {}
    record Result<T>(boolean complete, List<T> edits) {}

    static <T> Result<T> walk(IntFunction<Step<T>> inspect) {
        var edits = new ArrayList<T>();
        for (int i = 0; i <= MAX_SEGMENTS; i++) {
            Step<T> next = inspect.apply(i);
            if (next.admission() == Admission.END) return new Result<>(true, List.copyOf(edits));
            if (next.admission() == Admission.UNKNOWN || i == MAX_SEGMENTS) break;
            edits.add(next.edit());
        }
        return new Result<>(false, List.of());
    }

    private VineColumn() {}
}
