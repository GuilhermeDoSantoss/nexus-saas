package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The use case decides only two things before touching the registry: the values can come from a
 * compliant provider, and the provider is trusted. Everything about uniqueness and concurrency is
 * the registry's contract and is tested against PostgreSQL ({@code
 * IdentityRegistrationIntegrationTest}).
 */
class DefaultRegisterIdentityUseCaseTest {

  private static final String TRUSTED = "https://identity.example/realms/nexus";

  private final RecordingRegistry registry = new RecordingRegistry();
  private final DefaultRegisterIdentityUseCase useCase =
      new DefaultRegisterIdentityUseCase(registry, Set.of(TRUSTED)::contains);

  @Test
  void registersAPrincipalOfATrustedIssuerAndReturnsTheRegistryAnswer() {
    RegisteredIdentity result = useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1"));

    assertThat(registry.received).containsExactly(new ExternalIdentity(TRUSTED, "subject-1"));
    assertThat(result).isEqualTo(registry.answer);
    assertThat(result.displayName()).isEmpty();
  }

  /**
   * The answer carries the name exactly as it was stored: cleaned, never the claim as received. The
   * session shows this value to the person, so it must be what colleagues see ({@code GOV-27}).
   */
  @Test
  void answersTheIdentityWithTheNameItRecorded() {
    RegisteredIdentity named =
        useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1", "  Ana \u202EMaria  "));
    RegisteredIdentity unusable =
        useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1", " \t "));

    assertThat(named.identityId()).isEqualTo(registry.answer.identityId());
    assertThat(named.firstAccess()).isEqualTo(registry.answer.firstAccess());
    assertThat(named.displayName()).contains("Ana Maria");
    assertThat(unusable.displayName()).isEmpty();
  }

  /**
   * The name claim is cleaned and recorded after the registration; a claim with nothing usable
   * records the absence, so a name removed at the provider stops being shown ({@code GOV-27}).
   */
  @Test
  void recordsTheCleanedNameOfEverySignInIncludingItsAbsence() {
    useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1", "  Ana \u202EMaria  "));
    useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1", " \t "));
    useCase.execute(new RegisterIdentityInput(TRUSTED, "subject-1"));

    assertThat(registry.names)
        .containsExactly(
            Optional.of(new DisplayName("Ana Maria")), Optional.empty(), Optional.empty());
  }

  /** Nothing reaches the database for an issuer nobody configured, not even a failed insert. */
  @Test
  void refusesAnUntrustedIssuerWithoutTouchingTheRegistry() {
    assertThatThrownBy(
            () -> useCase.execute(new RegisterIdentityInput("https://evil.example/x", "subject")))
        .isInstanceOf(UntrustedIdentityIssuerException.class)
        .hasMessageContaining("https://evil.example/x")
        .hasMessageNotContaining("subject");
    assertThat(registry.received).isEmpty();
  }

  /** Issuers are compared as exact strings, as OpenID Connect does. */
  @Test
  void aTrailingSlashMakesAnotherIssuer() {
    assertThatThrownBy(() -> useCase.execute(new RegisterIdentityInput(TRUSTED + "/", "subject")))
        .isInstanceOf(UntrustedIdentityIssuerException.class);
    assertThat(registry.received).isEmpty();
    assertThat(registry.names).isEmpty();
  }

  @Test
  void refusesValuesNoProviderSendsWithoutTouchingTheRegistry() {
    assertThatThrownBy(() -> useCase.execute(new RegisterIdentityInput(TRUSTED, " ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> useCase.execute(new RegisterIdentityInput(null, "subject")))
        .isInstanceOf(NullPointerException.class);
    assertThat(registry.received).isEmpty();
  }

  /** Records what it was asked and answers a fixed identity. */
  private static final class RecordingRegistry implements IdentityRegistry {

    private final List<ExternalIdentity> received = new ArrayList<>();
    private final RegisteredIdentity answer =
        new RegisteredIdentity(new IdentityId(UUID.randomUUID()), true);

    private final List<Optional<DisplayName>> names = new ArrayList<>();

    @Override
    public RegisteredIdentity register(ExternalIdentity externalIdentity) {
      received.add(externalIdentity);
      return answer;
    }

    @Override
    public void recordDisplayName(
        ExternalIdentity externalIdentity, Optional<DisplayName> displayName) {
      assertThat(received).as("the name follows the registration").contains(externalIdentity);
      names.add(displayName);
    }
  }
}
