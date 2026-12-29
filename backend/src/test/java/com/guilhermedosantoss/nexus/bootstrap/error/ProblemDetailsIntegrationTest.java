package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationScope;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Proves the error contract over real HTTP, for failures of every origin: HTTP transport,
 * validation, authentication, authorization, application and domain, infrastructure, and errors
 * raised before any controller runs.
 *
 * <p>The application has no business endpoint yet, so the failures are provoked by a probe
 * controller and a probe filter that exist only in this test context. They are nested classes on
 * purpose: Spring Boot excludes classes nested in a test from component scanning, so they are
 * registered here through {@code @Import} and never leak into another suite. The integration API
 * denies every operation nobody declared ({@code IAM-03}), so {@link ProbeRoutes} declares the
 * probe paths, for every method, behind {@link #PROBE_SCOPE}: the requests reach the controller and
 * the error contract is what is tested, not the scope rules.
 *
 * <p>Every response is parsed by {@link ProblemDocument}, which asserts the structure of the
 * contract and the absence of internal information; each test then adds what is specific to it.
 */
@IntegrationTest
@Import({
  ProblemDetailsIntegrationTest.ProbeController.class,
  ProblemDetailsIntegrationTest.FailingFilter.class,
  ProblemDetailsIntegrationTest.ProbeRoutes.class
})
class ProblemDetailsIntegrationTest {

  private static final String PROBES = "/api/v1/problem-probes";

  /** Capability the probe tokens carry; any declared scope would do. */
  private static final String PROBE_SCOPE = IntegrationScope.TASKS_READ.value();

  /** Planted in exception messages to prove that no exception message reaches a response. */
  private static final String INTERNAL_MARKER = "INTERNAL-MARKER-7f3a91";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  private final ListAppender<ILoggingEvent> problemLog = new ListAppender<>();

  /**
   * What the servlet container logs by itself. It writes there only when a failure escaped the
   * application, with its own stack trace and outside the logging context of the request.
   */
  private final ListAppender<ILoggingEvent> containerLog = new ListAppender<>();

  ProblemDetailsIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void captureLogs() {
    problemLog.start();
    problemLogger().addAppender(problemLog);
    containerLog.start();
    containerLogger().addAppender(containerLog);
  }

  @AfterEach
  void releaseLogs() {
    problemLogger().detachAppender(problemLog);
    problemLog.stop();
    containerLogger().detachAppender(containerLog);
    containerLog.stop();
  }

  // ---------------------------------------------------------------- application and domain

  /**
   * One row per business category: the module chooses code and detail, the edge chooses the status
   * and the problem type. The detail is published as written because the exception's contract says
   * it is safe.
   */
  @ParameterizedTest
  @CsvSource({
    "INVALID_INPUT,          400, /problems/bad-request,             Bad request",
    "ACCESS_DENIED,          403, /problems/access-denied,           Access denied",
    "NOT_FOUND,              404, /problems/not-found,               Resource not found",
    "CONFLICT,               409, /problems/conflict,                Conflict",
    "PRECONDITION_FAILED,    412, /problems/precondition-failed,     Precondition failed",
    "RULE_VIOLATION,         422, /problems/business-rule-violation, Business rule violation",
    "DEPENDENCY_UNAVAILABLE, 503, /problems/service-unavailable,     Service unavailable"
  })
  void businessFailureIsTranslatedByCategory(
      ErrorCategory category, int status, String type, String title) {
    HttpResponse<String> response = authenticatedGet(PROBES + "/business/" + category);

    assertThat(response.statusCode()).isEqualTo(status);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo(type);
    assertThat(problem.title()).isEqualTo(title);
    assertThat(problem.code()).isEqualTo("probes." + category.name().toLowerCase(Locale.ROOT));
    assertThat(problem.detail()).isEqualTo("Probe failure of category " + category + ".");
    assertThat(problem.instance()).isEqualTo(PROBES + "/business/" + category);
  }

  // ---------------------------------------------------------------- unexpected and infrastructure

  /**
   * A defect must tell the caller nothing but how to report it. The planted message contains what a
   * real one could contain (SQL, a card number, a marker); none of it may appear in the response,
   * while the log entry keeps the exception and shares the correlation id with the response.
   */
  @Test
  void unexpectedFailureHidesItsCauseFromTheCallerAndKeepsItInTheLog() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/unexpected");

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.type()).isEqualTo("/problems/internal-error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "4111", "payments");

    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getFormattedMessage())
        .isEqualTo(
            "HTTP problem status=500 code=platform.internal_error method=GET route="
                + PROBES
                + "/unexpected");
    assertThat(entry.getThrowableProxy().getMessage()).contains(INTERNAL_MARKER);
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
  }

  /**
   * A statement cancelled by the runtime pool's ceiling (R-17), end to end: the real PostgreSQL
   * cancels it, the driver and Spring classify it as transient, and the caller is told to retry
   * without learning the statement or the reason.
   */
  @Test
  void aStatementCancelledByTheCeilingIsReportedAsRetryableWithoutItsDetails() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/statement-timeout");

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain("pg_sleep", "statement timeout", "canceling");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.ERROR);
  }

  /** An unreachable database is a retryable condition for the caller, and its details are not. */
  @Test
  void unreachableDependencyIsReportedAsRetryableWithoutItsDetails() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/database-unavailable");

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "db.internal", "5432");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.ERROR);
  }

  /**
   * A data access failure that is not a connectivity problem is a defect in the code. Reporting it
   * as 503 would invite clients to retry something that can never succeed.
   */
  @Test
  void dataAccessDefectIsNotDisguisedAsUnavailability() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/data-access-defect");

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "constraint", "tenant");
  }

  // ---------------------------------------------------------------- transport and validation

  @Test
  void unreadableBodyIsABadRequest() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "application/json"),
            "{\"name\": \"" + INTERNAL_MARKER);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.malformed_body");
    // The parser's message quotes the offending input; the response must not.
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  /**
   * A body that repeats a member is refused rather than read with the last value: a proxy or a
   * client library that keeps the first value would otherwise act on a different document than the
   * application (SEC-03).
   */
  @Test
  void aBodyThatRepeatsAMemberIsABadRequest() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "application/json"),
            "{\"name\": \"first\", \"name\": \"" + INTERNAL_MARKER + "\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.malformed_body");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  @Test
  void parameterOfTheWrongTypeNamesTheParameterButNotItsValue() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/typed?limit=" + INTERNAL_MARKER);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.invalid_parameter");
    assertThat(problem.details())
        .containsExactly(
            Map.of("field", "limit", "code", "typeMismatch", "message", "has an invalid format"));
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    // The query string is where the hostile value was; it is not part of the instance.
    assertThat(problem.instance()).isEqualTo(PROBES + "/typed");
  }

  /**
   * A query string with an invalid percent-encoding is refused by the container only when a
   * parameter is first read, inside the application, with an exception the framework does not
   * translate. It is a mistake of the caller: answering 500 would let anyone raise the server error
   * rate, and the alerts that watch it, at will.
   *
   * <p>A raw socket is used because an HTTP client refuses to send such a target.
   */
  @Test
  void undecodableQueryStringIsABadRequestAndNotAServerError() {
    String response =
        http.sendRaw(
            "GET "
                + PROBES
                + "/typed?limit=%zz HTTP/1.1\r\nHost: localhost\r\nAuthorization: "
                + bearer()
                + "\r\nConnection: close\r\n\r\n");

    assertThat(response).startsWith("HTTP/1.1 400");
    assertThat(response)
        .contains("Content-Type: application/problem+json")
        .contains("\"code\":\"request.invalid_parameter\"")
        .contains("\"instance\":\"" + PROBES + "/typed\"")
        .doesNotContain("%zz", "decoding", "Exception");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.INFO);
  }

  @Test
  void missingParameterAndMissingHeaderAreNamed() {
    ProblemDocument missingParameter = ProblemDocument.of(authenticatedGet(PROBES + "/typed"));
    ProblemDocument missingHeader = ProblemDocument.of(authenticatedGet(PROBES + "/with-header"));

    assertThat(missingParameter.code()).isEqualTo("request.invalid_parameter");
    assertThat(missingParameter.details())
        .containsExactly(Map.of("field", "limit", "code", "required", "message", "is required"));
    assertThat(missingHeader.details())
        .containsExactly(Map.of("field", "If-Match", "code", "required", "message", "is required"));
  }

  /**
   * End-to-end rendering of the {@code details} extension. The rejected value is planted in the
   * binding result and must not be serialized.
   */
  @Test
  void validationFailureListsEachViolationWithoutTheRejectedValue() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/validation");

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo("/problems/validation-failed");
    assertThat(problem.code()).isEqualTo("request.validation_failed");
    assertThat(problem.details())
        .containsExactly(
            Map.of("field", "name", "code", "Size", "message", "size must be 3 to 80"));
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  @Test
  void unsupportedMethodKeepsTheAllowHeader() {
    HttpResponse<String> response =
        http.exchange("DELETE", PROBES + "/ok", Map.of("Authorization", bearer()), null);

    assertThat(response.statusCode()).isEqualTo(405);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.method_not_allowed");
    assertThat(response.headers().firstValue("Allow"))
        .hasValueSatisfying(allow -> assertThat(allow).contains("GET"));
  }

  @Test
  void unsupportedContentTypeIsReported() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "text/plain"),
            "plain text");

    assertThat(response.statusCode()).isEqualTo(415);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.unsupported_media_type");
  }

  /**
   * The caller asked for a representation the endpoint cannot produce. The error itself is still
   * delivered as a problem document: an error the client cannot read helps nobody.
   */
  @Test
  void notAcceptableIsStillAnsweredAsAProblemDocument() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), "Accept", "application/xml"),
            null);

    assertThat(response.statusCode()).isEqualTo(406);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.not_acceptable");
  }

  @Test
  void unknownRouteIsNotFound() {
    // Inside a declared pattern, so authorization lets it through and the missing handler answers.
    HttpResponse<String> response = authenticatedGet(PROBES + "/route-that-does-not-exist");

    assertThat(response.statusCode()).isEqualTo(404);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.route_not_found");
    assertThat(problem.type()).isEqualTo("/problems/not-found");
  }

  /**
   * A client error the catalogue does not list keeps its status and is still a complete document:
   * {@code ProblemDocument} requires every member, including {@code type} and {@code title}, which
   * the framework would leave out of the JSON if the application did not set them.
   */
  @Test
  void clientErrorOutsideTheCatalogueIsACompleteDocumentOfTheDefaultType() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/uncatalogued-status");

    assertThat(response.statusCode()).isEqualTo(429);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo("about:blank");
    assertThat(problem.title()).isEqualTo("Too Many Requests");
    assertThat(problem.code()).isEqualTo("request.rejected");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  // ---------------------------------------------------------------- authentication, authorization

  /**
   * Rejections made by the security filter chain, before Spring MVC, use the same document. The
   * three surfaces are covered because each has its own filter chain and entry point. {@code
   * /console} stands for the catch-all chain: no chain claims it. The root path used to play that
   * part and no longer can, because it is now the public entry page of the interface.
   */
  @ParameterizedTest
  @CsvSource({"/console", "/actuator/env", "/api/v1/problem-probes/ok"})
  void anonymousRequestIsAskedToAuthenticateOnEverySurface(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.authentication_required");
    assertThat(problem.type()).isEqualTo("/problems/unauthenticated");
    assertThat(problem.instance()).isEqualTo(path);
  }

  /**
   * Header and body are produced by different components and must tell the same story: a request
   * without a credential gets the bare scheme (RFC 6750, section 3) and {@code
   * auth.authentication_required}.
   */
  @Test
  void anonymousRequestToTheIntegrationApiIsChallengedWithTheBareScheme() {
    HttpResponse<String> response = http.get(PROBES + "/ok");

    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().allValues("WWW-Authenticate")).containsExactly("Bearer");
  }

  /**
   * Whatever is wrong with a token, the response says the same thing, in the body and in the
   * challenge header. Telling an attacker which check failed (signature, issuer, audience, expiry)
   * would guide the next attempt; the header is asserted literally because it is where the
   * framework's default challenge used to carry the decoder's message and a URL built from the
   * {@code Host} header.
   */
  @Test
  void rejectedTokensAreIndistinguishableInTheBodyAndInTheChallenge() {
    List<String> rejectedTokens =
        List.of(
            identityProvider.expiredToken(),
            identityProvider.tokenForAudience("another-api"),
            identityProvider.tokenFromIssuer("https://attacker.test.invalid/realms/nexus"),
            identityProvider.tokenSignedByUntrustedKey(),
            "not-a-jwt");

    for (String token : rejectedTokens) {
      HttpResponse<String> response = http.getWithBearerToken(PROBES + "/ok", token);

      assertThat(response.statusCode()).isEqualTo(401);
      ProblemDocument problem = ProblemDocument.of(response);
      assertThat(problem.code()).isEqualTo("auth.invalid_token");
      assertThat(problem.detail())
          .isEqualTo("The access token is malformed, expired or not valid for this API.");
      assertThat(response.headers().allValues("WWW-Authenticate"))
          .containsExactly("Bearer error=\"invalid_token\"");
    }
  }

  @Test
  void deniedOperationIsForbiddenAndLoggedAsAWarning() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/access-denied");

    assertThat(response.statusCode()).isEqualTo(403);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.access_denied");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.WARN);
  }

  // ---------------------------------------------------------------- before the controllers

  /**
   * The HTTP firewall refuses a path with a semicolon before any filter chain is chosen and reports
   * it with {@code sendError}. The container then renders the error in a second dispatch; that path
   * must produce the same contract and keep the correlation id of the request. The path parameter
   * is what was refused, so it is not echoed back as part of {@code instance}.
   */
  @Test
  void requestRefusedByTheFirewallIsRenderedThroughTheErrorDispatch() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok;jsessionid=" + INTERNAL_MARKER,
            Map.of("Authorization", bearer(), "X-Correlation-Id", "firewall-probe-0001"),
            null);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.rejected");
    assertThat(problem.type()).isEqualTo("/problems/bad-request");
    assertThat(problem.correlationId()).isEqualTo("firewall-probe-0001");
    assertThat(problem.instance()).isEqualTo(PROBES + "/ok");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  /**
   * An exception thrown by a servlet filter never reaches the MVC exception handler by itself. It
   * must be classified by the same rules, must not expose its message, and must be logged exactly
   * once, inside the logging context of the request. The container log staying empty is what shows
   * the failure was translated before it left the application.
   */
  @Test
  void failureInsideAFilterIsTranslatedOnceWithTheCorrelationId() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "unexpected"),
            null);

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.instance()).isEqualTo(PROBES + "/ok");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);

    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getThrowableProxy().getMessage()).contains(INTERNAL_MARKER);
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
    assertThat(containerFailures()).isEmpty();
  }

  /** A business failure raised in a filter keeps its own code and status on that same path. */
  @Test
  void businessFailureInsideAFilterKeepsItsCode() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "business"),
            null);

    assertThat(response.statusCode()).isEqualTo(409);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("probes.conflict");
    assertThat(containerFailures()).isEmpty();
  }

  /**
   * A {@code java.lang.Error} is deliberately not translated inside the application: it reaches the
   * container, which logs it and renders the error page. The caller still receives the contract.
   * This is also the control case of the two tests above: it shows that the container log does
   * receive an entry when a failure escapes, so an empty one there is meaningful.
   */
  @Test
  void errorInsideAFilterReachesTheContainerAndIsStillAnsweredWithTheContract() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "error"),
            null);

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(containerFailures()).isNotEmpty();
  }

  /**
   * The same failure for a person who opened a page. The chain already wrote its own headers when
   * the container renders the error, so this is where two content security policies could end up in
   * one answer; the browser would enforce both, and the page would lose its styles.
   */
  @Test
  void anErrorThatReachesTheContainerIsAnsweredToAPersonWithOnePolicy() {
    HttpResponse<String> response =
        http.exchange(
            "GET", "/home", Map.of("Accept", "text/html", FailingFilter.TRIGGER, "error"), null);

    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(response.body())
        .contains("Unavailable error fixture")
        .doesNotContain(INTERNAL_MARKER);
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(response.headers().allValues("X-Frame-Options")).containsExactly("DENY");
  }

  // ---------------------------------------------------------------- correlation id

  @Test
  void wellFormedInboundCorrelationIdIsEchoedInHeaderBodyAndLog() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/business/CONFLICT",
            Map.of("Authorization", bearer(), "X-Correlation-Id", "client-trace-20261220-0001"),
            null);

    assertThat(ProblemDocument.of(response).correlationId())
        .isEqualTo("client-trace-20261220-0001");
    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.INFO);
    assertThat(entry.getMDCPropertyMap())
        .containsEntry("correlationId", "client-trace-20261220-0001");
  }

  /** The hostile value must appear in neither the header nor the body nor the log context. */
  @Test
  void hostileInboundCorrelationIdIsReplaced() {
    String hostile = "<script>alert('" + INTERNAL_MARKER + "')</script>";

    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/business/CONFLICT",
            Map.of("Authorization", bearer(), "X-Correlation-Id", hostile),
            null);

    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.correlationId())
        .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(singleLogEntry().getMDCPropertyMap().get("correlationId"))
        .isEqualTo(problem.correlationId());
  }

  /**
   * Two requests served one after the other, the second without the header. The second must get an
   * id of its own, in the response and in its log entry, never the id the first caller supplied.
   * That the logging context is actually emptied after each request is proven at unit level by
   * {@code CorrelationIdFilterTest}; an HTTP test cannot observe a worker thread between requests.
   */
  @Test
  void correlationIdDoesNotLeakIntoTheNextRequest() {
    ProblemDocument first =
        ProblemDocument.of(
            http.exchange(
                "GET",
                PROBES + "/business/CONFLICT",
                Map.of("Authorization", bearer(), "X-Correlation-Id", "first-request-0001"),
                null));
    ProblemDocument second = ProblemDocument.of(authenticatedGet(PROBES + "/business/CONFLICT"));

    assertThat(first.correlationId()).isEqualTo("first-request-0001");
    assertThat(second.correlationId()).isNotEqualTo("first-request-0001");
    assertThat(problemLog.list)
        .extracting(event -> event.getMDCPropertyMap().get("correlationId"))
        .containsExactly("first-request-0001", second.correlationId());
  }

  @Test
  void successfulResponsesCarryACorrelationIdToo() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/ok");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("X-Correlation-Id")).isPresent();
    assertThat(problemLog.list).isEmpty();
  }

  // ---------------------------------------------------------------- support

  private HttpResponse<String> authenticatedGet(String path) {
    return http.getWithBearerToken(path, identityProvider.tokenWithScope(PROBE_SCOPE));
  }

  private String bearer() {
    return "Bearer " + identityProvider.tokenWithScope(PROBE_SCOPE);
  }

  private ILoggingEvent singleLogEntry() {
    assertThat(problemLog.list).as("log entries of the problem").hasSize(1);
    return problemLog.list.get(0);
  }

  private static Logger problemLogger() {
    return (Logger) LoggerFactory.getLogger(ProblemLogger.class);
  }

  /**
   * Failures the servlet container logged by itself. Informational entries (the lazy start of the
   * dispatcher servlet on the first request) are not failures and are left out.
   */
  private List<ILoggingEvent> containerFailures() {
    return containerLog.list.stream()
        .filter(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
        .toList();
  }

  /** Parent of every logger the embedded servlet container uses for request processing. */
  private static Logger containerLogger() {
    return (Logger) LoggerFactory.getLogger("org.apache.catalina");
  }

  /** Business failure whose code and detail are derived from the category under test. */
  static final class ProbeFailure extends NexusException {
    private static final long serialVersionUID = 1L;

    ProbeFailure(ErrorCategory category) {
      super(
          ErrorCode.of("probes." + category.name().toLowerCase(Locale.ROOT)),
          category,
          "Probe failure of category " + category + ".");
    }
  }

  /** Opens every method on the probe paths, so the requests reach MVC and the probe filter. */
  @TestConfiguration(proxyBeanMethods = false)
  static class ProbeRoutes {

    @Bean
    @Primary
    IntegrationRouteCatalog probeCatalog() {
      return new IntegrationRouteCatalog(
          Stream.of(
                  HttpMethod.GET,
                  HttpMethod.POST,
                  HttpMethod.PUT,
                  HttpMethod.PATCH,
                  HttpMethod.DELETE)
              .map(method ->
                  new IntegrationRoute(method, PROBES + "/**", IntegrationScope.TASKS_READ))
              .toList());
    }
  }

  /** Request body of the probe; only its presence and media type matter. */
  record ProbeRequest(String name) {}

  /** Endpoints that fail in one specific way each. Exists only in this test context. */
  @RestController
  @RequestMapping(PROBES)
  static class ProbeController {

    private final JdbcClient jdbc;

    ProbeController(JdbcClient jdbc) {
      this.jdbc = jdbc;
    }

    /** A real runaway statement on the runtime pool, cut by its statement ceiling (R-17). */
    @GetMapping("/statement-timeout")
    void statementTimeout() {
      jdbc.sql("select pg_sleep(8.5)").query(Object.class).single();
    }

    @GetMapping(value = "/ok", produces = "application/json")
    Map<String, String> ok() {
      return Map.of("status", "ok");
    }

    @GetMapping("/business/{category}")
    void business(@PathVariable ErrorCategory category) {
      throw new ProbeFailure(category);
    }

    @GetMapping("/unexpected")
    void unexpected() {
      throw new IllegalStateException(
          INTERNAL_MARKER + " select * from payments where card = '4111111111111111'");
    }

    @GetMapping("/database-unavailable")
    void databaseUnavailable() {
      throw new DataAccessResourceFailureException(
          INTERNAL_MARKER + " connection to db.internal:5432 refused");
    }

    @GetMapping("/data-access-defect")
    void dataAccessDefect() {
      throw new DataIntegrityViolationException(
          INTERNAL_MARKER + " violates constraint projects_tenant_fk of tenant 42");
    }

    @GetMapping("/access-denied")
    void accessDenied() {
      throw new AccessDeniedException(INTERNAL_MARKER + " role VIEWER may not archive projects");
    }

    @PostMapping(value = "/echo", consumes = "application/json")
    ProbeRequest echo(@RequestBody ProbeRequest request) {
      return request;
    }

    @GetMapping("/uncatalogued-status")
    void uncataloguedStatus() {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, INTERNAL_MARKER);
    }

    @GetMapping("/typed")
    Map<String, Integer> typed(@RequestParam int limit) {
      return Map.of("limit", limit);
    }

    @GetMapping("/with-header")
    Map<String, String> withHeader(@RequestHeader("If-Match") String version) {
      return Map.of("version", version);
    }

    @GetMapping("/validation")
    void validation() throws Exception {
      Map<String, Object> target = new LinkedHashMap<>();
      target.put("name", INTERNAL_MARKER);
      BeanPropertyBindingResult binding =
          new BeanPropertyBindingResult(new ProbeRequest(INTERNAL_MARKER), "probeRequest");
      binding.rejectValue("name", "Size", "size must be 3 to 80");
      MethodParameter parameter =
          new MethodParameter(
              ProbeController.class.getDeclaredMethod("echo", ProbeRequest.class), 0);
      throw new MethodArgumentNotValidException(parameter, binding);
    }
  }

  /**
   * Fails inside the servlet filter chain, after authentication, when the trigger header is
   * present; lets every other request through.
   */
  static class FailingFilter implements Filter {

    static final String TRIGGER = "X-Probe-Filter-Failure";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
        throws IOException, ServletException {
      String mode = ((HttpServletRequest) request).getHeader(TRIGGER);
      if ("unexpected".equals(mode)) {
        throw new IllegalStateException(INTERNAL_MARKER + " failure inside a filter");
      }
      if ("business".equals(mode)) {
        throw new ProbeFailure(ErrorCategory.CONFLICT);
      }
      if ("error".equals(mode)) {
        throw new LinkageError(INTERNAL_MARKER + " error inside a filter");
      }
      chain.doFilter(request, response);
    }
  }
}
