package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Every form of {@code If-Match} and its answer ({@code API-04}): the contract approved for the
 * platform, checked against RFC 9110 (strong comparison, entity-tag syntax) and RFC 6585 (428).
 */
class VersionPreconditionTest {

  /** Stands in for a resource's own failed-precondition error. */
  private static final class Stale extends NexusException {
    private static final long serialVersionUID = 1L;

    Stale() {
      super(ErrorCode.of("test.version_mismatch"), ErrorCategory.PRECONDITION_FAILED, "stale");
    }
  }

  @Test
  void aVersionRoundTripsAsAStrongTag() {
    assertThat(VersionPrecondition.entityTag(0)).isEqualTo("\"0\"");
    assertThat(VersionPrecondition.expectedVersion(VersionPrecondition.entityTag(42), Stale::new))
        .isEqualTo(42);
    assertThat(VersionPrecondition.expectedVersion(" \"7\" ", Stale::new)).isEqualTo(7);
  }

  /** Absent, or {@code *}, which names no version: a change must say what it was based on. */
  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"*", " * "})
  void noVersionIsAMissingPrecondition(String ifMatch) {
    assertThatThrownBy(() -> VersionPrecondition.expectedVersion(ifMatch, Stale::new))
        .isInstanceOf(PreconditionRequiredException.class)
        .hasFieldOrPropertyWithValue("code", PreconditionRequiredException.CODE)
        .hasFieldOrPropertyWithValue("category", ErrorCategory.PRECONDITION_REQUIRED);
  }

  /** Not one entity tag: broken syntax, or a list (repeated header lines arrive as a list). */
  @ParameterizedTest
  @ValueSource(
      strings = {"", "  ", "3", "\"3", "3\"", "W/3", "\"a b\"", "\"3\", \"4\"", "\"3\",\"3\""})
  void anythingButOneEntityTagIsInvalidInput(String ifMatch) {
    assertThatThrownBy(() -> VersionPrecondition.expectedVersion(ifMatch, Stale::new))
        .isInstanceOf(InvalidPreconditionException.class)
        .hasFieldOrPropertyWithValue("code", InvalidPreconditionException.CODE)
        .hasFieldOrPropertyWithValue("category", ErrorCategory.INVALID_INPUT);
  }

  /**
   * Valid entity tags that cannot match a version this API issues: a weak tag (strong comparison
   * never matches it), a negative or non-numeric value, an empty tag, more digits than a version.
   */
  @ParameterizedTest
  @ValueSource(strings = {"W/\"3\"", "\"-1\"", "\"abc\"", "\"\"", "\"1234567890123456789\""})
  void aValidTagThatCannotMatchIsTheResourcesFailedPrecondition(String ifMatch) {
    assertThatThrownBy(() -> VersionPrecondition.expectedVersion(ifMatch, Stale::new))
        .isInstanceOf(Stale.class);
  }

  @Test
  void aNegativeVersionIsNeverTagged() {
    assertThatThrownBy(() -> VersionPrecondition.entityTag(-1))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** The detail of the two platform errors never repeats the value the client sent. */
  @Test
  void theRefusalsDoNotEchoTheHeader() {
    for (String ifMatch : Arrays.asList(null, "\"3\", \"secret\"")) {
      try {
        VersionPrecondition.expectedVersion(ifMatch, Stale::new);
      } catch (NexusException refused) {
        assertThat(refused.getMessage()).doesNotContain("secret");
      }
    }
  }
}
