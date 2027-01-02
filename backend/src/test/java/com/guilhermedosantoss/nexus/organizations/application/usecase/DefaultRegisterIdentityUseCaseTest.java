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
 * O caso de uso só decide duas coisas antes de tocar o registro: se os valores podem vir de um
 * provedor em conformidade e se o provedor é de confiança. Tudo sobre unicidade e concorrência é o
 * contrato do registro e é testado no PostgreSQL ({@code IdentityRegistrationIntegrationTest}).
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
   * A resposta leva o nome exatamente como foi gravado: limpo, nunca a claim como recebida. A
   * sessão mostra este valor à pessoa, então ele tem de ser o que os colegas veem ({@code GOV-27}).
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
   * A claim do nome é limpa e gravada depois do registro; uma claim sem nada aproveitável registra
   * a ausência, então um nome removido no provedor deixa de ser mostrado ({@code GOV-27}).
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

  /** Nada chega ao banco para um emissor que ninguém configurou, nem uma inserção que falha. */
  @Test
  void refusesAnUntrustedIssuerWithoutTouchingTheRegistry() {
    assertThatThrownBy(
            () -> useCase.execute(new RegisterIdentityInput("https://evil.example/x", "subject")))
        .isInstanceOf(UntrustedIdentityIssuerException.class)
        .hasMessageContaining("https://evil.example/x")
        .hasMessageNotContaining("subject");
    assertThat(registry.received).isEmpty();
  }

  /** Os emissores são comparados como textos exatos, como faz o OpenID Connect. */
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

  /** Registra o que lhe foi pedido e responde uma identidade fixa. */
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
