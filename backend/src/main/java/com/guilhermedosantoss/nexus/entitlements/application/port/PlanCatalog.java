package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.util.Optional;

/**
 * Read access to the product's plan catalog.
 *
 * <p>The catalog is global and public product information: the implementation reads it under the
 * named exception of ADR-014 (the runtime role may select the catalog columns of {@code plans} and
 * nothing else of any global table). It never writes: the catalog changes only by migration.
 */
public interface PlanCatalog {

  /** The plan with this code, or empty if the catalog does not have it. */
  Optional<Plan> find(PlanCode code);
}
