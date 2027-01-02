package com.guilhermedosantoss.nexus.bootstrap.openapi;

import com.guilhermedosantoss.nexus.bootstrap.error.ProblemTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Corpos sintéticos de problema para os exemplos do contrato (API-03): o {@code type} e o {@code
 * title} reais do status do código, o próprio código, e valores de preenchimento que são
 * evidentemente sintéticos. {@code detail} é descrito, e não citado: a API escreve uma frase fixa
 * por código, listada no catálogo de erros.
 */
final class ProblemExamples {

  private static final String CORRELATION_ID = "5f0c2b7e-9a41-4d3e-8c6b-2e1f0a9d7c35";

  private ProblemExamples() {}

  static Map<String, Object> of(ProblemStatus kind, int status, String code, String instance) {
    ProblemTypes.Description description = ProblemTypes.of(status, code);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", description.type());
    body.put("title", description.title());
    body.put("status", status);
    body.put("detail", kind.exampleDetail());
    body.put("instance", instance);
    body.put("code", code);
    body.put("correlationId", CORRELATION_ID);
    if ("request.validation_failed".equals(code)) {
      // Um exemplo genérico da forma: o campo mostrado representa qualquer campo da requisição.
      Map<String, Object> detail = new LinkedHashMap<>();
      detail.put("field", "name");
      detail.put("code", "Size");
      detail.put("message", "size must be between 1 and 150");
      body.put("details", List.of(detail));
    }
    return body;
  }
}
