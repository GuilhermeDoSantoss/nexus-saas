package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * A pessoa em nome de quem uma requisição roda, como a autenticação a estabeleceu.
 *
 * <p>Todo valor vem do lado do servidor: {@code issuer} e {@code subject} são lidos de um token de
 * identidade que a aplicação validou (assinatura, emissor, audiência, vencimento, nonce) quando a
 * sessão foi criada, e {@code identityId} é a identidade da plataforma registrada para esse par no
 * mesmo momento. Nenhum deles é tirado de um cabeçalho, de um parâmetro de consulta, de um corpo ou
 * de qualquer coisa que o navegador guarde. Só os adaptadores de entrada que têm um principal
 * autenticado constroem este valor.
 *
 * <p>Tê-lo prova a autenticação, não o acesso a uma organização: isso quem decide é o resolvedor de
 * acesso à organização.
 *
 * <p>{@link #toString()} omite o subject, que identifica uma pessoa no provedor de identidade.
 *
 * @param identityId identidade da plataforma registrada para este principal
 * @param issuer emissor do token de identidade validado
 * @param subject subject do token de identidade validado
 */
public record AuthenticatedIdentity(IdentityId identityId, String issuer, String subject) {

  /**
   * Recusa um principal incompleto.
   *
   * @throws NullPointerException se algum componente for nulo
   * @throws IllegalArgumentException se o emissor ou o subject estiver em branco
   */
  public AuthenticatedIdentity {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.isBlank() || subject.isBlank()) {
      throw new IllegalArgumentException("Issuer and subject of an identity must not be blank");
    }
  }

  @Override
  public String toString() {
    return "AuthenticatedIdentity[identityId=" + identityId + ", issuer=" + issuer + "]";
  }
}
