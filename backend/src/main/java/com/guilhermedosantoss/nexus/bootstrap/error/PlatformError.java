package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import org.springframework.http.HttpStatusCode;

/**
 * Falhas percebidas pela própria plataforma, antes ou fora de qualquer caso de uso: transporte
 * HTTP, validação da requisição, autenticação, autorização na borda HTTP e infraestrutura.
 *
 * <p>Cada constante fixa o código e o texto que o cliente recebe. Os textos são escritos aqui, e
 * não tirados das exceções do framework, por dois motivos: as mensagens do framework mudam entre
 * versões, o que mudaria o contrato em silêncio, e algumas repetem conteúdo da requisição ou nomes
 * internos de classes.
 *
 * <p>As falhas de negócio não estão aqui: cada módulo declara os próprios códigos estendendo {@code
 * NexusException}.
 */
enum PlatformError {
  MALFORMED_BODY(
      ProblemType.BAD_REQUEST,
      "request.malformed_body",
      "The request body is missing or cannot be read as the expected JSON document."),
  INVALID_PARAMETER(
      ProblemType.BAD_REQUEST,
      "request.invalid_parameter",
      "A required parameter is missing or has an invalid format."),
  REQUEST_REJECTED(
      ProblemType.BAD_REQUEST,
      "request.rejected",
      "The request was rejected before it reached the application."),
  VALIDATION_FAILED(
      ProblemType.VALIDATION_FAILED,
      "request.validation_failed",
      "One or more fields are invalid. See 'details'."),
  AUTHENTICATION_REQUIRED(
      ProblemType.UNAUTHENTICATED,
      "auth.authentication_required",
      "Authentication is required to access this resource."),
  INVALID_TOKEN(
      ProblemType.UNAUTHENTICATED,
      "auth.invalid_token",
      "The access token is malformed, expired or not valid for this API."),
  LOGIN_FAILED(
      ProblemType.UNAUTHENTICATED,
      "auth.login_failed",
      "The sign-in could not be completed. Start it again."),
  SESSION_EXPIRED(
      ProblemType.UNAUTHENTICATED,
      "auth.session_expired",
      "The browser session has expired. Sign in again."),
  ACCESS_DENIED(
      ProblemType.ACCESS_DENIED,
      "auth.access_denied",
      "The authenticated caller is not allowed to perform this operation."),
  CSRF_REJECTED(
      ProblemType.ACCESS_DENIED,
      "auth.csrf_rejected",
      "The request did not carry a valid CSRF token. Read the session again and retry."),
  ROUTE_NOT_FOUND(
      ProblemType.NOT_FOUND, "request.route_not_found", "No resource is available at this path."),
  METHOD_NOT_ALLOWED(
      ProblemType.METHOD_NOT_ALLOWED,
      "request.method_not_allowed",
      "The HTTP method is not supported for this path."),
  NOT_ACCEPTABLE(
      ProblemType.NOT_ACCEPTABLE,
      "request.not_acceptable",
      "None of the media types in the Accept header can be produced."),
  UNSUPPORTED_MEDIA_TYPE(
      ProblemType.UNSUPPORTED_MEDIA_TYPE,
      "request.unsupported_media_type",
      "The Content-Type of the request is not supported."),
  BODY_TOO_LARGE(
      ProblemType.CONTENT_TOO_LARGE,
      "request.body_too_large",
      "The request body is larger than this API accepts."),
  RATE_LIMITED(
      ProblemType.TOO_MANY_REQUESTS,
      "request.rate_limited",
      "Too many requests. Retry after the number of seconds in the Retry-After header."),
  INTERNAL_ERROR(
      ProblemType.INTERNAL_ERROR,
      "platform.internal_error",
      "An unexpected error occurred. Quote the correlation id when contacting support."),
  OUTCOME_UNKNOWN(
      ProblemType.OUTCOME_UNKNOWN,
      "platform.outcome_unknown",
      "The server could not confirm whether the change was saved. Check the current state before"
          + " repeating the request."),
  DEPENDENCY_UNAVAILABLE(
      ProblemType.SERVICE_UNAVAILABLE,
      "platform.dependency_unavailable",
      "A required dependency is temporarily unavailable. Retry later.");

  private final ProblemType type;
  private final ErrorCode code;
  private final String detail;

  PlatformError(ProblemType type, String code, String detail) {
    this.type = type;
    this.code = ErrorCode.of(code);
    this.detail = detail;
  }

  /**
   * Erro da plataforma que representa um status sem mais nada, usado quando o framework ou o
   * container recusou a requisição e só informou o status.
   *
   * <p>Todo erro do servidor vira {@link #INTERNAL_ERROR}, menos o 503, que diz ao cliente que vale
   * a pena repetir. Um erro do cliente sem entrada própria é relatado como {@link
   * #REQUEST_REJECTED}; quem chama este método mantém o status original nesse caso.
   */
  static PlatformError ofStatus(HttpStatusCode status) {
    return switch (status.value()) {
      case 401 -> AUTHENTICATION_REQUIRED;
      case 403 -> ACCESS_DENIED;
      case 404 -> ROUTE_NOT_FOUND;
      case 405 -> METHOD_NOT_ALLOWED;
      case 406 -> NOT_ACCEPTABLE;
      case 413 -> BODY_TOO_LARGE;
      case 415 -> UNSUPPORTED_MEDIA_TYPE;
      case 503 -> DEPENDENCY_UNAVAILABLE;
      default -> status.is5xxServerError() ? INTERNAL_ERROR : REQUEST_REJECTED;
    };
  }

  ProblemType type() {
    return type;
  }

  ErrorCode code() {
    return code;
  }

  String detail() {
    return detail;
  }
}
