package com.alonlerner.billing.platform.id;

import com.alonlerner.billing.shared.IdGenerator;
import com.github.f4b6a3.uuid.factory.standard.TimeOrderedEpochFactory;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** UUIDv7 IDs, timestamped from the application's Clock. Thread-safe. */
@Component
public class UuidV7IdGenerator implements IdGenerator {

    private final TimeOrderedEpochFactory factory;

    public UuidV7IdGenerator(Clock clock) {
        this.factory = new TimeOrderedEpochFactory(clock);
    }

    @Override
    public UUID newId() {
        return factory.create();
    }
}
