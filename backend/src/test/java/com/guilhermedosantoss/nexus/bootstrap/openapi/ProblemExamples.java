package com.guilhermedosantoss.nexus.bootstrap.openapi;

import com.guilhermedosantoss.nexus.bootstrap.error.ProblemTypes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Synthetic problem bodies for the contract's examples (API-03): the real {@code type} and {@code
 * title} of the code's status, the code itself, and placeholder values that are obviously
 * synthetic. {@code detail} is described rather than quoted: the API writes one fixed sentence per
 * code, listed in the error catalogue.
 */
final class ProblemExamples {

  private static final String CORRELATION_ID = "5f0c2b7e-9a41-4d3e-8c6b-2e1f0a9d7c35";

  private ProblemExamples() {}

  static Map<String, Object> of(ProblemStatus kind, int status, String code, String instance) {
    ProblemTypes.Description description = ProblemTypes.of(status, code);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", description.type());
    body.put("title", description.title());
    body.put("status", status);
    body.put("detail", kind.exampleDetail());
    body.put("instance", instance);
    body.put("code", code);
    body.put("correlationId", CORRELATION_ID);
    if ("request.validation_failed".equals(code)) {
      // A generic example of the shape: the field shown stands for any field of the request.
      Map<String, Object> detail = new LinkedHashMap<>();
      detail.put("field", "name");
      detail.put("code", "Size");
      detail.put("message", "size must be between 1 and 150");
      body.put("details", List.of(detail));
    }
    return body;
  }
}
