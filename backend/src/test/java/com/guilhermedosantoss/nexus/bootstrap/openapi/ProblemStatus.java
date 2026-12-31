package com.guilhermedosantoss.nexus.bootstrap.openapi;

import java.util.Set;

/**
 * Como o contrato nomeia cada status de erro na descrição de uma resposta, e o que diz o {@code
 * detail} do exemplo dela (API-03). O {@code type} e o {@code title} reais vêm de {@code
 * ProblemTypes}; isto é só a redação da documentação.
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
  OUTCOME_UNKNOWN(
      500, "Resultado desconhecido; a alteração pode ter sido gravada. Confira antes de repetir"),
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
   * A redação de uma resposta com estes códigos. Só a contratação tem um 503 depois do qual algo
   * pode ter mudado: o resultado perdido de uma cobrança, e a compra que não pôde ser decidida
   * depois de se consultar a cobrança aberta. Prometer o contrário convidaria a uma segunda
   * cobrança.
   */
  String titleFor(Set<String> codes) {
    return codes.contains("payment.result_not_stored")
        ? "Indisponível; nada foi alterado, exceto em `payment.result_not_stored`, em que a"
            + " cobrança pode existir, e em `payment.purchase_not_decided`, em que a cobrança"
            + " aberta foi consultada e pode ter mudado. Repita com a mesma `Idempotency-Key`"
        : title;
  }

  /** O detalhe do exemplo: na API real, uma frase fixa por código, descrita aqui. */
  String exampleDetail() {
    return "Frase fixa por código; o significado de cada código está no catálogo de erros.";
  }
}
