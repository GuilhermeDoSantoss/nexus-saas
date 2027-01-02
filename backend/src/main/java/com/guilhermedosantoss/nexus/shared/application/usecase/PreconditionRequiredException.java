package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 428 request.precondition_required} ({@code API-04}, RFC 6585, seção 3): uma mudança que
 * tem de citar a versão em que se baseou chegou sem ela. Nada foi escrito. É lançada por {@link
 * VersionCondition} quando o caso de uso avalia a precondição, depois das conferências normais.
 *
 * <p>Dois casos usam o mesmo código, cada um com um texto que diz como enviar de novo, como a RFC
 * 6585 pede: {@code If-Match} ausente e {@code If-Match: *}. O curinga é HTTP válido e verdadeiro
 * para todo recurso que existe (RFC 9110, seção 13.1.1), então é uma precondição, mas não a que
 * esta API exige: ele não consegue dizer ao servidor que o cliente trabalhou sobre a cópia atual, o
 * objetivo que a RFC 6585 dá à exigência de requisições condicionais. Recusá-lo é uma regra do
 * Nexus, não um erro de sintaxe, e por isso é {@code 428}, não {@code 400}; e não é uma condição
 * que falhou, e por isso não é {@code 412}. O texto nunca repete o valor enviado.
 */
public final class PreconditionRequiredException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.precondition_required");

  private PreconditionRequiredException(String detail) {
    super(CODE, ErrorCategory.PRECONDITION_REQUIRED, detail);
  }

  /** {@code If-Match} não foi enviado. */
  public static PreconditionRequiredException missing() {
    return new PreconditionRequiredException(
        "Send If-Match with the ETag of the version you read.");
  }

  /** {@code If-Match: *} foi enviado: não cita versão nenhuma. */
  public static PreconditionRequiredException wildcard() {
    return new PreconditionRequiredException(
        "If-Match: * names no version and is not accepted here."
            + " Send If-Match with the ETag of the version you read.");
  }
}
