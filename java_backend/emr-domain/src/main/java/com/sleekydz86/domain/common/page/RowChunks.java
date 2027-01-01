package com.sleekydz86.domain.common.page;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

public final class RowChunks {

    public static final int SIZE = 500;

    private RowChunks() {
    }

    public static <R> void forEach(Function<R, List<R>> after, Consumer<? super R> sink) {
        R last = null;
        List<R> rows;
        do {
            rows = after.apply(last);
            rows.forEach(sink);
            last = rows.isEmpty() ? null : rows.get(rows.size() - 1);
        } while (rows.size() == SIZE);
    }

    public static <I> void split(List<I> ids, Consumer<List<I>> load) {
        for (int from = 0; from < ids.size(); from += SIZE) {
            load.accept(ids.subList(from, Math.min(from + SIZE, ids.size())));
        }
    }
}
