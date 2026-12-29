package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The plan rules that do not depend on the catalog's numbers. */
class PlanTest {

  private static final Optional<PaidTerms> FREE_OF_CHARGE = Optional.empty();
  private static final Optional<PaidTerms> PAID = Optional.of(new PaidTerms(Money.brl(4990), 30));

  @Test
  void newOrganizationsStartOnFree() {
    assertThat(PlanCode.startingPlan()).isEqualTo(PlanCode.FREE);
  }

  @Test
  void aPlanAllowsAtLeastOneActiveProject() {
    assertThatThrownBy(() -> new Plan(PlanCode.FREE, 0, FREE_OF_CHARGE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Plan(PlanCode.PRO, -1, PAID))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Plan(null, 5, FREE_OF_CHARGE))
        .isInstanceOf(NullPointerException.class);
  }

  /** There is one way to say that a plan is paid: it has the terms of a payment. */
  @Test
  void aPlanRequiresAPaymentExactlyWhenItHasThePriceOfOne() {
    assertThat(new Plan(PlanCode.PRO, 50, PAID).requiresPayment()).isTrue();
    assertThat(new Plan(PlanCode.FREE, 5, FREE_OF_CHARGE).requiresPayment()).isFalse();
  }

  @Test
  void aPaymentHasAPriceAndBuysAtLeastOneDay() {
    assertThatThrownBy(() -> new PaidTerms(Money.brl(4990), 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PaidTerms(Money.brl(4990), -30))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PaidTerms(null, 30)).isInstanceOf(NullPointerException.class);
  }

  /**
   * Provisioning never charges: a starting plan that needs a payment is refused, not given away.
   */
  @Test
  void onlyAPlanWithoutPaymentCanBeStarted() {
    Plan free = new Plan(PlanCode.FREE, 5, FREE_OF_CHARGE);
    assertThat(free.requireStartableWithoutPayment()).isSameAs(free);
    assertThatThrownBy(() -> new Plan(PlanCode.FREE, 5, PAID).requireStartableWithoutPayment())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("FREE");
  }
}
