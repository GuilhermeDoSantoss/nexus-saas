package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import java.net.URI;
import org.springframework.http.HttpStatus;

/**
 * Catálogo fechado dos tipos de problema da API HTTP ({@code type}, {@code title} e {@code status}
 * da RFC 9457).
 *
 * <p>O tipo diz que classe de problema aconteceu; a extensão {@code code} diz exatamente qual
 * situação. Espera-se que o cliente decida pelo {@code code} e use o tipo e o título para
 * tratamento genérico e exibição.
 *
 * <p>O {@code type} é uma referência relativa ({@code /problems/<slug>}). O projeto não tem um
 * endereço público de documentação, e uma URL absoluta inventada apontaria para lugar nenhum ou
 * amarraria o contrato a uma hospedagem. A referência relativa é válida pela RFC 9457, seção 3.1.1,
 * é idêntica em todo ambiente e passa a ser resolvível, sem mudar o identificador, quando a
 * aplicação servir o catálogo naquele caminho.
 *
 * <p>Slugs, títulos e status são contrato público e estão espelhados em {@code
 * docs/api/ERROR_CATALOG.md}; um teste reprova quando os dois divergem.
 */
enum ProblemType {
  BAD_REQUEST("bad-request", "Bad request", HttpStatus.BAD_REQUEST),
  VALIDATION_FAILED("validation-failed", "Validation failed", HttpStatus.BAD_REQUEST),
  UNAUTHENTICATED("unauthenticated", "Authentication required", HttpStatus.UNAUTHORIZED),
  ACCESS_DENIED("access-denied", "Access denied", HttpStatus.FORBIDDEN),
  NOT_FOUND("not-found", "Resource not found", HttpStatus.NOT_FOUND),
  METHOD_NOT_ALLOWED("method-not-allowed", "Method not allowed", HttpStatus.METHOD_NOT_ALLOWED),
  NOT_ACCEPTABLE("not-acceptable", "Not acceptable", HttpStatus.NOT_ACCEPTABLE),
  CONFLICT("conflict", "Conflict", HttpStatus.CONFLICT),
  PRECONDITION_FAILED("precondition-failed", "Precondition failed", HttpStatus.PRECONDITION_FAILED),
  PRECONDITION_REQUIRED(
      "precondition-required", "Precondition required", HttpStatus.PRECONDITION_REQUIRED),
  CONTENT_TOO_LARGE("content-too-large", "Content too large", HttpStatus.CONTENT_TOO_LARGE),
  UNSUPPORTED_MEDIA_TYPE(
      "unsupported-media-type", "Unsupported media type", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
  RULE_VIOLATION(
      "business-rule-violation", "Business rule violation", HttpStatus.UNPROCESSABLE_CONTENT),
  TOO_MANY_REQUESTS("too-many-requests", "Too many requests", HttpStatus.TOO_MANY_REQUESTS),
  INTERNAL_ERROR("internal-error", "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR),
  OUTCOME_UNKNOWN("outcome-unknown", "Outcome unknown", HttpStatus.INTERNAL_SERVER_ERROR),
  SERVICE_UNAVAILABLE("service-unavailable", "Service unavailable", HttpStatus.SERVICE_UNAVAILABLE);

  private static final String TYPE_PREFIX = "/problems/";

  private final URI uri;
  private final String title;
  private final HttpStatus status;

  ProblemType(String slug, String title, HttpStatus status) {
    this.uri = URI.create(TYPE_PREFIX + slug);
    this.title = title;
    this.status = status;
  }

  /**
   * Tipo de problema de uma falha de negócio. O {@code switch} é exaustivo de propósito: uma {@link
   * ErrorCategory} nova não compila enquanto o significado HTTP dela não for decidido aqui.
   */
  static ProblemType of(ErrorCategory category) {
    return switch (category) {
      case INVALID_INPUT -> BAD_REQUEST;
      case ACCESS_DENIED -> ACCESS_DENIED;
      case NOT_FOUND -> NOT_FOUND;
      case CONFLICT -> CONFLICT;
      case PRECONDITION_FAILED -> PRECONDITION_FAILED;
      case PRECONDITION_REQUIRED -> PRECONDITION_REQUIRED;
      case RULE_VIOLATION -> RULE_VIOLATION;
      case DEPENDENCY_UNAVAILABLE -> SERVICE_UNAVAILABLE;
    };
  }

  URI uri() {
    return uri;
  }

  String title() {
    return title;
  }

  HttpStatus status() {
    return status;
  }
}
