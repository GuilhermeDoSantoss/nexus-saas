package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Optional;

/**
 * Transforma a resposta da matriz de permissões para {@code PROJECT_READ} no alcance de uma lista
 * (PRJ-02).
 *
 * <p>A matriz é consultada, nunca reescrita: um papel que pode ler um projeto de que não participa
 * lê a organização inteira; um papel que só pode ler com o fato da participação lê os projetos de
 * que participa; qualquer outro não lê nada. Nenhum nome de papel aparece aqui ou no SQL, então uma
 * mudança da matriz (um papel novo, uma condição retirada) muda a lista sem tocar este módulo.
 */
final class ProjectReadScopes {

  private ProjectReadScopes() {}

  /** O alcance de {@code access}, ou vazio quando a matriz não o deixa ler projeto nenhum. */
  static Optional<ProjectReadScope> of(PermissionGuard guard, TenantAccess access) {
    if (guard.decide(access, Permission.PROJECT_READ, ResourceFacts.project(false)).allowed()) {
      return Optional.of(ProjectReadScope.ORGANIZATION);
    }
    if (guard.decide(access, Permission.PROJECT_READ, ResourceFacts.project(true)).allowed()) {
      return Optional.of(ProjectReadScope.ASSIGNED);
    }
    return Optional.empty();
  }
}
