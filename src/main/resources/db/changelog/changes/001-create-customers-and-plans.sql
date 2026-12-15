--liquibase formatted sql

--changeset alon:001-create-customers
CREATE TABLE customers (
    id          UUID          PRIMARY KEY,
    name        VARCHAR(200)  NOT NULL,
    email       VARCHAR(320)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version     BIGINT        NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_customers_email ON customers (lower(email));
--rollback DROP TABLE customers;

--changeset alon:001-create-plans
CREATE TABLE plans (
    id                UUID           PRIMARY KEY,
    name              VARCHAR(100)   NOT NULL,
    price_amount      NUMERIC(12,2)  NOT NULL CHECK (price_amount >= 0),
    currency          CHAR(3)        NOT NULL,
    billing_interval  VARCHAR(10)    NOT NULL CHECK (billing_interval IN ('MONTH', 'YEAR')),
    status            VARCHAR(10)    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version           BIGINT         NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_plans_active_name ON plans (lower(name)) WHERE status = 'ACTIVE';
--rollback DROP TABLE plans;