package com.guilhermedosantoss.nexus.shared.domain.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

/** Pins the contract every module relies on when it declares a failure. */
class NexusExceptionTest {

  private static final ErrorCode CODE = ErrorCode.of("probes.sample_failure");

  /** Minimal concrete failure; production failures are declared by the modules that raise them. */
  private static final class SampleFailure extends NexusException {
    private static final long serialVersionUID = 1L;

    SampleFailure(ErrorCode code, ErrorCategory category, String detail, Throwable cause) {
      super(code, category, detail, cause);
    }
  }

  @Test
  void exposesCodeCategoryAndPublishableDetail() {
    IllegalStateException cause = new IllegalStateException("internal diagnostic");

    NexusException failure =
        new SampleFailure(CODE, ErrorCategory.CONFLICT, "The sample is in conflict.", cause);

    assertThat(failure.code()).isEqualTo(CODE);
    assertThat(failure.category()).isEqualTo(ErrorCategory.CONFLICT);
    assertThat(failure.detail()).isEqualTo("The sample is in conflict.");
    assertThat(failure).hasMessage("The sample is in conflict.").hasCause(cause);
  }

  /** A failure without code, category or detail could not be rendered, so it cannot be built. */
  @Test
  void requiresCodeCategoryAndDetail() {
    assertThatNullPointerException()
        .isThrownBy(() -> new SampleFailure(null, ErrorCategory.CONFLICT, "detail", null));
    assertThatNullPointerException()
        .isThrownBy(() -> new SampleFailure(CODE, null, "detail", null));
    assertThatNullPointerException()
        .isThrownBy(() -> new SampleFailure(CODE, ErrorCategory.CONFLICT, null, null));
  }
}
