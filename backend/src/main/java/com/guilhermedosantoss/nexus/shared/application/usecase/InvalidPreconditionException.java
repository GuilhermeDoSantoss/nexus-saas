package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 400 request.invalid_precondition} ({@code API-04}): o {@code If-Match} não é HTTP válido.
 * O valor não é {@code *} nem uma lista de etiquetas de entidade como a RFC 9110 as define (seções
 * 13.1.1 e 8.8.3): por exemplo, um valor sem aspas, aspas que não fecham ou {@code *} dentro de uma
 * lista, o que a seção 13.1.1 chama de sintaticamente inválido. Ou então a lista tem mais elementos
 * do que o limite do adaptador web, a "quantidade razoável" que a seção 5.6.1.2 permite fixar
 * contra abuso. Nada foi escrito, e o valor não é devolvido.
 *
 * <p>É lançada quando o caso de uso avalia a precondição, não quando o cabeçalho é lido: uma
 * requisição que seria recusada de qualquer jeito, por exemplo pela matriz de permissões, recebe
 * essa recusa (RFC 9110, seção 13.2.1).
 */
public final class InvalidPreconditionException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.invalid_precondition");

  public InvalidPreconditionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "If-Match must be one or more entity tags as received in ETag, separated by commas.");
  }
}
