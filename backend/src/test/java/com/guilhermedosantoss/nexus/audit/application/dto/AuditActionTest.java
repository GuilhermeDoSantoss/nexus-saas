package com.guilhermedosantoss.nexus.audit.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction.IdentifierFormat;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditShapes;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O catálogo de ações da auditoria (AUD-04): toda entrada cabe nas formas fechadas da trilha, os
 * códigos são únicos, e as formas de identificador aceitam UUIDs gerados e recusam tudo o que
 * poderia levar dado pessoal ou secreto, sem repetir no erro o valor recusado.
 */
class AuditActionTest {

  private static final String ID = "3f2b8c1e-4d5a-4b6c-9e7f-0a1b2c3d4e5f";

  @ParameterizedTest
  @EnumSource(AuditAction.class)
  void everyEntryFitsTheShapesTheTrailStores(AuditAction action) {
    assertThat(AuditShapes.isAction(action.code())).as(action.code()).isTrue();
    assertThat(AuditShapes.isResourceType(action.resourceType())).as(action.code()).isTrue();
    // O tipo de recurso nomeia o aggregate a que a ação pertence: project.member_* é sobre um
    // project_member, nunca sobre outra coisa.
    assertThat(action.resourceType())
        .startsWith(action.code().substring(0, action.code().indexOf('.')));
    assertThat(AuditAction.ofCode(action.code())).contains(action);
  }

  @Test
  void codesAreUniqueAndOnlyTheRoleChangeCarriesRoles() {
    assertThat(Arrays.stream(AuditAction.values()).map(AuditAction::code)).doesNotHaveDuplicates();
    assertThat(Arrays.stream(AuditAction.values()).filter(AuditAction::carriesRoles))
        .containsExactly(AuditAction.MEMBERSHIP_ROLE_CHANGED);
    assertThat(AuditAction.ofCode("organization.deleted")).isEmpty();
  }

  /** Nos dois sentidos: tudo o que se chama de pagamento é financeiro, e nada mais é. */
  @ParameterizedTest
  @EnumSource(AuditAction.class)
  void theEventsOfAPaymentAreTheFinancialOnes(AuditAction action) {
    assertThat(action.financial()).isEqualTo(action.name().startsWith("PAYMENT_"));
  }

  @Test
  void identifierShapesAcceptGeneratedIdentifiers() {
    String uuid = UUID.randomUUID().toString();
    assertThat(IdentifierFormat.UUID.accepts(uuid)).isTrue();
    assertThat(IdentifierFormat.UUID_PAIR.accepts(uuid + ":" + UUID.randomUUID())).isTrue();
    assertThat(IdentifierFormat.UUID.accepts(uuid + ":" + uuid)).isFalse();
    assertThat(IdentifierFormat.UUID_PAIR.accepts(uuid)).isFalse();
    assertThat(IdentifierFormat.UUID.accepts(null)).isFalse();
  }

  /**
   * O que nunca pode virar identificador de recurso: e-mail, nomes, tokens e JWTs, números de
   * cartão e de documento, texto livre e outras grafias de um UUID (uma grafia só por recurso).
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "ana@example.com",
        "Ana Souza",
        "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJhbmEifQ.c2lnbmF0dXJl",
        "Bearer abc.def",
        "kq3J9vX2mN8pL5rT7wY1zB4cF6hD0gS2aE9uI3oQ8xV",
        "4111111111111111",
        "4111-1111-1111-1111",
        "123.456.789-09",
        "senha=Segredo#2026",
        "3F2B8C1E-4D5A-4B6C-9E7F-0A1B2C3D4E5F",
        "{3f2b8c1e-4d5a-4b6c-9e7f-0a1b2c3d4e5f}",
        " 3f2b8c1e-4d5a-4b6c-9e7f-0a1b2c3d4e5f",
        "q",
        ""
      })
  void sensitiveOrFreeValuesAreRefusedWithoutBeingRepeated(String value) {
    for (AuditAction action : AuditAction.values()) {
      assertThatThrownBy(() -> action.requireIdentifier(value))
          .as("%s with %s", action, value)
          .isInstanceOf(IllegalArgumentException.class)
          .satisfies(refusal -> {
            if (!value.isBlank()) {
              assertThat(refusal.getMessage()).doesNotContain(value);
            }
          });
    }
  }

  @Test
  void anIdentifierOfTheRightShapeIsReturnedUnchanged() {
    assertThat(AuditAction.TASK_CREATED.requireIdentifier(ID)).isEqualTo(ID);
    assertThat(AuditAction.PROJECT_MEMBER_ASSIGNED.requireIdentifier(ID + ":" + ID))
        .isEqualTo(ID + ":" + ID);
    assertThat(List.of(AuditAction.PROJECT_MEMBER_ASSIGNED, AuditAction.PROJECT_MEMBER_UNASSIGNED))
        .allMatch(action -> action.identifierFormat() == IdentifierFormat.UUID_PAIR);
  }
}
