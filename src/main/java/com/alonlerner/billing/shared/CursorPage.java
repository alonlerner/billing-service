package com.alonlerner.billing.shared;

import java.util.List;

/** One page of a list ordered by ID. hasMore says whether another page follows the last item. */
public record CursorPage<T>(List<T> items, boolean hasMore) {

    public CursorPage {
        items = List.copyOf(items);
    }
}
