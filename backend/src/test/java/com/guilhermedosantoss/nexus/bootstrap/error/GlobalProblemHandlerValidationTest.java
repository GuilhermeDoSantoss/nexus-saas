package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * A tradução das exceções que o Spring levanta quando a conversão ou o Bean Validation recusa uma
 * requisição: a forma da extensão {@code details}, quais mensagens podem ser publicadas e qual
 * status a classificação do próprio framework mantém.
 *
 * <p>As exceções são montadas à mão de propósito: o que se fixa aqui é a tradução, sem depender de
 * nenhum endpoint que valide a entrada dele.
 */
class GlobalProblemHandlerValidationTest {

  private static final String SECRET_VALUE = "hunter2-rejected-value";

  private final GlobalProblemHandler handler =
      new GlobalProblemHandler(
          new ProblemDetailFactory(),
          new ProblemLogger(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()),
          new ProblemRepresentation(new ErrorPages(file -> new byte[0])));
  private final MockHttpServletRequest request =
      new MockHttpServletRequest("POST", "/api/v1/sample");

  /** O alvo da conversão e do parâmetro de método, lido por reflexão, que os dois cenários usam. */
  @SuppressWarnings("unused")
  private static final class Sample {
    private String name = SECRET_VALUE;

    public String getName() {
      return name;
    }

    void operation(Sample body, int limit) {}
  }

  @Test
  void bodyValidationErrorsNameTheFieldAndTheRuleButNeverTheRejectedValue() throws Exception {
    BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Sample(), "sample");
    binding.rejectValue("name", "NotBlank", "must not be blank");
    binding.reject("ConsistentPeriod", "end must be after start");
    MethodArgumentNotValidException invalid =
        new MethodArgumentNotValidException(parameter(0), binding);

    ProblemDetail problem = handle(invalid);

    assertThat(problem.getStatus()).isEqualTo(400);
    assertThat(problem.getType()).hasToString("/problems/validation-failed");
    assertThat(problem.getProperties()).containsEntry("code", "request.validation_failed");
    assertThat(details(problem))
        .containsExactly(
            Map.of("field", "name", "code", "NotBlank", "message", "must not be blank"),
            Map.of("code", "ConsistentPeriod", "message", "end must be after start"));
    assertThat(problem.toString()).doesNotContain(SECRET_VALUE);
  }

  @Test
  void parameterValidationErrorsNameTheParameter() throws Exception {
    MethodParameter limit = parameter(1);
    limit.initParameterNameDiscovery(new org.springframework.core.DefaultParameterNameDiscoverer());
    ParameterValidationResult result =
        new ParameterValidationResult(
            limit,
            SECRET_VALUE,
            List.of(
                new DefaultMessageSourceResolvable(
                    new String[] {"Max.limit", "Max"}, "must be less than or equal to 100")),
            null,
            null,
            null,
            (error, type) -> null);
    Method method = Sample.class.getDeclaredMethod("operation", Sample.class, int.class);
    HandlerMethodValidationException invalid =
        new HandlerMethodValidationException(
            MethodValidationResult.create(new Sample(), method, List.of(result)));

    ProblemDetail problem = handle(invalid);

    assertThat(problem.getStatus()).isEqualTo(400);
    assertThat(problem.getProperties()).containsEntry("code", "request.validation_failed");
    assertThat(details(problem))
        .containsExactly(
            Map.of(
                "field", "limit", "code", "Max", "message", "must be less than or equal to 100"));
    assertThat(problem.toString()).doesNotContain(SECRET_VALUE);
  }

  /**
   * Uma falha de conversão (um texto que não vira o tipo do campo) leva uma mensagem gerada pelo
   * framework, que cita o valor enviado e os tipos Java. A entrada abaixo reproduz essa mensagem;
   * nada dela pode ser publicado.
   */
  @Test
  void bindingFailureIsReportedWithAFixedTextInsteadOfTheFrameworkMessage() throws Exception {
    BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Sample(), "sample");
    binding.addError(
        new FieldError(
            "sample",
            "limit",
            SECRET_VALUE,
            true,
            new String[] {"typeMismatch.sample.limit", "typeMismatch.int", "typeMismatch"},
            null,
            "Failed to convert property value of type 'java.lang.String' to required type 'int'"
                + " for property 'limit'; For input string: \""
                + SECRET_VALUE
                + "\""));
    MethodArgumentNotValidException invalid =
        new MethodArgumentNotValidException(parameter(0), binding);

    ProblemDetail problem = handle(invalid);

    assertThat(details(problem))
        .containsExactly(
            Map.of("field", "limit", "code", "typeMismatch", "message", "has an invalid format"));
    assertThat(problem.toString()).doesNotContain(SECRET_VALUE, "java.lang", "Failed to convert");
  }

  /**
   * O framework relata uma variável de caminho ausente como 500: o modelo de URI e a assinatura do
   * método não combinam, o que é um defeito da aplicação, por uma classe cujas irmãs são erros do
   * cliente. O defeito tem de continuar um erro do servidor e não pode ser explicado a quem chama.
   */
  @Test
  void missingPathVariableStaysAServerError() throws Exception {
    MissingPathVariableException defect =
        new MissingPathVariableException("projectId", parameter(1));
    assertThat(defect.getStatusCode().value()).as("status chosen by the framework").isEqualTo(500);

    ProblemDetail problem = handleAsTheFrameworkWould(defect);

    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getProperties()).containsEntry("code", "platform.internal_error");
    assertThat(problem.getProperties()).doesNotContainKey("details");
    assertThat(problem.toString()).doesNotContain("projectId");
  }

  /**
   * Um valor de retorno recusado significa que a aplicação produziu algo que o próprio contrato
   * proíbe. O framework o relata como 500 com a mesma classe que usa para argumentos recusados
   * (400).
   */
  @Test
  void rejectedReturnValueStaysAServerError() throws Exception {
    Method method = Sample.class.getDeclaredMethod("operation", Sample.class, int.class);
    ParameterValidationResult returnValue =
        new ParameterValidationResult(
            new MethodParameter(method, -1),
            SECRET_VALUE,
            List.of(
                new DefaultMessageSourceResolvable(new String[] {"NotNull"}, "must not be null")),
            null,
            null,
            null,
            (error, type) -> null);
    HandlerMethodValidationException defect =
        new HandlerMethodValidationException(
            MethodValidationResult.create(new Sample(), method, List.of(returnValue)));
    assertThat(defect.getStatusCode().value()).as("status chosen by the framework").isEqualTo(500);

    ProblemDetail problem = handleAsTheFrameworkWould(defect);

    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getProperties()).containsEntry("code", "platform.internal_error");
    assertThat(problem.getProperties()).doesNotContainKey("details");
  }

  private ProblemDetail handle(Exception invalid) {
    ResponseEntity<Object> response =
        handler.handleExceptionInternal(
            invalid,
            null,
            new HttpHeaders(),
            HttpStatus.BAD_REQUEST,
            new ServletWebRequest(request));
    return (ProblemDetail) response.getBody();
  }

  /** Entra pelo método de despacho do framework, então o status é o que ele de fato atribui. */
  private ProblemDetail handleAsTheFrameworkWould(Exception failure) throws Exception {
    ResponseEntity<Object> response =
        handler.handleException(failure, new ServletWebRequest(request));
    return (ProblemDetail) response.getBody();
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, String>> details(ProblemDetail problem) {
    return (List<Map<String, String>>) problem.getProperties().get("details");
  }

  private static MethodParameter parameter(int index) throws NoSuchMethodException {
    Method method = Sample.class.getDeclaredMethod("operation", Sample.class, int.class);
    return new MethodParameter(method, index);
  }
}
