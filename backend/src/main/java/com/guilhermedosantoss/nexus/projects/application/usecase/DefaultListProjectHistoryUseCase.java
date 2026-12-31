package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ProjectTrailQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ReadProjectTrailUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectHistoryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry.Person;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries.VisibleProject;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Implementação padrão de {@link ListProjectHistoryUseCase}.
 *
 * <p><b>Ordem, e por quê.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão, a matriz com o fato mais favorável ({@code PROJECT_READ_HISTORY}
 *       em um projeto de que a pessoa participa). MEMBER e VIEWER não leem histórico nenhum: {@code
 *       403}, a mesma resposta para qualquer identificador, então ela não revela nada.
 *   <li>Em uma transação de tenant só de leitura, o projeto com a participação de quem lê, e a
 *       matriz de novo com esse fato. Projeto inexistente, de outra organização ou de que o MANAGER
 *       não participa: {@code 404 project.not_found}, a mesma resposta nos três casos.
 *   <li>A página da trilha ({@link ReadProjectTrailUseCase}) e um só lote com os nomes atuais de
 *       todas as pessoas dela, autores e participantes ({@link MemberDisplayNames}).
 * </ol>
 *
 * <p>São três consultas de negócio, qualquer que seja o tamanho da página: nenhuma por evento.
 *
 * <p>O histórico é a trilha de auditoria lida por projeto, e não uma segunda estrutura: cada evento
 * já é gravado na transação da mudança que descreve, então o que aparece aqui aconteceu e o que foi
 * desfeito não aparece. Um projeto arquivado continua com o seu.
 */
public final class DefaultListProjectHistoryUseCase implements ListProjectHistoryUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectQueries queries;
  private final ReadProjectTrailUseCase trail;
  private final MemberDisplayNames names;

  public DefaultListProjectHistoryUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectQueries queries,
      ReadProjectTrailUseCase trail,
      MemberDisplayNames names) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.queries = Objects.requireNonNull(queries, "queries");
    this.trail = Objects.requireNonNull(trail, "trail");
    this.names = Objects.requireNonNull(names, "names");
  }

  @Override
  public KeysetSlice<ProjectHistoryEntry> execute(ListProjectHistoryQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PROJECT_READ_HISTORY, ResourceFacts.project(true));
    TenantContext context = query.access().context();
    return transactions.read(
        context,
        () -> {
          VisibleProject found =
              queries
                  .find(context.tenantId(), query.projectId(), context.identityId())
                  .orElseThrow(ProjectNotFoundException::new);
          if (!guard
              .decide(
                  query.access(),
                  Permission.PROJECT_READ_HISTORY,
                  ResourceFacts.project(found.readerAssigned()))
              .allowed()) {
            throw new ProjectNotFoundException();
          }
          KeysetSlice<AuditEntry> page =
              trail.execute(
                  new ProjectTrailQuery(
                      context.tenantId(), query.projectId().value(), query.page()));
          return new KeysetSlice<>(named(context.tenantId(), page.items()), page.hasNext());
        });
  }

  private List<ProjectHistoryEntry> named(TenantId tenantId, List<AuditEntry> events) {
    Map<IdentityId, String> current =
        names.currentNamesOf(
            tenantId,
            events.stream()
                .flatMap(event -> Stream.concat(event.actor().stream(), member(event).stream()))
                .distinct()
                .toList());
    return events.stream()
        .map(event ->
            new ProjectHistoryEntry(
                event.id(),
                event.occurredAt(),
                event.action(),
                event.actorKind(),
                event.actor().map(identity -> person(identity, current)),
                member(event).map(identity -> person(identity, current))))
        .toList();
  }

  private static Person person(IdentityId identity, Map<IdentityId, String> current) {
    return new Person(identity, Optional.ofNullable(current.get(identity)));
  }

  // Só os eventos de participação nomeiam uma segunda pessoa; nos outros o recurso é o projeto.
  private static Optional<IdentityId> member(AuditEntry event) {
    return AuditAction.PROJECT_MEMBER_ASSIGNED.resourceType().equals(event.resourceType())
        ? Optional.of(AssignmentIdentifier.member(event.resourceId()))
        : Optional.empty();
  }
}
