package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ProjectAssignments} sobre {@code project_members} (PRJ-05), com a role de runtime.
 *
 * <p>Todo comando nomeia a organização e roda sob a política de Row-Level Security dela: uma linha
 * de outra organização não é vista nem gravada, sejam quais forem os identificadores. As chaves
 * estrangeiras compostas recusam uma participação num projeto ou com uma membership de outra
 * organização, mesmo que quem chama passe uma. A gravação é {@code ON CONFLICT DO NOTHING} na chave
 * primária, então colocar a mesma pessoa duas vezes é uma linha só, também sob concorrência. A
 * página segue a chave primária, (organização, projeto, identidade), lida na ordem do índice, sem
 * ordenação.
 */
@Component
final class JdbcProjectAssignments implements ProjectAssignments {

  private static final String ASSIGN =
      """
      insert into public.project_members (tenant_id, project_id, identity_id)
      values (:tenantId, :projectId, :identityId)
      on conflict on constraint project_members_pkey do nothing
      returning tenant_id
      """;

  private static final String UNASSIGN =
      """
      delete from public.project_members
       where tenant_id = :tenantId and project_id = :projectId and identity_id = :identityId
      returning tenant_id
      """;

  // Servido por project_members_by_identity (tenant_id, identity_id); a ordem torna a auditoria
  // estável.
  private static final String UNASSIGN_EVERYWHERE =
      """
      with removed as (
        delete from public.project_members
         where tenant_id = :tenantId and identity_id = :identityId
        returning project_id
      )
      select project_id from removed order by project_id
      """;

  private static final String IS_PARTICIPANT =
      """
      select exists (
        select 1 from public.project_members
         where tenant_id = :tenantId and project_id = :projectId and identity_id = :identityId)
      """;

  private static final String FIRST_PAGE =
      """
      select identity_id, assigned_at
        from public.project_members
       where tenant_id = :tenantId and project_id = :projectId
       order by identity_id
       limit :rows
      """;

  private static final String NEXT_PAGE =
      """
      select identity_id, assigned_at
        from public.project_members
       where tenant_id = :tenantId and project_id = :projectId and identity_id > :after
       order by identity_id
       limit :rows
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectAssignments(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member) {
    guard.requireActive(tenantId);
    return !jdbc.sql(ASSIGN)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("identityId", member.value())
        .query(UUID.class)
        .list()
        .isEmpty();
  }

  @Override
  public boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member) {
    guard.requireActive(tenantId);
    return !jdbc.sql(UNASSIGN)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("identityId", member.value())
        .query(UUID.class)
        .list()
        .isEmpty();
  }

  @Override
  public List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member) {
    guard.requireActive(tenantId);
    return jdbc
        .sql(UNASSIGN_EVERYWHERE)
        .param("tenantId", tenantId.value())
        .param("identityId", member.value())
        .query(UUID.class)
        .list()
        .stream()
        .map(ProjectId::new)
        .toList();
  }

  @Override
  public boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member) {
    guard.requireActive(tenantId);
    return jdbc.sql(IS_PARTICIPANT)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("identityId", member.value())
        .query(Boolean.class)
        .single();
  }

  @Override
  public List<ProjectMember> members(
      TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page) {
    guard.requireActive(tenantId);
    JdbcClient.StatementSpec statement =
        page.after()
            .map(after -> jdbc.sql(NEXT_PAGE).param("after", after.value()))
            .orElseGet(() -> jdbc.sql(FIRST_PAGE));
    return statement
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("rows", page.rowsToRead())
        .query((row, number) ->
            new ProjectMember(
                new IdentityId(row.getObject("identity_id", UUID.class)),
                ProjectRows.instant(row, "assigned_at")))
        .list();
  }
}
