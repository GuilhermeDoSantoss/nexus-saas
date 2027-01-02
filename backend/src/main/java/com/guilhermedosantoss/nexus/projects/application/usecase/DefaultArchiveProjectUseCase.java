package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link ArchiveProjectUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: a matriz de permissões com o fato mais favorável ({@code
 *       PROJECT_ARCHIVE} num projeto de que se participa). MEMBER e VIEWER não arquivam projeto
 *       nenhum e são recusados aqui com {@code 403}, a mesma resposta para qualquer identificador.
 *   <li>Numa transação de tenant de escrita, na ordem global de locks da ADR-006: o contador de uso
 *       da organização ({@link LockProjectQuotaUseCase}), depois a linha do projeto com a
 *       participação de quem chama, depois a membership de quem chama ({@link
 *       ProjectChangeAuthority}). Segurar o contador desde o começo põe em fila o arquivamento e a
 *       criação na mesma organização, então uma criação no limite do plano e um arquivamento nunca
 *       veem um estado pela metade.
 *   <li>A precondição, depois da autorização (RFC 9110, seção 13.2.1): ausente ou {@code *}: {@code
 *       428}; inválida: {@code 400}; uma versão que ela não aceita: {@code 412}. É a mesma
 *       avaliação de toda outra mudança ({@code API-04}): um cliente que arquivou, perdeu a
 *       resposta e repete com a tag antiga recebe {@code 412}, lê o projeto e o vê arquivado.
 *   <li>Um projeto já arquivado termina aqui (UC-PRJ-06, A1): nada é gravado, nenhuma vaga é
 *       devolvida duas vezes, nenhum evento é registrado.
 *   <li>A situação é gravada com a versão recém-lida e aceita; o banco carimba quando e avança a
 *       versão uma vez.
 *   <li>Exatamente uma vaga é devolvida ({@link ReleaseProjectSlotUseCase}); o contador nunca fica
 *       abaixo de zero.
 *   <li>O evento de auditoria {@code project.archived}, por último. Qualquer falha desfaz a
 *       transação inteira: o projeto continua ativo, e a vaga, ocupada.
 * </ol>
 */
public final class DefaultArchiveProjectUseCase implements ArchiveProjectUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final LockProjectQuotaUseCase lockQuota;
  private final ReleaseProjectSlotUseCase releaseSlot;
  private final ProjectRevisions revisions;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  public DefaultArchiveProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProjectQuotaUseCase lockQuota,
      ReleaseProjectSlotUseCase releaseSlot,
      ProjectRevisions revisions,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.lockQuota = Objects.requireNonNull(lockQuota, "lockQuota");
    this.releaseSlot = Objects.requireNonNull(releaseSlot, "releaseSlot");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public void execute(ArchiveProjectCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.PROJECT_ARCHIVE, ResourceFacts.project(true));
    TenantContext context = command.access().context();
    transactions.execute(
        context,
        () -> {
          lockQuota.execute(context);
          LockedProject locked =
              revisions
                  .lockForChange(context.tenantId(), command.projectId(), context.identityId())
                  .orElseThrow(ProjectNotFoundException::new);
          authority.requireStillAllowed(
              context, locked.changerAssigned(), Permission.PROJECT_ARCHIVE);
          command.condition().requireMatch(locked.version(), StaleProjectVersionException::new);
          Optional<Project> archived = locked.project().archive();
          if (archived.isEmpty()) {
            return null;
          }
          revisions
              .archive(archived.get(), locked.version())
              .orElseThrow(StaleProjectVersionException::new);
          releaseSlot.execute(context);
          audit.execute(
              new AuditRecord(
                  context, AuditAction.PROJECT_ARCHIVED, command.projectId().toString()));
          return null;
        });
  }
}
