package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.Revision;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link UpdateProjectUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: a matriz de permissões com o fato mais favorável ({@code
 *       PROJECT_UPDATE} num projeto de que se participa). Um papel que não pode mudar projeto
 *       nenhum (MEMBER, VIEWER) é recusado aqui com {@code 403}, a mesma resposta para qualquer
 *       identificador, então ela não revela nada. Os campos enviados são validados pelos objetos de
 *       valor do domínio.
 *   <li>Numa transação de tenant de escrita, na ordem global de locks da ADR-006: a linha do
 *       projeto é travada, junto com o fato da participação de quem chama; depois a membership de
 *       quem chama é travada ({@link LockMembershipRoleUseCase}), e a matriz decide de novo com o
 *       papel que ela tem agora. Revogada durante a requisição: {@code 404 tenant.not_found}. Sem
 *       permissão para ler o projeto (um MANAGER que não participa dele): {@code 404
 *       project.not_found}, como se ele não existisse. Pode ler e não pode mudar: {@code 403}. Nem
 *       o papel nem a participação podem mudar até esta transação terminar.
 *   <li>Um projeto arquivado recusa qualquer mudança ({@code 409 project.archived}).
 *   <li>A precondição, só agora, depois da permissão e da membership (RFC 9110, seção 13.2.1):
 *       ausente ou {@code *}: {@code 428}; inválida: {@code 400}; uma versão que ela não aceita:
 *       {@code 412}. Uma edição que não muda nada termina aqui: sem versão e sem evento.
 *   <li>A atualização compara a versão recém-lida e aceita ({@code where version = :read}); o banco
 *       avança a versão e a data da mudança. É este comando, e não a leitura antes dele, que
 *       garante que nenhuma mudança se perde em silêncio.
 *   <li>O evento de auditoria {@code project.updated}, por último; ele nomeia o projeto, nunca o
 *       nome ou a descrição, antigos ou novos. Qualquer falha desfaz a transação inteira, a revisão
 *       incluída.
 * </ol>
 *
 * <p>A quota do plano nunca entra nisto: rever um projeto não muda quantos estão ativos.
 */
public final class DefaultUpdateProjectUseCase implements UpdateProjectUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions revisions;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  public DefaultUpdateProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public ProjectDetails execute(UpdateProjectCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.PROJECT_UPDATE, ResourceFacts.project(true));
    Optional<ProjectName> name = requestedName(command.name());
    FieldChange<ProjectDescription> description = requestedDescription(command.description());
    TenantContext context = access.context();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              revisions
                  .lockForChange(context.tenantId(), command.projectId(), context.identityId())
                  .orElseThrow(ProjectNotFoundException::new);
          authority.requireStillAllowed(
              context, locked.changerAssigned(), Permission.PROJECT_UPDATE);
          Project stored = locked.project();
          Optional<Project> revised =
              stored.revise(
                  name.orElse(stored.name()),
                  description.requested()
                      ? Optional.ofNullable(description.value())
                      : stored.description());
          command.condition().requireMatch(locked.version(), StaleProjectVersionException::new);
          if (revised.isEmpty()) {
            return details(stored, locked.version(), locked);
          }
          Revision revision =
              revisions
                  .revise(revised.get(), locked.version())
                  .orElseThrow(StaleProjectVersionException::new);
          audit.execute(
              new AuditRecord(context, AuditAction.PROJECT_UPDATED, stored.id().toString()));
          return new ProjectDetails(
              stored.id(),
              revised.get().name().value(),
              revised.get().description().map(ProjectDescription::value),
              stored.status(),
              revision.version(),
              locked.createdAt(),
              revision.updatedAt());
        });
  }

  // Um nome enviado tem de ser válido: null, em branco ou inválido, todos respondem
  // project.invalid_name.
  private static Optional<ProjectName> requestedName(FieldChange<String> change) {
    return change.requested() ? Optional.of(ProjectName.of(change.value())) : Optional.empty();
  }

  // Uma descrição enviada substitui a gravada; null ou em branco a retira (um null pedido), como na
  // criação, em que uma descrição em branco é descrição nenhuma.
  private static FieldChange<ProjectDescription> requestedDescription(FieldChange<String> change) {
    return change.requested()
        ? FieldChange.to(ProjectDescription.of(change.value()).orElse(null))
        : FieldChange.keep();
  }

  private static ProjectDetails details(Project project, long version, LockedProject locked) {
    return new ProjectDetails(
        project.id(),
        project.name().value(),
        project.description().map(ProjectDescription::value),
        project.status(),
        version,
        locked.createdAt(),
        locked.updatedAt());
  }
}
