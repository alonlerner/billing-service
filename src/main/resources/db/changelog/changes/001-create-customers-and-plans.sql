--liquibase formatted sql

--changeset alon:001-create-customers
CREATE TABLE customers (
    id          UUID          NOT NULL,
    name        VARCHAR(200)  NOT NULL,
    email       VARCHAR(320)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version     BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_customers PRIMARY KEY (id)
);
CREATE UNIQUE INDEX uq_customers_email ON customers (lower(email));
--rollback DROP TABLE customers;

--changeset alon:001-create-plans
CREATE TABLE plans (
    id                UUID           NOT NULL,
    name              VARCHAR(100)   NOT NULL,
    price_amount      NUMERIC(12,2)  NOT NULL,
    currency          VARCHAR(3)     NOT NULL,
    billing_interval  VARCHAR(10)    NOT NULL,
    status            VARCHAR(10)    NOT NULL DEFAULT 'ACTIVE',
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version           BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT pk_plans PRIMARY KEY (id),
    CONSTRAINT ck_plans_price_non_negative CHECK (price_amount >= 0),
    CONSTRAINT ck_plans_currency_supported CHECK (currency IN ('USD', 'EUR', 'ILS')),
    CONSTRAINT ck_plans_billing_interval   CHECK (billing_interval IN ('MONTH', 'YEAR')),
    CONSTRAINT ck_plans_status             CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);
CREATE UNIQUE INDEX uq_plans_active_name ON plans (lower(name)) WHERE status = 'ACTIVE';
--rollback DROP TABLE plans;