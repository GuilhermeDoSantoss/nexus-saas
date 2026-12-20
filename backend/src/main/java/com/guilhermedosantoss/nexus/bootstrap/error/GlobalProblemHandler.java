package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The only exception handler of the application: every failure, whatever its origin, leaves as an
 * RFC 9457 problem built by {@link ProblemDetailFactory}.
 *
 * <p>Failures are grouped by origin, and each group is translated differently:
 *
 * <ul>
 *   <li><strong>HTTP transport and validation</strong>: exceptions of Spring MVC, funnelled by the
 *       base class into {@link #handleExceptionInternal}. Headers computed by the framework (such
 *       as {@code Allow}) are preserved; its messages are replaced by the fixed texts of {@link
 *       PlatformError}.
 *   <li><strong>Authentication and authorization</strong>: exceptions of Spring Security. They
 *       reach this class both from controllers and from the security filter chain, which delegates
 *       here so that a request rejected before any controller gets the same body.
 *   <li><strong>Domain and application</strong>: {@link NexusException}. The module chose the code,
 *       the category and a publishable detail; this class only maps the category to a status.
 *   <li><strong>Infrastructure</strong>: a dependency that is temporarily unreachable is reported
 *       as 503 so that clients retry; everything else is a defect and is reported as 500.
 * </ul>
 *
 * <p>Security limit that must hold after any change: the message of an exception this class does
 * not own is never copied into a response. Only {@link NexusException#detail()} is published,
 * because its contract says it is safe.
 *
 * <p>Declaring this bean replaces the handler Spring Boot would register for {@code
 * spring.mvc.problemdetails.enabled}; that property is therefore not set.
 */
@RestControllerAdvice
class GlobalProblemHandler extends ResponseEntityExceptionHandler {

  private final ProblemDetailFactory problems;
  private final ProblemLogger problemLogger;

  GlobalProblemHandler(ProblemDetailFactory problems, ProblemLogger problemLogger) {
    this.problems = problems;
    this.problemLogger = problemLogger;
  }

  /**
   * Single funnel of the base class for HTTP transport and validation failures. The body proposed
   * by the framework is discarded and rebuilt from the catalogue, so its wording never becomes part
   * of the contract by accident.
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception exception,
      Object frameworkBody,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest webRequest) {
    HttpServletRequest request = ((ServletWebRequest) webRequest).getRequest();
    ProblemDetail problem =
        switch (exception) {
          case MethodArgumentNotValidException invalid ->
              problems.create(PlatformError.VALIDATION_FAILED, violationsOf(invalid), request);
          case HandlerMethodValidationException invalid ->
              problems.create(PlatformError.VALIDATION_FAILED, violationsOf(invalid), request);
          case HttpMessageNotReadableException unreadable ->
              problems.create(PlatformError.MALFORMED_BODY, request);
          case MethodArgumentTypeMismatchException mismatch ->
              problems.create(
                  PlatformError.INVALID_PARAMETER,
                  List.of(
                      new ProblemViolation(
                          mismatch.getName(), "typeMismatch", "has an invalid format")),
                  request);
          case MissingServletRequestParameterException missing ->
              problems.create(
                  PlatformError.INVALID_PARAMETER,
                  List.of(
                      new ProblemViolation(missing.getParameterName(), "required", "is required")),
                  request);
          case MissingRequestHeaderException missing ->
              problems.create(
                  PlatformError.INVALID_PARAMETER,
                  List.of(new ProblemViolation(missing.getHeaderName(), "required", "is required")),
                  request);
          case ServletRequestBindingException binding ->
              problems.create(PlatformError.INVALID_PARAMETER, request);
          case MissingServletRequestPartException missingPart ->
              problems.create(PlatformError.INVALID_PARAMETER, request);
          default -> problems.forStatus(status, request);
        };
    problemLogger.record(problem, request, exception);
    return super.handleExceptionInternal(
        exception, problem, headers, HttpStatusCode.valueOf(problem.getStatus()), webRequest);
  }

  /** Domain and application failures: the module already decided what the caller may know. */
  @ExceptionHandler(NexusException.class)
  ResponseEntity<ProblemDetail> handleBusinessFailure(
      NexusException failure, HttpServletRequest request) {
    ProblemType type = ProblemType.of(failure.category());
    ProblemDetail problem = problems.create(type, failure.code(), failure.detail(), request);
    return respond(problem, request, failure);
  }

  /**
   * Authentication failures. The reason a credential was refused (expired, wrong issuer, wrong
   * audience, bad signature) is never detailed in the body: all of them are {@code
   * auth.invalid_token}.
   *
   * <p>{@link AuthenticationServiceException} is different in nature: the credential could not be
   * checked at all, typically because the identity provider's keys could not be fetched. Reporting
   * it as 401 would tell a client with a valid token that the token is bad, so it is a 503.
   */
  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<ProblemDetail> handleAuthenticationFailure(
      AuthenticationException failure, HttpServletRequest request) {
    PlatformError error =
        switch (failure) {
          case AuthenticationServiceException unavailable -> PlatformError.DEPENDENCY_UNAVAILABLE;
          case InsufficientAuthenticationException anonymous ->
              PlatformError.AUTHENTICATION_REQUIRED;
          case AuthenticationCredentialsNotFoundException anonymous ->
              PlatformError.AUTHENTICATION_REQUIRED;
          default -> PlatformError.INVALID_TOKEN;
        };
    return respond(problems.create(error, request), request, failure);
  }

  /**
   * Authorization refused at the HTTP edge or by Spring Security inside a controller. Must stay
   * explicit: without it the catch-all handler below would turn a denied operation into a 500.
   */
  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> handleAccessDenied(
      AccessDeniedException failure, HttpServletRequest request) {
    return respond(problems.create(PlatformError.ACCESS_DENIED, request), request, failure);
  }

  /**
   * A dependency is unreachable or overloaded right now: the database refused or timed out a
   * connection, a transaction could not be opened, or a transient condition (lock not acquired,
   * statement timeout) interrupted the work. The caller is told to retry; the cause, which may
   * contain SQL and host names, goes to the log only.
   *
   * <p>Other data access exceptions are not listed on purpose. A constraint violation or a grammar
   * error that reaches this point is a defect in the code and must be visible as a 500.
   */
  @ExceptionHandler({
    DataAccessResourceFailureException.class,
    CannotCreateTransactionException.class,
    TransientDataAccessException.class
  })
  ResponseEntity<ProblemDetail> handleDependencyUnavailable(
      Exception failure, HttpServletRequest request) {
    return respond(
        problems.create(PlatformError.DEPENDENCY_UNAVAILABLE, request), request, failure);
  }

  /**
   * Anything not recognised above is a defect. The caller receives a fixed text and the correlation
   * id; the exception goes to the log with its stack trace.
   */
  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception failure, HttpServletRequest request) {
    return respond(problems.create(PlatformError.INTERNAL_ERROR, request), request, failure);
  }

  private ResponseEntity<ProblemDetail> respond(
      ProblemDetail problem, HttpServletRequest request, Exception cause) {
    problemLogger.record(problem, request, cause);
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  /** Field and object errors of a validated request body. */
  private static List<ProblemViolation> violationsOf(MethodArgumentNotValidException invalid) {
    List<ProblemViolation> violations = new ArrayList<>();
    for (ObjectError error : invalid.getBindingResult().getAllErrors()) {
      violations.add(violationOf(error, null));
    }
    return violations;
  }

  /**
   * Errors of validated method parameters. A parameter is either a container of fields (its errors
   * name the field) or a single value (its errors are attributed to the parameter itself).
   */
  private static List<ProblemViolation> violationsOf(HandlerMethodValidationException invalid) {
    List<ProblemViolation> violations = new ArrayList<>();
    for (ParameterValidationResult result : invalid.getParameterValidationResults()) {
      if (result instanceof ParameterErrors fieldErrors) {
        fieldErrors.getAllErrors().forEach(error -> violations.add(violationOf(error, null)));
      } else {
        String parameter = result.getMethodParameter().getParameterName();
        for (MessageSourceResolvable error : result.getResolvableErrors()) {
          violations.add(violationOf(error, parameter));
        }
      }
    }
    return violations;
  }

  /**
   * Converts one validation error. Only the rule name and its message are used; {@code
   * FieldError.getRejectedValue()} is never read.
   */
  private static ProblemViolation violationOf(MessageSourceResolvable error, String parameter) {
    String field = error instanceof FieldError fieldError ? fieldError.getField() : parameter;
    String[] codes = error.getCodes();
    // Spring orders codes from most to least specific; the last one is the bare rule name.
    String rule = codes == null || codes.length == 0 ? "invalid" : codes[codes.length - 1];
    String message = error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage();
    return new ProblemViolation(field, rule, message);
  }
}
