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
 * An error response parsed and checked against the public error contract (RFC 9457 plus the
 * extensions {@code code}, {@code correlationId} and {@code details}).
 *
 * <p>Every test that receives an error goes through {@link #of(HttpResponse)}, so the contract is
 * asserted on each error the suites produce and not only in a dedicated test. The checks are
 * deliberately structural: they would fail if a new member leaked into the body (a stack trace, an
 * exception class, a timestamp), which is how internal information usually escapes.
 */
public final class ProblemDocument {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** The only members an error body may contain. */
  private static final Set<String> ALLOWED_MEMBERS =
      Set.of("type", "title", "status", "detail", "instance", "code", "correlationId", "details");

  /** Members present on every error, whatever its origin. */
  private static final Set<String> REQUIRED_MEMBERS =
      Set.of("type", "title", "status", "detail", "instance", "code", "correlationId");

  /**
   * Fragments that only appear when internals leak: Java stack frames and class names, SQL, JDBC
   * URLs and the names of the database roles.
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
   * Parses the response and asserts the whole contract.
   *
   * @throws AssertionError if the response is not a valid problem document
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

  /** Entries of the {@code details} extension; empty when the member is absent. */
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

  /** Raw JSON, for assertions about what must never appear in it. */
  public String rawBody() {
    return rawBody;
  }
}
