/**
 * Billing module: plans, customers, subscriptions and invoices. Other modules call it only through BillingApi.
 * Billing may call payments; payments never calls billing.
 */
@ApplicationModule(allowedDependencies = {"shared", "platform :: persistence", "payments"})
package com.alonlerner.billing.billing;

import org.springframework.modulith.ApplicationModule;
