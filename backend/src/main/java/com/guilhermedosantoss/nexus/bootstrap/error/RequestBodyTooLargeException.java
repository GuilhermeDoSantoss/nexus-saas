package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;

/**
 * O corpo da requisição é maior do que a API aceita (SEC-02). Responde-se {@code 413
 * request.body_too_large}.
 *
 * <p>Não é checada, de propósito. É lançada antes de a requisição chegar à aplicação (um {@code
 * Content-Length} declarado acima do limite) ou de dentro do fluxo do corpo, enquanto um conversor
 * o lê (um corpo sem tamanho declarado que passa do limite). Uma {@code IOException} seria
 * entendida como "o cliente foi embora" pelo filtro de erros e pelos conversores, e quem chama
 * receberia {@code 400}, ou nada, em vez de {@code 413}. A mensagem é fixa.
 */
public final class RequestBodyTooLargeException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public RequestBodyTooLargeException() {
    super("Request body too large", null, false, false);
  }
}
