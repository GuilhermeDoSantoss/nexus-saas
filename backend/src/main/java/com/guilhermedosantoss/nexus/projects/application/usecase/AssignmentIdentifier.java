package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.UUID;

/**
 * O identificador de uma participação na trilha de auditoria: {@code <projeto>:<identidade>}. Uma
 * participação não tem identificador próprio, então o par a nomeia, no formato {@code UUID_PAIR} do
 * catálogo ({@code AuditAction.IdentifierFormat}): 73 caracteres dos 128 que a coluna aceita.
 *
 * <p>Escrever e ler o par ficam juntos aqui de propósito: o histórico do projeto (PRJ-06) lê o que
 * as três operações de participação (PRJ-05) escreveram, e uma mudança em um só dos lados mostraria
 * a pessoa errada.
 */
final class AssignmentIdentifier {

  private static final int MEMBER_STARTS_AT = 37;

  private AssignmentIdentifier() {}

  static String of(ProjectId project, IdentityId member) {
    return project + ":" + member;
  }

  /**
   * A pessoa que o identificador nomeia.
   *
   * @throws IllegalArgumentException se o texto não é um par; o catálogo da auditoria só deixa
   *     gravar o par nestas ações, então seria um defeito, e nunca um dado a ignorar
   */
  static IdentityId member(String identifier) {
    if (identifier.length() <= MEMBER_STARTS_AT || identifier.charAt(MEMBER_STARTS_AT - 1) != ':') {
      throw new IllegalArgumentException("not a project member identifier");
    }
    return new IdentityId(UUID.fromString(identifier.substring(MEMBER_STARTS_AT)));
  }
}
