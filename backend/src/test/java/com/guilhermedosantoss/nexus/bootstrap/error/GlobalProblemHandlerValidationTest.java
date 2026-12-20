package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Shape of the {@code details} extension for the two exceptions Spring raises when Bean Validation
 * rejects a request.
 *
 * <p>No endpoint validates input yet and the validation starter is not a dependency, so these
 * exceptions are built by hand. What is pinned is the translation: when the first validated
 * endpoint arrives, its errors already follow the published contract.
 */
class GlobalProblemHandlerValidationTest {

  private static final String SECRET_VALUE = "hunter2-rejected-value";

  private final GlobalProblemHandler handler =
      new GlobalProblemHandler(new ProblemDetailFactory(), new ProblemLogger());
  private final MockHttpServletRequest request =
      new MockHttpServletRequest("POST", "/api/v1/sample");

  /** Target of the binding and of the reflective method parameter used by both scenarios. */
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

  @SuppressWarnings("unchecked")
  private static List<Map<String, String>> details(ProblemDetail problem) {
    return (List<Map<String, String>>) problem.getProperties().get("details");
  }

  private static MethodParameter parameter(int index) throws NoSuchMethodException {
    Method method = Sample.class.getDeclaredMethod("operation", Sample.class, int.class);
    return new MethodParameter(method, index);
  }
}
