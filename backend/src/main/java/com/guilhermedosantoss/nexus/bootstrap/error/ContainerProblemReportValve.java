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
 * O relatório de erros do próprio contêiner de servlets, no formato de erro da aplicação (RFC
 * 9457).
 *
 * <p>Por que existe: o Tomcat recusa algumas requisições enquanto ainda as lê, antes de a
 * aplicação, os filtros ou as cadeias de segurança verem qualquer coisa: um bloco de cabeçalhos
 * acima do máximo configurado, uma barra codificada ({@code %2F}) no caminho. O relatório padrão
 * dele para esses casos é uma página HTML sem nenhum dos cabeçalhos de segurança da aplicação, o
 * único tipo de resposta que quebrava a promessa de um só formato de erro (achado da campanha
 * adversarial, {@code SEC-03}).
 *
 * <p>O que escreve: o problema que {@link ProblemDetailFactory#forStatus} monta para o status, o
 * mesmo documento que {@link ContainerErrorController} envia a um programa quando só há um status,
 * com um identificador de correlação gerado aqui (o filtro que o atribui não rodou), e os
 * cabeçalhos de {@link
 * com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders#outsideTheSecurityChains()}. A
 * recusa também é registrada no log e contada como qualquer outro problema.
 *
 * <p>Quando não escreve nada, como o relatório padrão: um status abaixo de {@code 400}, uma
 * resposta que já tem conteúdo (todo erro que a própria aplicação monta), uma resposta que ninguém
 * marcou como erro ou uma conexão em que já não se pode escrever.
 *
 * <p>Concorrência: o Tomcat chama uma única instância a partir de todas as threads de requisição;
 * ela não guarda estado mutável.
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
    // As mesmas condições do relatório padrão: nada a acrescentar a um sucesso, a um corpo já
    // escrito ou a uma resposta que ninguém marcou como erro; e nada a escrever quando a conexão já
    // não serve.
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
      // O cliente foi embora, ou a resposta já não aceita corpo: não há mais a quem responder, e a
      // recusa em si já foi registrada acima.
    }
  }

  // Os membros do JSON, escritos um a um: o ProblemDetail só achata as extensões pelos conversores
  // de mensagem do MVC, que este caminho, no nível do contêiner, não usa.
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
