package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.shared.CursorPage;
import java.util.List;
import java.util.function.Function;

/** One page of a list. To get the next one, send the last item's ID as {@code startingAfter}. */
record PageResponse<T>(List<T> data, boolean hasMore) {

    static <S, T> PageResponse<T> from(CursorPage<S> page, Function<S, T> toResponse) {
        return new PageResponse<>(page.items().stream().map(toResponse).toList(), page.hasMore());
    }
}
