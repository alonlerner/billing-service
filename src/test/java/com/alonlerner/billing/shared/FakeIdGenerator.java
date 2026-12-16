package com.alonlerner.billing.shared;

import java.util.UUID;

/** Predictable IDs for tests: ...-000000000001, ...-000000000002, and so on, shaped like UUIDv7. */
public class FakeIdGenerator implements IdGenerator {

    private long sequence;

    @Override
    public UUID newId() {
        return new UUID(0x7000L, 0x8000_0000_0000_0000L | ++sequence);
    }
}
