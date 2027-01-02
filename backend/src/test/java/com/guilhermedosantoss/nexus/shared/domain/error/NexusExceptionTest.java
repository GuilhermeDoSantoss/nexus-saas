package com.guilhermedosantoss.nexus.shared.domain.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

/** Fixa o contrato em que todo módulo se apoia quando declara uma falha. */
class NexusExceptionTest {

  private static final ErrorCode CODE = ErrorCode.of("probes.sample_failure");

  /** Falha concreta mínima; as de produção são declaradas pelos módulos que as levantam. */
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

  /**
   * Uma falha sem código, categoria ou detalhe não teria como ser apresentada, então não pode ser
   * montada.
   */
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
