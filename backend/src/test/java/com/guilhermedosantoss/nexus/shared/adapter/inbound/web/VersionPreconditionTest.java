package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What every form of {@code If-Match} means ({@code API-04}), checked against RFC 9110 sections
 * 13.1.1 (wildcard, lists, strong comparison), 5.3 (repeated lines are a list), 5.6.1.2 (empty
 * elements, a reasonable number) and 8.8.3 (entity-tag syntax). The adapter never refuses: it only
 * builds the condition that the use case evaluates.
 */
class VersionPreconditionTest {

  @Test
  void theTagNamesTheVersionAndTheVariant() {
    assertThat(VersionPrecondition.entityTag(0, "viewer")).isEqualTo("\"0.viewer\"");
    assertThat(VersionPrecondition.entityTag(42, "owner")).isEqualTo("\"42.owner\"");
  }

  @Test
  void aTagReadBackNamesItsVersion() {
    assertThat(VersionPrecondition.condition(VersionPrecondition.entityTag(42, "owner"), "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(42L)));
    assertThat(VersionPrecondition.condition(" \"7.owner\" ", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(7L)));
  }

  @Test
  void absentAndWildcardAreTheirOwnConditions() {
    assertThat(VersionPrecondition.condition(null, "owner")).isEqualTo(VersionCondition.absent());
    assertThat(VersionPrecondition.condition(" * ", "owner"))
        .isEqualTo(VersionCondition.wildcard());
  }

  /** A list is valid HTTP: every strong tag of this variant is an accepted version. */
  @Test
  void aListAcceptsEachVersionItNames() {
    assertThat(VersionPrecondition.condition("\"3.owner\", \"5.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L, 5L)));
    // Repeated header lines arrive joined by a comma, with or without space.
    assertThat(VersionPrecondition.condition("\"3.owner\",\"5.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L, 5L)));
    // Empty elements are ignored (RFC 9110 section 5.6.1.2).
    assertThat(VersionPrecondition.condition(" , \"3.owner\" ,, ", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L)));
  }

  /**
   * Valid tags that can never match contribute nothing: weak tags (strong comparison), tags of
   * another variant (another role's representation), tags without the variant (issued before it
   * existed), and strong tags whose value is not a version this API issues.
   */
  @Test
  void tagsThatCannotMatchAcceptNothing() {
    assertThat(
            VersionPrecondition.condition(
                "W/\"3.owner\", \"3.admin\", \"3\", \"-1.owner\", \"abc.owner\", \"\","
                    + " \"1234567890123456789.owner\", \"a,b\"",
                "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    // An empty value, or only empty elements, is an empty list (RFC 9110 section 5.6.1.2): valid,
    // and it matches nothing.
    assertThat(VersionPrecondition.condition("", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    assertThat(VersionPrecondition.condition(" , , ", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    // Mixed with one that matches, only that one counts.
    assertThat(VersionPrecondition.condition("W/\"3.owner\", \"4.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(4L)));
  }

  /** Not {@code *} and not a list of entity tags, or {@code *} inside a list. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "3",
        "\"3",
        "3\"",
        "W/3",
        "w/\"3\"",
        "\"a b\"",
        "\"3\" \"4\"",
        "\"3\"; \"4\"",
        "*, \"3\"",
        "\"3\", *",
        "*, *"
      })
  void anythingElseIsInvalid(String ifMatch) {
    assertThat(VersionPrecondition.condition(ifMatch, "owner"))
        .isEqualTo(VersionCondition.invalid());
  }

  /** A comma inside quotes belongs to the tag, not to the list. */
  @Test
  void aCommaInsideATagDoesNotSplitIt() {
    assertThat(VersionPrecondition.condition("\"3,owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
  }

  @Test
  void aListLongerThanTheLimitIsInvalid() {
    String atLimit = String.join(", ", java.util.Collections.nCopies(16, "\"1.owner\""));
    String overLimit = atLimit + ", \"2.owner\"";
    assertThat(VersionPrecondition.condition(atLimit, "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(1L)));
    assertThat(VersionPrecondition.condition(overLimit, "owner"))
        .isEqualTo(VersionCondition.invalid());
    assertThat(VersionPrecondition.condition(",".repeat(20), "owner"))
        .isEqualTo(VersionCondition.invalid());
  }

  @Test
  void aRepresentationWithoutVariantIsTaggedAndReadBackByItsVersionAlone() {
    assertThat(VersionPrecondition.entityTag(7)).isEqualTo("\"7\"");
    assertThat(VersionPrecondition.condition("\"7\""))
        .isEqualTo(VersionCondition.anyOf(Set.of(7L)));
    assertThat(VersionPrecondition.condition("\"2\", \"7\""))
        .isEqualTo(VersionCondition.anyOf(Set.of(2L, 7L)));
  }

  @Test
  void withoutVariantATagIssuedWithOneNeverMatches() {
    assertThat(VersionPrecondition.condition("\"7.owner\""))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    assertThat(VersionPrecondition.condition("W/\"7\""))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    assertThat(VersionPrecondition.condition(null)).isEqualTo(VersionCondition.absent());
    assertThat(VersionPrecondition.condition("*")).isEqualTo(VersionCondition.wildcard());
    assertThat(VersionPrecondition.condition("7")).isEqualTo(VersionCondition.invalid());
  }

  @Test
  void neitherANegativeVersionNorAMalformedVariantIsTagged() {
    assertThatThrownBy(() -> VersionPrecondition.entityTag(-1, "owner"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> VersionPrecondition.entityTag(1, "Owner"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> VersionPrecondition.condition("\"1\"", "a.b"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
