package com.alonlerner.billing.billing.application;

import com.alonlerner.billing.shared.DomainValidationException;

/** The page size rule every list shares. */
final class PageLimits {

    private static final int MAX_PAGE_SIZE = 100;

    private PageLimits() {
    }

    static void require(int limit) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new DomainValidationException("page.invalid_limit",
                    "Limit must be between 1 and " + MAX_PAGE_SIZE);
        }
    }
}
