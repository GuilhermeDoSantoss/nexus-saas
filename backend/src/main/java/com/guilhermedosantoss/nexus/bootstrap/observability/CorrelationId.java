package com.guilhermedosantoss.nexus.bootstrap.observability;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Regras do identificador de correlação: por onde ele viaja, quais valores de entrada são aceitos e
 * como um novo é gerado.
 *
 * <p>O cabeçalho de entrada é escrito por quem chama, então é entrada não confiável que termina em
 * linhas de log e em corpos de resposta. Só é aceito quando é curto e feito de caracteres que não
 * conseguem quebrar uma linha de log, um texto JSON ou um cabeçalho HTTP. Qualquer outro valor é
 * trocado, em silêncio, por um identificador gerado; a requisição em si nunca é recusada por causa
 * dele.
 *
 * <p>Um identificador enviado por quem chama é uma chave de busca, não uma identidade: não há
 * garantia de que seja único, e ele não prova nada sobre quem enviou a requisição.
 */
public final class CorrelationId {

  /** Cabeçalho de requisição e de resposta que leva o identificador. */
  public static final String HEADER = "X-Correlation-Id";

  /**
   * Chave com que o identificador fica disponível no contexto de log enquanto a requisição dura.
   */
  public static final String MDC_KEY = "correlationId";

  /**
   * Atributo da requisição que guarda o identificador por toda a vida dela, inclusive no dispatch
   * de ERROR do contêiner, que roda depois de o contexto de log ter sido limpo.
   */
  static final String REQUEST_ATTRIBUTE = CorrelationId.class.getName() + ".value";

  /**
   * De 8 a 64 caracteres de um alfabeto conservador, começando por letra ou dígito. Aceita UUIDs,
   * ULIDs e os formatos comuns de gateways, e exclui espaços, aspas, caracteres de controle e
   * separadores: é o que torna o valor seguro para registrar e devolver.
   */
  private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{7,63}");

  private CorrelationId() {}

  /**
   * Devolve o valor de entrada quando ele é aceitável, ou um identificador recém-gerado.
   *
   * @param inbound valor do cabeçalho de entrada, possivelmente {@code null} ou hostil
   */
  static String acceptOrGenerate(String inbound) {
    if (inbound != null && ACCEPTED.matcher(inbound).matches()) {
      return inbound;
    }
    return UUID.randomUUID().toString();
  }

  /**
   * O identificador que {@link CorrelationIdFilter} ligou à requisição. Só fica vazio quando o
   * filtro não rodou, o que não acontece nas requisições que a aplicação atende.
   */
  public static Optional<String> of(HttpServletRequest request) {
    return Optional.ofNullable((String) request.getAttribute(REQUEST_ATTRIBUTE));
  }
}
