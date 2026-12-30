package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lê uma mensagem do PagBank ({@code PAY-05}): dois identificadores, e nada mais do que vem nela.
 *
 * <p>A mensagem é o pedido inteiro, com nome, documento, e-mail e endereço de quem pagou. Nada
 * disso tem uso aqui, então nada disso é tirado do corpo, que é descartado quando a requisição
 * termina ({@code GOV-19}). O estado e o valor também não são lidos: não são evidência (ADR-007,
 * seção 6), e um valor que ninguém lê não pode ser acreditado por engano.
 *
 * <p><b>A cobrança de um pagamento é o pedido.</b> A mensagem traz o pedido no topo e, dentro dele,
 * cada tentativa de pagá-lo. O pedido existe desde a criação, antes de alguém pagar, e é sobre ele
 * que o provedor é consultado. Por isso é também o que o adaptador do PagBank precisa gravar como
 * referência do pagamento ({@code PAY-07}). Uma mensagem sobre qualquer outra coisa não é
 * reconhecida: não haveria como perguntar, e ela esperaria uma resposta que nunca vem.
 */
final class PagBankMessage {

  /**
   * Como começa uma mensagem sobre algo depois da venda (saldo liberado, cancelamento,
   * contestação): um formulário no formato da API anterior do provedor, com um código opaco.
   */
  private static final List<String> POST_TRANSACTIONAL =
      List.of("notificationCode=", "notificationType=");

  /** Como começa o identificador de um pedido, em todo exemplo que o provedor publica. */
  private static final String ORDER = "ORDE_";

  /**
   * Estrito onde seria possível escolher pelo remetente: um campo repetido não tem significado, e o
   * que vem depois da mensagem não faz parte dela. A segunda regra é também o padrão da biblioteca,
   * e está escrita aqui porque a prova por resumo depende dela: quem tem um resumo desse tipo
   * consegue estendê-lo, mas só com algo a mais no fim.
   */
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  private PagBankMessage() {}

  /**
   * Se é uma das mensagens sobre algo depois da venda. O provedor avisa que elas vêm ao mesmo
   * endereço, em outro formato, e não documenta como provar quem as enviou.
   */
  static boolean isPostTransactional(byte[] body) {
    return POST_TRANSACTIONAL.stream()
        .map(start -> start.getBytes(StandardCharsets.US_ASCII))
        .anyMatch(start -> startsWith(body, start));
  }

  private static boolean startsWith(byte[] body, byte[] start) {
    return body.length >= start.length
        && Arrays.equals(body, 0, start.length, start, 0, start.length);
  }

  /**
   * A cobrança de que trata a mensagem; vazio quando não há nenhuma que se possa consultar.
   *
   * <p>O nosso identificador é opcional: uma mensagem que traga outro, ou nenhum, ainda pode citar
   * uma cobrança que algum pagamento tem.
   */
  static Optional<PaymentNotification> read(byte[] body) {
    JsonNode message;
    try {
      message = JSON.readTree(body);
    } catch (JacksonException notJson) {
      return Optional.empty();
    }
    return text(message, "id")
        .flatMap(PagBankMessage::charge)
        .map(charge ->
            new PaymentNotification(
                charge, text(message, "reference_id").flatMap(PaymentId::parse)));
  }

  private static Optional<String> text(JsonNode message, String field) {
    return Optional.ofNullable(message.get(field))
        .filter(JsonNode::isString)
        .map(JsonNode::stringValue);
  }

  private static Optional<ProviderReference> charge(String identifier) {
    if (!identifier.startsWith(ORDER)) {
      return Optional.empty();
    }
    try {
      return Optional.of(new ProviderReference(identifier));
    } catch (IllegalArgumentException notAnIdentifier) {
      return Optional.empty();
    }
  }
}
