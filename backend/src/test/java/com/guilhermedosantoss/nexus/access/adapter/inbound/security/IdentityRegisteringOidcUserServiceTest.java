package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UntrustedIdentityIssuerException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * O principal de uma sessão do navegador só existe depois de a identidade ser registrada, e só o
 * emissor e o subject do token validado chegam ao registro ({@code IAM-02}).
 */
class IdentityRegisteringOidcUserServiceTest {

  private static final String ISSUER = "https://identity.test/realms/nexus";
  private static final String SUBJECT = "6f1c2d4e-person";
  private static final IdentityId IDENTITY = new IdentityId(UUID.randomUUID());

  private final OidcUser validatedUser = user();
  private final List<RegisterIdentityInput> registrations = new ArrayList<>();

  @Test
  void theIdentityIsRegisteredFromTheIdTokenAndCarriedByThePrincipal() {
    var service = service(input -> new RegisteredIdentity(IDENTITY, true));

    OidcUser principal = service.loadUser(null);

    assertThat(registrations).containsExactly(new RegisterIdentityInput(ISSUER, SUBJECT));
    assertThat(principal)
        .isInstanceOfSatisfying(
            AuthenticatedBrowserUser.class,
            user -> {
              assertThat(user.identityId()).isEqualTo(IDENTITY);
              assertThat(user.firstAccess()).isTrue();
              assertThat(user.getSubject()).isEqualTo(SUBJECT);
              assertThat(user.displayName()).isEmpty();
            });
  }

  /**
   * O nome que a sessão mostra é o que o caso de uso registrou, limpo, e nunca a claim como o
   * provedor a enviou: o que a pessoa lê como o próprio nome é o que os colegas leem nas listas de
   * membros ({@code GOV-27}).
   */
  @Test
  void thePrincipalCarriesTheRecordedNameAndNotTheRawClaim() {
    var service =
        service(input -> new RegisteredIdentity(IDENTITY, false, Optional.of("Ana Maria")));

    OidcUser principal = service.loadUser(null);

    assertThat(principal)
        .isInstanceOfSatisfying(
            AuthenticatedBrowserUser.class,
            user -> assertThat(user.displayName()).contains("Ana Maria"));
  }

  /** Duas sessões da mesma identidade se distinguem pelo nome com que foram abertas. */
  @Test
  void theNameIsPartOfThePrincipalsEquality() {
    OidcUser named =
        service(input -> new RegisteredIdentity(IDENTITY, false, Optional.of("Ana Maria")))
            .loadUser(null);
    OidcUser sameName =
        service(input -> new RegisteredIdentity(IDENTITY, false, Optional.of("Ana Maria")))
            .loadUser(null);
    OidcUser unnamed = service(input -> new RegisteredIdentity(IDENTITY, false)).loadUser(null);

    assertThat(named).isEqualTo(sameName).hasSameHashCodeAs(sameName).isNotEqualTo(unnamed);
  }

  @Test
  void anUntrustedIssuerRefusesTheLoginAsAnAuthenticationFailure() {
    var service =
        service(input -> {
          throw new UntrustedIdentityIssuerException(input.issuer());
        });

    assertThatThrownBy(() -> service.loadUser(null))
        .isInstanceOfSatisfying(
            OAuth2AuthenticationException.class,
            refused ->
                assertThat(refused.getError().getErrorCode())
                    .isEqualTo(IdentityRegisteringOidcUserService.INVALID_IDENTITY));
  }

  @Test
  void valuesNoCompliantProviderSendsRefuseTheLogin() {
    var service =
        service(input -> {
          throw new IllegalArgumentException("subject");
        });

    assertThatThrownBy(() -> service.loadUser(null))
        .isInstanceOf(OAuth2AuthenticationException.class);
  }

  /**
   * Uma indisponibilidade ou um defeito não é um login recusado: mantém o próprio tipo e a própria
   * resposta.
   */
  @Test
  void anyOtherFailurePropagatesUnchangedAndNoPrincipalIsBuilt() {
    IllegalStateException outage = new IllegalStateException("database unavailable");
    var service =
        service(input -> {
          throw outage;
        });

    assertThatThrownBy(() -> service.loadUser(null)).isSameAs(outage);
  }

  @Test
  void thePrincipalNeverPrintsItsClaims() {
    var service = service(input -> new RegisteredIdentity(IDENTITY, false));

    assertThat(service.loadUser(null).toString())
        .doesNotContain(SUBJECT, ISSUER, "token-value")
        .contains(IDENTITY.toString());
  }

  private IdentityRegisteringOidcUserService service(RegisterIdentityUseCase useCase) {
    RegisterIdentityUseCase recording =
        input -> {
          registrations.add(input);
          return useCase.execute(input);
        };
    return new IdentityRegisteringOidcUserService(request -> validatedUser, recording);
  }

  private static OidcUser user() {
    Instant now = Instant.now();
    OidcIdToken idToken =
        new OidcIdToken(
            "token-value",
            now,
            now.plusSeconds(300),
            Map.of("iss", ISSUER, "sub", SUBJECT, "aud", List.of("nexus-bff")));
    return new DefaultOidcUser(List.of(), idToken);
  }
}
