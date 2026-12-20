package com.alonlerner.billing.shared;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A broken domain rule. The code is stable and safe to expose to API clients; the message may change. Details are
 * extra facts a client can act on, and are exposed to it too.
 */
public abstract class DomainException extends RuntimeException {

    private final String code;
    private final transient Map<String, Object> details;

    protected DomainException(String code, String message) {
        this(code, message, Map.of());
    }

    protected DomainException(String code, String message, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }
}
