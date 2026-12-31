package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.TrustedIdentityIssuers;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link RegisterIdentityUseCase} padrão: valida, confere o emissor e delega ao registro.
 *
 * <p>A ordem importa: os valores são validados e o emissor é conferido antes de o registro ser
 * tocado, então um principal malformado ou de um emissor sem confiança nunca chega ao banco, nem
 * como um INSERT que falhou. O caso de uso não acrescenta regra própria sobre unicidade ou
 * concorrência: isso é contrato do registro, garantido pelo banco, porque uma conferência feita
 * aqui sempre poderia perder uma corrida.
 *
 * <p>Os dois passos podem ser repetidos sem efeito a mais, e o login conta com isso: se a conexão
 * com o banco cair no meio, a pessoa entra de novo, sem precisar conferir nada antes (R-19).
 */
public final class DefaultRegisterIdentityUseCase implements RegisterIdentityUseCase {

  private final IdentityRegistry registry;
  private final TrustedIdentityIssuers trustedIssuers;

  public DefaultRegisterIdentityUseCase(
      IdentityRegistry registry, TrustedIdentityIssuers trustedIssuers) {
    this.registry = Objects.requireNonNull(registry, "registry");
    this.trustedIssuers = Objects.requireNonNull(trustedIssuers, "trustedIssuers");
  }

  @Override
  public RegisteredIdentity execute(RegisterIdentityInput input) {
    Objects.requireNonNull(input, "input");
    ExternalIdentity externalIdentity = new ExternalIdentity(input.issuer(), input.subject());
    if (!trustedIssuers.trusts(externalIdentity.issuer())) {
      throw new UntrustedIdentityIssuerException(externalIdentity.issuer());
    }
    RegisteredIdentity registered = registry.register(externalIdentity);
    // Depois do registro, porque a função de escrita só altera uma linha que existe. O nome é limpo
    // aqui; uma claim sem nada aproveitável apaga o nome guardado (GOV-27).
    Optional<DisplayName> displayName = DisplayName.fromClaim(input.displayName());
    registry.recordDisplayName(externalIdentity, displayName);
    // Devolvido só depois de gravado, para o nome que a pessoa vê como seu na sessão ser o que os
    // colegas veem nas listas, e nunca a claim como chegou.
    return registered.named(displayName.map(DisplayName::value));
  }
}
