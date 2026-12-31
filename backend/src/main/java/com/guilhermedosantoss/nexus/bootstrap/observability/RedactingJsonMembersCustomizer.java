package com.guilhermedosantoss.nexus.bootstrap.observability;

import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * Aplica {@link SensitiveDataRedactor} a todo texto de toda entrada de log estruturada, em JSON
 * (OBS-01): a mensagem, a mensagem e a pilha da exceção, e qualquer par de nome e valor que quem
 * registra acrescente. O nome do campo conta: ele pode dizer que o valor é um segredo.
 *
 * <p>É registrado por {@code logging.structured.json.customizer}, e não como um bean: o log começa
 * antes do contexto da aplicação, e as primeiras entradas também precisam do mascaramento. São as
 * falhas de subida, as mais prováveis de citar uma conexão. Os logs estruturados são também a única
 * fonte dos logs do profile de observabilidade (o coletor lê a saída padrão do contêiner), então o
 * que é mascarado aqui sai mascarado em todo lugar depois.
 */
public final class RedactingJsonMembersCustomizer
    implements StructuredLoggingJsonMembersCustomizer<Object> {

  @Override
  public void customize(JsonWriter.Members<Object> members) {
    JsonWriter.ValueProcessor<String> redaction =
        (path, text) -> SensitiveDataRedactor.redact(path.name(), text);
    members.applyingValueProcessor(redaction.whenInstanceOf(String.class));
  }
}
