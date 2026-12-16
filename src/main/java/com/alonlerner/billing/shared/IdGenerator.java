package com.alonlerner.billing.shared;

import java.util.UUID;

/** Source of new entity IDs. Production IDs are UUIDv7, so they sort by creation time. */
public interface IdGenerator {

    UUID newId();
}
