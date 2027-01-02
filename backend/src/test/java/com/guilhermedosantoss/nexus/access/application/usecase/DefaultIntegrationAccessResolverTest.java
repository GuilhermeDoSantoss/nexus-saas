package com.guilhermedosantoss.nexus.access.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * O resolvedor de acesso da integração ({@code IAM-05}) sobre um armazenamento de vínculos que o
 * teste controla: só um vínculo ativo com a organização pedida, de uma organização ativa, vira
 * acesso.
 */
class DefaultIntegrationAccessResolverTest {

  private static final ServicePrincipal PRINCIPAL =
      new ServicePrincipal("https://identity.test.invalid/realms/nexus", "service-account-a");
  private static final TenantId LINKED = TenantId.parse("7a1f6d2e-4b3c-4d5e-8f60-718293a4b5c6");
  private static final TenantId OTHER = TenantId.parse("1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b");

  private final List<ServicePrincipalLinkQuery> asked = new ArrayList<>();

  @Test
  void anActiveLinkToAnActiveOrganizationIsAccessWithoutRoleOrPerson() {
    IntegrationAccess access =
        resolver(Optional.of(new ServicePrincipalLink(LINKED, false))).resolve(PRINCIPAL, LINKED);

    assertThat(access).isEqualTo(new IntegrationAccess(LINKED, PRINCIPAL));
    assertThat(asked).containsExactly(new ServicePrincipalLinkQuery(PRINCIPAL, LINKED));
  }

  @Test
  void noActiveLinkIsNotFound() {
    assertThatThrownBy(() -> resolver(Optional.empty()).resolve(PRINCIPAL, OTHER))
        .isInstanceOf(TenantNotFoundException.class);
  }

  @Test
  void aSuspendedOrganizationIsSuspended() {
    assertThatThrownBy(() ->
            resolver(Optional.of(new ServicePrincipalLink(LINKED, true)))
                .resolve(PRINCIPAL, LINKED))
        .isInstanceOf(TenantSuspendedException.class);
  }

  /** Um armazenamento que responde por outra organização é um defeito: um erro, nunca acesso. */
  @Test
  void aLinkForAnotherOrganizationIsNeverAccess() {
    assertThatThrownBy(() ->
            resolver(Optional.of(new ServicePrincipalLink(OTHER, false)))
                .resolve(PRINCIPAL, LINKED))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aServicePrincipalNeedsAnIssuerAndASubject() {
    assertThatThrownBy(() -> new ServicePrincipal("https://issuer", " "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ServicePrincipal(" ", "subject"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private DefaultIntegrationAccessResolver resolver(Optional<ServicePrincipalLink> answer) {
    return new DefaultIntegrationAccessResolver(
        new DefaultFindServicePrincipalLinkUseCase(query -> {
          asked.add(query);
          return answer;
        }));
  }
}
