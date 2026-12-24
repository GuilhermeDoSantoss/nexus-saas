package com.guilhermedosantoss.nexus.shared.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** How a precondition evaluates against the current version ({@code API-04}). */
class VersionConditionTest {

  /** Stands in for a resource's own failed-precondition error. */
  private static final class Stale extends NexusException {
    private static final long serialVersionUID = 1L;

    Stale() {
      super(ErrorCode.of("test.version_mismatch"), ErrorCategory.PRECONDITION_FAILED, "stale");
    }
  }

  @Test
  void aListPassesWhenAnyVersionIsTheCurrentOne() {
    assertThatCode(() -> VersionCondition.anyOf(Set.of(2L, 3L)).requireMatch(3, Stale::new))
        .doesNotThrowAnyException();
  }

  @Test
  void aListWithoutTheCurrentVersionIsTheResourcesFailedPrecondition() {
    assertThatThrownBy(() -> VersionCondition.anyOf(Set.of(2L)).requireMatch(3, Stale::new))
        .isInstanceOf(Stale.class);
    assertThatThrownBy(() -> VersionCondition.anyOf(Set.of()).requireMatch(0, Stale::new))
        .isInstanceOf(Stale.class);
  }

  @Test
  void absentIsAMissingPreconditionWithGuidance() {
    assertThatThrownBy(() -> VersionCondition.absent().requireMatch(0, Stale::new))
        .isInstanceOfSatisfying(
            PreconditionRequiredException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(PreconditionRequiredException.CODE);
              assertThat(refused.category()).isEqualTo(ErrorCategory.PRECONDITION_REQUIRED);
              assertThat(refused.detail()).contains("If-Match", "ETag");
            });
  }

  /** The wildcard is valid HTTP but names no version: the same code, its own guidance. */
  @Test
  void theWildcardIsAMissingVersionWithItsOwnGuidance() {
    assertThatThrownBy(() -> VersionCondition.wildcard().requireMatch(0, Stale::new))
        .isInstanceOfSatisfying(
            PreconditionRequiredException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(PreconditionRequiredException.CODE);
              assertThat(refused.detail()).contains("names no version", "ETag");
            });
  }

  @Test
  void invalidSyntaxIsInvalidInput() {
    assertThatThrownBy(() -> VersionCondition.invalid().requireMatch(0, Stale::new))
        .isInstanceOfSatisfying(
            InvalidPreconditionException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(InvalidPreconditionException.CODE);
              assertThat(refused.category()).isEqualTo(ErrorCategory.INVALID_INPUT);
            });
  }

  @Test
  void theAcceptedVersionsCannotBeChangedFromOutside() {
    java.util.Set<Long> versions = new java.util.HashSet<>(Set.of(1L));
    VersionCondition condition = VersionCondition.anyOf(versions);
    versions.add(2L);
    assertThatThrownBy(() -> condition.requireMatch(2, Stale::new)).isInstanceOf(Stale.class);
  }
}
