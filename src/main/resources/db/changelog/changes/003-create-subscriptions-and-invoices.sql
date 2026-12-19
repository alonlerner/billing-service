--liquibase formatted sql

--changeset alon:003-create-subscriptions
-- References customers and plans (billing) and payment_methods (payments), a guard behind billing's own checks.
-- uq_subscriptions_id_customer exists to be the target of the invoices foreign key (D53).
CREATE TABLE subscriptions (
    id                    UUID         NOT NULL,
    customer_id           UUID         NOT NULL,
    plan_id               UUID         NOT NULL,
    payment_method_id     UUID         NOT NULL,
    billing_interval      VARCHAR(10)  NOT NULL,
    anchor                TIMESTAMPTZ  NOT NULL,
    period_number         INTEGER      NOT NULL,
    current_period_start  TIMESTAMPTZ  NOT NULL,
    current_period_end    TIMESTAMPTZ  NOT NULL,
    status                VARCHAR(20)  NOT NULL,
    cancel_at_period_end  BOOLEAN      NOT NULL DEFAULT FALSE,
    canceled_at           TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version               BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_subscriptions PRIMARY KEY (id),
    CONSTRAINT uq_subscriptions_id_customer UNIQUE (id, customer_id),
    CONSTRAINT fk_subscriptions_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_subscriptions_plan FOREIGN KEY (plan_id) REFERENCES plans (id),
    CONSTRAINT fk_subscriptions_payment_method FOREIGN KEY (payment_method_id) REFERENCES payment_methods (id),
    CONSTRAINT ck_subscriptions_billing_interval CHECK (billing_interval IN ('MONTH', 'YEAR')),
    CONSTRAINT ck_subscriptions_status
        CHECK (status IN ('INCOMPLETE', 'INCOMPLETE_EXPIRED', 'ACTIVE', 'CANCELED')),
    CONSTRAINT ck_subscriptions_period_number CHECK (period_number >= 1),
    CONSTRAINT ck_subscriptions_period_order CHECK (current_period_end > current_period_start),
    CONSTRAINT ck_subscriptions_canceled_at CHECK ((status = 'CANCELED') = (canceled_at IS NOT NULL)),
    CONSTRAINT ck_subscriptions_cancel_at_period_end CHECK (NOT cancel_at_period_end OR status = 'ACTIVE')
);
CREATE INDEX ix_subscriptions_customer_id ON subscriptions (customer_id);
CREATE INDEX ix_subscriptions_plan_id ON subscriptions (plan_id);
CREATE INDEX ix_subscriptions_payment_method_id ON subscriptions (payment_method_id);
-- One live subscription per customer (D49).
CREATE UNIQUE INDEX uq_subscriptions_live_customer ON subscriptions (customer_id)
    WHERE status IN ('INCOMPLETE', 'ACTIVE');
--rollback DROP TABLE subscriptions;

--changeset alon:003-create-invoices
CREATE SEQUENCE invoice_number_seq AS BIGINT;
CREATE TABLE invoices (
    id               UUID           NOT NULL,
    number           BIGINT         NOT NULL,
    subscription_id  UUID           NOT NULL,
    customer_id      UUID           NOT NULL,
    period_start     TIMESTAMPTZ    NOT NULL,
    period_end       TIMESTAMPTZ    NOT NULL,
    total_amount     NUMERIC(12,2)  NOT NULL,
    currency         VARCHAR(3)     NOT NULL,
    status           VARCHAR(10)    NOT NULL,
    paid_at          TIMESTAMPTZ,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version          BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT pk_invoices PRIMARY KEY (id),
    CONSTRAINT uq_invoices_number UNIQUE (number),
    CONSTRAINT fk_invoices_subscription_customer
        FOREIGN KEY (subscription_id, customer_id) REFERENCES subscriptions (id, customer_id),
    CONSTRAINT ck_invoices_number_positive CHECK (number > 0),
    CONSTRAINT ck_invoices_period_order CHECK (period_end > period_start),
    CONSTRAINT ck_invoices_total_non_negative CHECK (total_amount >= 0),
    CONSTRAINT ck_invoices_currency_supported CHECK (currency IN ('USD', 'EUR', 'ILS')),
    CONSTRAINT ck_invoices_status CHECK (status IN ('OPEN', 'PAID', 'VOID')),
    CONSTRAINT ck_invoices_paid_at CHECK ((status = 'PAID') = (paid_at IS NOT NULL))
);
CREATE INDEX ix_invoices_subscription_id ON invoices (subscription_id);
-- Billing history: a customer's invoices, paginated by ID.
CREATE INDEX ix_invoices_customer_id_id ON invoices (customer_id, id);
-- One invoice per billing period, not counting voided ones (D50).
CREATE UNIQUE INDEX uq_invoices_live_period ON invoices (subscription_id, period_start) WHERE status <> 'VOID';
--rollback DROP TABLE invoices;
--rollback DROP SEQUENCE invoice_number_seq;

--changeset alon:003-create-invoice-lines
-- The primary key starts with invoice_id, so it also serves as the foreign key's index.
CREATE TABLE invoice_lines (
    invoice_id   UUID           NOT NULL,
    line_number  INTEGER        NOT NULL,
    description  VARCHAR(200)   NOT NULL,
    amount       NUMERIC(12,2)  NOT NULL,
    CONSTRAINT pk_invoice_lines PRIMARY KEY (invoice_id, line_number),
    CONSTRAINT fk_invoice_lines_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT ck_invoice_lines_line_number CHECK (line_number >= 0)
);
--rollback DROP TABLE invoice_lines;
