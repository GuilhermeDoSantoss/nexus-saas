package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uma resposta de erro interpretada e conferida com o contrato público de erros (RFC 9457 mais as
 * extensões {@code code}, {@code correlationId} e {@code details}).
 *
 * <p>Todo teste que recebe um erro passa por {@link #of(HttpResponse)}, então o contrato é
 * conferido em cada erro que as suítes produzem, e não só num teste dedicado. As conferências são
 * estruturais de propósito: falhariam se um membro novo vazasse para o corpo (uma stack trace, a
 * classe de uma exceção, um horário), que é como informação interna costuma escapar.
 */
public final class ProblemDocument {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Os únicos membros que o corpo de um erro pode ter. */
  private static final Set<String> ALLOWED_MEMBERS =
      Set.of("type", "title", "status", "detail", "instance", "code", "correlationId", "details");

  /** Membros presentes em todo erro, seja qual for a origem. */
  private static final Set<String> REQUIRED_MEMBERS =
      Set.of("type", "title", "status", "detail", "instance", "code", "correlationId");

  /**
   * Trechos que só aparecem quando algo interno vaza: quadros de stack e nomes de classes Java,
   * SQL, URLs JDBC e os nomes das roles do banco.
   */
  private static final List<String> INTERNAL_FRAGMENTS =
      List.of(
          "Exception",
          "\tat ",
          "java.",
          "jakarta.",
          "org.springframework",
          "com.guilhermedosantoss",
          "jdbc:",
          "select ",
          "SELECT ",
          "nexus_app",
          "nexus_migrator");

  private final JsonNode body;
  private final String rawBody;

  private ProblemDocument(JsonNode body, String rawBody) {
    this.body = body;
    this.rawBody = rawBody;
  }

  /**
   * Interpreta a resposta e confere o contrato inteiro.
   *
   * @throws AssertionError se a resposta não é um documento de problema válido
   */
  public static ProblemDocument of(HttpResponse<String> response) {
    assertThat(response.headers().firstValue("Content-Type"))
        .as("content type of an error response")
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));

    JsonNode body = JSON.readTree(response.body());
    Set<String> members = new TreeSet<>(body.propertyNames());
    assertThat(members).as("members of the problem document").containsAll(REQUIRED_MEMBERS);
    assertThat(ALLOWED_MEMBERS).as("no member outside the contract").containsAll(members);

    ProblemDocument problem = new ProblemDocument(body, response.body());
    assertThat(problem.status()).as("status member").isEqualTo(response.statusCode());
    assertThat(problem.type()).matches("/problems/[a-z]+(-[a-z]+)*|about:blank");
    assertThat(problem.title()).isNotBlank();
    assertThat(problem.detail()).isNotBlank();
    assertThat(problem.instance()).startsWith("/").doesNotContain("?");
    assertThat(problem.code()).matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");
    assertThat(response.headers().firstValue("X-Correlation-Id"))
        .as("correlation id is the same in the header and in the body")
        .hasValue(problem.correlationId());
    assertThat(response.body())
        .as("no internal information in the body")
        .doesNotContain(INTERNAL_FRAGMENTS);
    return problem;
  }

  public String type() {
    return body.get("type").stringValue();
  }

  public String title() {
    return body.get("title").stringValue();
  }

  public int status() {
    return body.get("status").intValue();
  }

  public String detail() {
    return body.get("detail").stringValue();
  }

  public String instance() {
    return body.get("instance").stringValue();
  }

  public String code() {
    return body.get("code").stringValue();
  }

  public String correlationId() {
    return body.get("correlationId").stringValue();
  }

  /** Os itens da extensão {@code details}; vazio quando o membro não está presente. */
  public List<Map<String, String>> details() {
    List<Map<String, String>> entries = new ArrayList<>();
    JsonNode details = body.get("details");
    if (details != null) {
      for (JsonNode entry : details) {
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        entry.propertyNames().forEach(name -> fields.put(name, entry.get(name).stringValue()));
        entries.add(fields);
      }
    }
    return entries;
  }

  /** O JSON cru, para conferências sobre o que nunca pode aparecer nele. */
  public String rawBody() {
    return rawBody;
  }
}
