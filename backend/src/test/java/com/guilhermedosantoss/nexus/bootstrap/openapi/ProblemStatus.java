package com.guilhermedosantoss.nexus.bootstrap.openapi;

import java.util.Set;

/**
 * How the contract names each error status in a response description and what its example {@code
 * detail} says (API-03). The real {@code type} and {@code title} come from {@code ProblemTypes};
 * this is only the wording of the documentation.
 */
enum ProblemStatus {
  BAD_REQUEST(400, "Requisição inválida"),
  UNAUTHORIZED(401, "Sem sessão válida"),
  FORBIDDEN(403, "Recusado"),
  NOT_FOUND(404, "Não encontrado"),
  CONFLICT(409, "Conflito com o estado atual"),
  PRECONDITION_FAILED(412, "Versão desatualizada"),
  CONTENT_TOO_LARGE(413, "Corpo acima de 64 KB"),
  UNPROCESSABLE(422, "Regra de negócio violada"),
  PRECONDITION_REQUIRED(428, "If-Match obrigatório"),
  TOO_MANY_REQUESTS(429, "Limite de requisições esgotado; esperar os segundos de Retry-After"),
  UNAVAILABLE(503, "Indisponível; nada foi alterado e o pedido pode ser repetido");

  private final int status;
  private final String title;

  ProblemStatus(int status, String title) {
    this.status = status;
    this.title = title;
  }

  static ProblemStatus of(int status) {
    for (ProblemStatus candidate : values()) {
      if (candidate.status == status) {
        return candidate;
      }
    }
    throw new IllegalArgumentException("No documented problem status " + status);
  }

  /**
   * The wording of a response with these codes. A lost result of a charge is the one 503 after
   * which something may have changed: promising the opposite would invite a second charge.
   */
  String titleFor(Set<String> codes) {
    return codes.contains("payment.result_not_stored")
        ? "Indisponível; nada foi alterado, exceto em `payment.result_not_stored`, em que a cobrança"
            + " pode existir. Repita com a mesma `Idempotency-Key`"
        : title;
  }

  /** The example's detail: a fixed sentence per code in the real API, described here. */
  String exampleDetail() {
    return "Frase fixa por código; o significado de cada código está no catálogo de erros.";
  }
}
