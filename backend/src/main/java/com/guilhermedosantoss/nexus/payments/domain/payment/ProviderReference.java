package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * O identificador que o provedor deu a uma cobrança: o único com que se pode perguntar sobre ela,
 * já que o provedor não tem consulta pela nossa referência (ADR-007, seção 3).
 *
 * <p>É opaco: qual dos identificadores de um provedor ele é, e como se parece, é o adaptador que
 * decide. O alfabeto e o tamanho são conferidos porque o valor vem de fora e vai parar no caminho
 * de uma requisição, num log e num comando de runbook, onde uma barra, uma quebra de linha ou um
 * espaço mudaria o sentido do que está em volta.
 *
 * @param value de 1 a 64 letras, dígitos, hífens ou sublinhados
 */
public record ProviderReference(String value) {

  private static final Pattern SHAPE = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  public ProviderReference {
    Objects.requireNonNull(value, "value");
    if (!SHAPE.matcher(value).matches()) {
      // O valor não é repetido: é um dado de fora que não passou na conferência.
      throw new IllegalArgumentException("Not the identifier of a charge at the provider");
    }
  }
}
