package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O que cada forma de {@code If-Match} quer dizer ({@code API-04}), conferido com a RFC 9110,
 * seções 13.1.1 (curinga, listas, comparação forte), 5.3 (linhas repetidas são uma lista), 5.6.1.2
 * (elementos vazios, uma quantidade razoável) e 8.8.3 (sintaxe da entity-tag). O adaptador nunca
 * recusa: ele só monta a condição que o caso de uso avalia.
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

  /** Uma lista é HTTP válido: toda tag forte desta variante é uma versão aceita. */
  @Test
  void aListAcceptsEachVersionItNames() {
    assertThat(VersionPrecondition.condition("\"3.owner\", \"5.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L, 5L)));
    // Linhas repetidas do cabeçalho chegam unidas por vírgula, com ou sem espaço.
    assertThat(VersionPrecondition.condition("\"3.owner\",\"5.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L, 5L)));
    // Elementos vazios são ignorados (RFC 9110, seção 5.6.1.2).
    assertThat(VersionPrecondition.condition(" , \"3.owner\" ,, ", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(3L)));
  }

  /**
   * Tags válidas que nunca podem corresponder não contribuem com nada: as fracas (comparação
   * forte), as de outra variante (a representação de outro papel), as sem a variante (emitidas
   * antes de ela existir) e as fortes cujo valor não é uma versão que esta API emite.
   */
  @Test
  void tagsThatCannotMatchAcceptNothing() {
    assertThat(
            VersionPrecondition.condition(
                "W/\"3.owner\", \"3.admin\", \"3\", \"-1.owner\", \"abc.owner\", \"\","
                    + " \"1234567890123456789.owner\", \"a,b\"",
                "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    // Um valor vazio, ou só com elementos vazios, é uma lista vazia (RFC 9110, seção 5.6.1.2):
    // válida, e não corresponde a nada.
    assertThat(VersionPrecondition.condition("", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    assertThat(VersionPrecondition.condition(" , , ", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of()));
    // Misturada com uma que corresponde, só essa conta.
    assertThat(VersionPrecondition.condition("W/\"3.owner\", \"4.owner\"", "owner"))
        .isEqualTo(VersionCondition.anyOf(Set.of(4L)));
  }

  /** Nem {@code *} nem uma lista de entity-tags, ou {@code *} dentro de uma lista. */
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

  /** Uma vírgula entre aspas pertence à tag, não à lista. */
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
