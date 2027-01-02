package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A consulta de membership publicada por {@code organizations} ({@code ISO-06}). */
class DefaultFindActiveMembershipUseCaseTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());
  private static final ActiveMembershipQuery QUERY =
      new ActiveMembershipQuery("https://issuer.test.invalid", "subject", ORGANIZATION);

  @Test
  void anAnswerForTheRequestedOrganizationIsReturnedAsIs() {
    ActiveMembership found = membershipIn(ORGANIZATION);

    assertThat(new DefaultFindActiveMembershipUseCase(query -> Optional.of(found)).execute(QUERY))
        .contains(found);
  }

  @Test
  void noAnswerStaysEmpty() {
    assertThat(new DefaultFindActiveMembershipUseCase(query -> Optional.empty()).execute(QUERY))
        .isEmpty();
  }

  /** Uma consulta que perdeu o filtro de organização tem de falhar, e não entregar outro tenant. */
  @Test
  void anAnswerAboutAnotherOrganizationIsRefused() {
    ActiveMembership elsewhere = membershipIn(new TenantId(UUID.randomUUID()));

    assertThatThrownBy(() ->
            new DefaultFindActiveMembershipUseCase(query -> Optional.of(elsewhere)).execute(QUERY))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aFailureOfTheLookupPropagates() {
    RuntimeException outage = new IllegalStateException("unreachable");

    assertThatThrownBy(() ->
            new DefaultFindActiveMembershipUseCase(
                    query -> {
                      throw outage;
                    })
                .execute(QUERY))
        .isSameAs(outage);
  }

  @Test
  void theQueryAndTheLookupAreMandatory() {
    assertThatNullPointerException()
        .isThrownBy(
            () -> new DefaultFindActiveMembershipUseCase(query -> Optional.empty()).execute(null));
    assertThatNullPointerException().isThrownBy(() -> new DefaultFindActiveMembershipUseCase(null));
  }

  /** A consulta nunca imprime o subject, que identifica uma pessoa. */
  @Test
  void theQueryDoesNotPrintTheSubject() {
    assertThat(QUERY.toString()).doesNotContain("subject=").contains(ORGANIZATION.toString());
  }

  private static ActiveMembership membershipIn(TenantId tenant) {
    return new ActiveMembership(
        new IdentityId(UUID.randomUUID()), tenant, TenantRole.MEMBER, false);
  }
}
