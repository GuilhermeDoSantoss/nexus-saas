package com.guilhermedosantoss.nexus.bootstrap.error;

import java.util.Arrays;
import java.util.Map;

/**
 * O {@code type} e o {@code title} de um problema com um status e um código dados, como a {@link
 * ProblemDetailFactory} os escreve. É a visão, para os testes, do {@link ProblemType}, que é
 * privado do pacote: os exemplos do contrato OpenAPI (API-03) mostram exatamente o que a API
 * responde, pela mesma tabela, e não por uma cópia que poderia divergir.
 */
public final class ProblemTypes {

  /** Os códigos cujo tipo não é o geral do status deles. */
  private static final Map<String, ProblemType> OWN_TYPES =
      Map.of(
          PlatformError.VALIDATION_FAILED.code().value(), ProblemType.VALIDATION_FAILED,
          PlatformError.OUTCOME_UNKNOWN.code().value(), ProblemType.OUTCOME_UNKNOWN);

  private ProblemTypes() {}

  /** A URI do tipo e o título de {@code code} respondido com {@code status}. */
  public static Description of(int status, String code) {
    if (OWN_TYPES.containsKey(code)) {
      return describe(OWN_TYPES.get(code));
    }
    return Arrays.stream(ProblemType.values())
        .filter(type -> !OWN_TYPES.containsValue(type))
        .filter(type -> type.status().value() == status)
        .findFirst()
        .map(ProblemTypes::describe)
        .orElseThrow(() -> new IllegalArgumentException("No problem type answers " + status));
  }

  private static Description describe(ProblemType type) {
    return new Description(type.uri().toString(), type.title());
  }

  /** Um tipo de problema como aparece no corpo. */
  public record Description(String type, String title) {}
}
