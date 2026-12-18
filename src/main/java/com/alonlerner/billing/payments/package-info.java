/**
 * Payments module: payment methods, payment attempts and the provider. Other modules call it only through
 * PaymentsApi. It never depends on billing: billing calls payments, not the other way round.
 */
@ApplicationModule(allowedDependencies = {"shared", "platform :: persistence"})
package com.alonlerner.billing.payments;

import org.springframework.modulith.ApplicationModule;
