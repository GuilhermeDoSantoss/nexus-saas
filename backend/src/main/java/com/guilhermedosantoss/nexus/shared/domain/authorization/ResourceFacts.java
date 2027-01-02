package com.guilhermedosantoss.nexus.shared.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * O que um caso de uso conferiu sobre o recurso a que uma ação se dirige, para as células
 * condicionais da matriz de permissões ({@code ACC-01}).
 *
 * <p>O caso de uso informa fatos, nunca conclusões: "este membro participa do projeto", "o papel
 * atual do alvo é ADMIN". A matriz os transforma numa decisão, então a regra ("um MANAGER só altera
 * os projetos de que participa", "um ADMIN nunca age sobre um OWNER") vive num lugar só. Cada fato
 * tem de vir do banco, lido na transação de tenant da operação; nunca da requisição.
 *
 * <p>Um fato desconhecido está ausente, e um fato ausente nunca atende a uma condição: pedir uma
 * permissão condicional com {@link #none()} é negado. É isso que impede uma concessão condicional
 * de virar incondicional por omissão.
 */
public final class ResourceFacts {

  private static final ResourceFacts NONE = new ResourceFacts(null, null, null, null);

  private final Boolean assignedToProject;
  private final Boolean responsibleForTask;
  private final TenantRole targetRole;
  private final TenantRole grantedRole;

  private ResourceFacts(
      Boolean assignedToProject,
      Boolean responsibleForTask,
      TenantRole targetRole,
      TenantRole grantedRole) {
    this.assignedToProject = assignedToProject;
    this.responsibleForTask = responsibleForTask;
    this.targetRole = targetRole;
    this.grantedRole = grantedRole;
  }

  /** Nenhum fato sobre o recurso: só basta para ações que nenhum papel recebe sob condição. */
  public static ResourceFacts none() {
    return NONE;
  }

  /** Um projeto, e se o membro que age participa dele. */
  public static ResourceFacts project(boolean assignedToProject) {
    return new ResourceFacts(assignedToProject, null, null, null);
  }

  /** Uma tarefa, se o membro que age participa do projeto dela e se ele é o responsável por ela. */
  public static ResourceFacts task(boolean assignedToProject, boolean responsibleForTask) {
    return new ResourceFacts(assignedToProject, responsibleForTask, null, null);
  }

  /** Um membro sobre quem se age, pelo papel atual dele. */
  public static ResourceFacts member(TenantRole targetRole) {
    return new ResourceFacts(null, null, Objects.requireNonNull(targetRole, "targetRole"), null);
  }

  /** Uma troca de papel: o papel atual do membro e o que ele receberia. */
  public static ResourceFacts roleChange(TenantRole targetRole, TenantRole grantedRole) {
    return new ResourceFacts(
        null,
        null,
        Objects.requireNonNull(targetRole, "targetRole"),
        Objects.requireNonNull(grantedRole, "grantedRole"));
  }

  /** Um convite, pelo papel que ele concede. */
  public static ResourceFacts invitation(TenantRole grantedRole) {
    return new ResourceFacts(null, null, null, Objects.requireNonNull(grantedRole, "grantedRole"));
  }

  public Optional<Boolean> assignedToProject() {
    return Optional.ofNullable(assignedToProject);
  }

  public Optional<Boolean> responsibleForTask() {
    return Optional.ofNullable(responsibleForTask);
  }

  public Optional<TenantRole> targetRole() {
    return Optional.ofNullable(targetRole);
  }

  public Optional<TenantRole> grantedRole() {
    return Optional.ofNullable(grantedRole);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof ResourceFacts that
        && Objects.equals(assignedToProject, that.assignedToProject)
        && Objects.equals(responsibleForTask, that.responsibleForTask)
        && targetRole == that.targetRole
        && grantedRole == that.grantedRole;
  }

  @Override
  public int hashCode() {
    return Objects.hash(assignedToProject, responsibleForTask, targetRole, grantedRole);
  }

  @Override
  public String toString() {
    return "ResourceFacts[assignedToProject="
        + assignedToProject
        + ", responsibleForTask="
        + responsibleForTask
        + ", targetRole="
        + targetRole
        + ", grantedRole="
        + grantedRole
        + "]";
  }
}
