package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import java.net.URI;
import org.springframework.http.HttpStatus;

/**
 * Closed catalogue of problem types of the HTTP API (RFC 9457 {@code type}, {@code title} and
 * {@code status}).
 *
 * <p>A problem type says which class of problem occurred; the {@code code} extension says exactly
 * which situation. Clients are expected to branch on {@code code} and to use the type and title for
 * generic handling and display.
 *
 * <p>The {@code type} is a relative URI reference ({@code /problems/<slug>}). The project owns no
 * public documentation host, and an invented absolute URL would either dangle or tie the contract
 * to a hosting choice. A relative reference is valid per RFC 9457 section 3.1.1, is identical in
 * every environment and becomes dereferenceable without changing the identifier once the
 * application serves the catalogue at that path.
 *
 * <p>Slugs, titles and statuses are public contract and are mirrored in {@code
 * docs/api/ERROR_CATALOG.md}; a test fails when the two diverge.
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
   * Problem type of a business failure. The switch is exhaustive on purpose: a new {@link
   * ErrorCategory} does not compile until its HTTP meaning is decided here.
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
