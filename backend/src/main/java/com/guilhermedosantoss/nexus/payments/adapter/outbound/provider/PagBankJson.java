package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import java.util.Optional;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Como se lê o que o PagBank responde: sem adivinhar. O que falta ou não tem a forma esperada fica
 * vazio, e um campo repetido torna a resposta ilegível, porque não haveria como saber qual vale.
 */
final class PagBankJson {

  static final JsonMapper MAPPER =
      JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  private PagBankJson() {}

  /** A resposta inteira; vazia quando não é um JSON. */
  static Optional<JsonNode> parse(byte[] body) {
    try {
      return Optional.ofNullable(MAPPER.readTree(body));
    } catch (JacksonException notJson) {
      return Optional.empty();
    }
  }

  static Optional<String> text(JsonNode field) {
    return field.isString() ? Optional.of(field.stringValue()) : Optional.empty();
  }

  /** O valor, se quem o recebe o aceita. */
  static <T> Optional<T> accepted(String text, Function<String, T> constructor) {
    try {
      return Optional.of(constructor.apply(text));
    } catch (IllegalArgumentException refused) {
      return Optional.empty();
    }
  }
}
