/**
 * Technical wiring: configuration, adapters for shared ports and error handling. Only the persistence package is
 * visible to other modules; the rest is wired by Spring and never called directly.
 */
@ApplicationModule(allowedDependencies = {"shared"})
package com.alonlerner.billing.platform;

import org.springframework.modulith.ApplicationModule;
