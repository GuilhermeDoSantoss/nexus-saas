package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.observability.CorrelationId;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.apache.coyote.ActionCode;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The servlet container's own error report, in the application's error format (RFC 9457).
 *
 * <p>Why it exists: Tomcat refuses some requests while it is still reading them, before the
 * application, its filters or its security chains see anything: a request header block above the
 * configured maximum, an encoded slash ({@code %2F}) in the path. Its default report for those is
 * an HTML page with none of the application's security headers, the one kind of answer that broke
 * the promise of a single error format (found by the adversarial campaign, {@code SEC-03}).
 *
 * <p>What it writes: the problem {@link ProblemDetailFactory#forStatus} builds for the status, the
 * same document {@link ContainerErrorController} sends a program for a bare status, with a
 * correlation id generated here (the filter that assigns one never ran), and the headers of {@link
 * com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders#outsideTheSecurityChains()}. The
 * refusal is also logged and counted like any other problem.
 *
 * <p>When it writes nothing, like the default report: a status below {@code 400}, a response that
 * already has content (every error the application renders itself), a response not marked as an
 * error, or a connection that can no longer be written to.
 *
 * <p>Thread safety: Tomcat calls one instance from every request thread; it keeps no mutable state.
 */
final class ContainerProblemReportValve extends ErrorReportValve {

  private final ProblemDetailFactory problems;
  private final ProblemLogger problemLogger;
  private final JsonMapper json;
  private final Map<String, String> headers;

  ContainerProblemReportValve(
      ProblemDetailFactory problems,
      ProblemLogger problemLogger,
      JsonMapper json,
      Map<String, String> headers) {
    this.problems = Objects.requireNonNull(problems, "problems");
    this.problemLogger = Objects.requireNonNull(problemLogger, "problemLogger");
    this.json = Objects.requireNonNull(json, "json");
    this.headers = Map.copyOf(headers);
  }

  @Override
  protected void report(Request request, Response response, Throwable throwable) {
    int status = response.getStatus();
    // The same guards as the default report: nothing to add to a success, to a body already
    // written, or to a response nobody marked as an error; and nothing to write when the
    // connection is already unusable.
    if (status < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) {
      return;
    }
    AtomicBoolean writable = new AtomicBoolean(false);
    response.getCoyoteResponse().action(ActionCode.IS_IO_ALLOWED, writable);
    if (!writable.get()) {
      return;
    }

    String correlationId = UUID.randomUUID().toString();
    ProblemDetail problem = problems.forStatus(HttpStatusCode.valueOf(status), request);
    problem.setProperty(ProblemDetailFactory.CORRELATION_ID, correlationId);
    MDC.put(CorrelationId.MDC_KEY, correlationId);
    try {
      problemLogger.record(problem, request, throwable);
    } finally {
      MDC.remove(CorrelationId.MDC_KEY);
    }

    try {
      response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
      response.setCharacterEncoding("UTF-8");
      headers.forEach(response::setHeader);
      response.setHeader(CorrelationId.HEADER, correlationId);
      PrintWriter writer = response.getReporter();
      if (writer != null) {
        writer.write(json.writeValueAsString(members(problem)));
        response.finishResponse();
      }
    } catch (IOException | IllegalStateException | JacksonException unwritable) {
      // The client went away or the response cannot take a body any more: there is no one left to
      // answer, and the refusal itself was already logged above.
    }
  }

  // The JSON members, written explicitly: ProblemDetail flattens its extensions only through the
  // MVC message converters, which this container-level path does not use.
  private static Map<String, Object> members(ProblemDetail problem) {
    Map<String, Object> members = new LinkedHashMap<>();
    members.put("type", String.valueOf(problem.getType()));
    members.put("title", problem.getTitle());
    members.put("status", problem.getStatus());
    members.put("detail", problem.getDetail());
    if (problem.getInstance() != null) {
      members.put("instance", problem.getInstance().toString());
    }
    if (problem.getProperties() != null) {
      members.putAll(problem.getProperties());
    }
    return members;
  }
}
