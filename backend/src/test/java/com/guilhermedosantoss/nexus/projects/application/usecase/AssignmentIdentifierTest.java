package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O identificador de uma participação na trilha (PRJ-05, PRJ-06): o que é escrito é aceito pelo
 * catálogo e lido de volta como a mesma pessoa; o que não é um par é um defeito, e não uma pessoa.
 */
class AssignmentIdentifierTest {

  @Test
  void whatIsWrittenIsReadBackAsTheSamePerson() {
    ProjectId project = ProjectId.generate();
    IdentityId member = new IdentityId(UUID.randomUUID());

    String identifier = AssignmentIdentifier.of(project, member);

    assertThat(AuditAction.PROJECT_MEMBER_ASSIGNED.requireIdentifier(identifier))
        .isEqualTo(project + ":" + member);
    assertThat(AssignmentIdentifier.member(identifier)).isEqualTo(member);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d",
        "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d:",
        "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d-2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a",
        "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d:alguém"
      })
  void whatIsNotAPairNamesNobody(String identifier) {
    assertThatThrownBy(() -> AssignmentIdentifier.member(identifier))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
