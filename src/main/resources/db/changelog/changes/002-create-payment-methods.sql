--liquibase formatted sql

--changeset alon:002-create-payment-methods
-- customer_id references billing's customers table: a database guard behind billing's own check (D34).
-- Customers are never deleted, so the key never blocks a delete.
CREATE TABLE payment_methods (
    id            UUID          NOT NULL,
    customer_id   UUID          NOT NULL,
    token         VARCHAR(255)  NOT NULL,
    brand         VARCHAR(20)   NOT NULL,
    last4         VARCHAR(4)    NOT NULL,
    expiry_month  DATE          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version       BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_payment_methods PRIMARY KEY (id),
    CONSTRAINT fk_payment_methods_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT ck_payment_methods_brand CHECK (brand IN ('VISA', 'MASTERCARD', 'AMEX', 'OTHER')),
    CONSTRAINT ck_payment_methods_last4 CHECK (last4 ~ '^[0-9]{4}$'),
    CONSTRAINT ck_payment_methods_expiry_first_of_month CHECK (EXTRACT(DAY FROM expiry_month) = 1)
);
CREATE INDEX ix_payment_methods_customer_id ON payment_methods (customer_id);
CREATE UNIQUE INDEX uq_payment_methods_token ON payment_methods (token);
--rollback DROP TABLE payment_methods;
