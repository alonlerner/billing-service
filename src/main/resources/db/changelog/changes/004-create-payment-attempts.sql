--liquibase formatted sql

--changeset alon:004-create-payment-attempts
-- invoice_id references billing's invoices table (D57). uq_payment_attempts_invoice_number starts with
-- invoice_id, so it also serves as that foreign key's index.
CREATE TABLE payment_attempts (
    id                  UUID           NOT NULL,
    invoice_id          UUID           NOT NULL,
    payment_method_id   UUID           NOT NULL,
    amount              NUMERIC(12,2)  NOT NULL,
    currency            VARCHAR(3)     NOT NULL,
    attempt_number      INTEGER        NOT NULL,
    status              VARCHAR(10)    NOT NULL,
    provider_reference  VARCHAR(255),
    decline_code        VARCHAR(50),
    retryable           BOOLEAN,
    completed_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version             BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT pk_payment_attempts PRIMARY KEY (id),
    CONSTRAINT uq_payment_attempts_invoice_number UNIQUE (invoice_id, attempt_number),
    CONSTRAINT fk_payment_attempts_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_payment_attempts_payment_method
        FOREIGN KEY (payment_method_id) REFERENCES payment_methods (id),
    CONSTRAINT ck_payment_attempts_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_payment_attempts_currency_supported CHECK (currency IN ('USD', 'EUR', 'ILS')),
    CONSTRAINT ck_payment_attempts_attempt_number CHECK (attempt_number >= 1),
    CONSTRAINT ck_payment_attempts_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'UNKNOWN')),
    CONSTRAINT ck_payment_attempts_provider_reference
        CHECK ((status = 'SUCCEEDED') = (provider_reference IS NOT NULL)),
    CONSTRAINT ck_payment_attempts_decline_code CHECK ((status = 'FAILED') = (decline_code IS NOT NULL)),
    CONSTRAINT ck_payment_attempts_retryable CHECK ((status = 'FAILED') = (retryable IS NOT NULL)),
    CONSTRAINT ck_payment_attempts_completed_at CHECK ((status <> 'PENDING') = (completed_at IS NOT NULL))
);
CREATE INDEX ix_payment_attempts_payment_method_id ON payment_attempts (payment_method_id);
-- At most one attempt per invoice that has taken money or may still take it (D56). A new attempt is PENDING, so
-- it is refused while another is unresolved, and also once one has succeeded, before the provider is called.
CREATE UNIQUE INDEX uq_payment_attempts_not_failed ON payment_attempts (invoice_id)
    WHERE status IN ('PENDING', 'UNKNOWN', 'SUCCEEDED');
--rollback DROP TABLE payment_attempts;
