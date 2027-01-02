package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;
import java.util.Optional;

/**
 * O endereço de e-mail que o provedor de identidade afirma ser da pessoa autenticada, lido do ID
 * token validado na entrada e mantido na sessão do servidor ({@code GOV-30}, {@code ACC-04}).
 *
 * <p>Só é usado para provar que quem aceita um convite é o destinatário dele. Nunca é gravado: nem
 * em {@code identities}, nem na auditoria, nem nos logs. Vale para a sessão que o leva; uma sessão
 * aberta antes de o provedor começar a enviá-lo não tem endereço nenhum.
 *
 * @param address a claim {@code email}, se o token tinha uma
 * @param verified a claim {@code email_verified}; {@code false} quando ela está ausente
 */
public record ProviderEmail(Optional<String> address, boolean verified) {

  public ProviderEmail {
    Objects.requireNonNull(address, "address");
  }

  /** O endereço, só se o provedor o afirmou e o marcou como verificado. */
  public Optional<String> verifiedAddress() {
    return verified ? address : Optional.empty();
  }

  /** Um endereço é dado pessoal: nunca é impresso. */
  @Override
  public String toString() {
    return "ProviderEmail[address=<redacted>, verified=" + verified + "]";
  }
}
