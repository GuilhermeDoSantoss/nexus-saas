package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The plan rules that do not depend on the catalog's numbers. */
class PlanTest {

  @Test
  void newOrganizationsStartOnFree() {
    assertThat(PlanCode.startingPlan()).isEqualTo(PlanCode.FREE);
  }

  @Test
  void aPlanAllowsAtLeastOneActiveProject() {
    assertThatThrownBy(() -> new Plan(PlanCode.FREE, 0, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Plan(PlanCode.PRO, -1, true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Plan(null, 5, false)).isInstanceOf(NullPointerException.class);
  }

  /**
   * Provisioning never charges: a starting plan that needs a payment is refused, not given away.
   */
  @Test
  void onlyAPlanWithoutPaymentCanBeStarted() {
    Plan free = new Plan(PlanCode.FREE, 5, false);
    assertThat(free.requireStartableWithoutPayment()).isSameAs(free);
    assertThatThrownBy(() -> new Plan(PlanCode.FREE, 5, true).requireStartableWithoutPayment())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("FREE");
  }
}
