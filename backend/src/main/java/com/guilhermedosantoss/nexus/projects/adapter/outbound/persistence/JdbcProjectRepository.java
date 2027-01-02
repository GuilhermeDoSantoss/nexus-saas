package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ProjectRepository} e o {@link ProjectRevisions} sobre {@code projects} e {@code
 * project_members}.
 *
 * <p>A inserção só nomeia as colunas que a role de runtime pode gravar: situação, versão e datas
 * são os valores padrão das colunas, então um projeto nasce ACTIVE na versão 0 com a hora do banco,
 * e o RETURNING as lê de volta (a role só lê essas colunas). O Row-Level Security recusa uma linha
 * de uma organização que não é a da transação, e as chaves estrangeiras compostas recusam quem cria
 * ou participa sem ter membership nela. As violações de constraint seguem sem mudança: são
 * defeitos, nunca resultados de negócio.
 *
 * <p><b>Revisões.</b> {@link #lockForChange} pega a linha do projeto {@code FOR UPDATE OF p} com um
 * {@code lock_timeout} local da transação (uma espera além dele é passageira, nunca uma recusa de
 * negócio) e lê no mesmo comando a participação de quem muda. {@link #revise} só grava o nome e a
 * descrição e compara a versão lida: o trigger {@code projects_stamp_revision} avança a versão e a
 * data da mudança, então a aplicação nunca grava nenhuma das duas. {@link #archive} só grava a
 * situação, também comparando a versão; {@code projects_stamp_archive} carimba quando e recusa
 * qualquer volta.
 */
@Component
final class JdbcProjectRepository implements ProjectRepository, ProjectRevisions {

  static final String LOCK_TIMEOUT = "5s";

  // SET LOCAL: o limite dura até o fim desta transação e nunca vaza para a conexão do pool.
  private static final String BOUND_LOCK_WAIT = "set local lock_timeout = '" + LOCK_TIMEOUT + "'";

  private static final String LOCKED_PROJECT =
      "select "
          + ProjectRows.COLUMNS
          + ", p.created_by"
          + ", exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id and pm.project_id = p.id"
          + " and pm.identity_id = :changer) as changer_assigned"
          + " from public.projects p where p.tenant_id = :tenantId and p.id = :id";

  private static final String LOCK_FOR_CHANGE = LOCKED_PROJECT + " for update of p";

  // FOR SHARE: outros que gravam tarefas do projeto passam; uma mudança ou um arquivamento do
  // projeto, que o travam para atualização, esperam, e este espera por um em andamento (TSK-02).
  private static final String LOCK_AGAINST_ARCHIVE = LOCKED_PROJECT + " for share of p";

  private static final String REVISE =
      """
      update public.projects
         set name = :name, description = :description
       where tenant_id = :tenantId and id = :id and version = :version
      returning version, updated_at
      """;

  // Só a situação é gravada; archived_at, version e updated_at são dos triggers.
  private static final String ARCHIVE =
      """
      update public.projects
         set status = 'ARCHIVED'
       where tenant_id = :tenantId and id = :id and version = :version and status = 'ACTIVE'
      returning version, updated_at
      """;

  private static final String INSERT =
      """
      insert into public.projects (tenant_id, id, name, description, created_by)
      values (:tenantId, :id, :name, :description, :createdBy)
      returning status, version, created_at
      """;

  private static final String ASSIGN_MEMBER =
      """
      insert into public.project_members (tenant_id, project_id, identity_id)
      values (:tenantId, :projectId, :identityId)
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Stored add(Project project) {
    guard.requireActive(project.tenantId());
    return jdbc.sql(INSERT)
        .param("tenantId", project.tenantId().value())
        .param("id", project.id().value())
        .param("name", project.name().value())
        .param("description", project.description().map(ProjectDescription::value).orElse(null))
        .param("createdBy", project.createdBy().value())
        .query((row, number) ->
            new Stored(
                ProjectRows.status(row.getString("status")),
                row.getLong("version"),
                ProjectRows.instant(row, "created_at")))
        .single();
  }

  @Override
  public void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member) {
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(member, "member");
    guard.requireActive(tenantId);
    jdbc.sql(ASSIGN_MEMBER)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("identityId", member.value())
        .update();
  }

  @Override
  public Optional<LockedProject> lockForChange(
      TenantId tenantId, ProjectId projectId, IdentityId changer) {
    return lock(LOCK_FOR_CHANGE, tenantId, projectId, changer);
  }

  @Override
  public Optional<LockedProject> lockAgainstArchive(
      TenantId tenantId, ProjectId projectId, IdentityId writer) {
    return lock(LOCK_AGAINST_ARCHIVE, tenantId, projectId, writer);
  }

  private Optional<LockedProject> lock(
      String statement, TenantId tenantId, ProjectId projectId, IdentityId changer) {
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(changer, "changer");
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(statement)
          .param("tenantId", tenantId.value())
          .param("id", projectId.value())
          .param("changer", changer.value())
          .query((row, number) ->
              new LockedProject(
                  Project.stored(
                      tenantId,
                      new ProjectId(row.getObject("id", UUID.class)),
                      new ProjectName(row.getString("name")),
                      Optional.ofNullable(row.getString("description"))
                          .map(ProjectDescription::new),
                      ProjectRows.status(row.getString("status")),
                      new IdentityId(row.getObject("created_by", UUID.class))),
                  row.getLong("version"),
                  ProjectRows.instant(row, "created_at"),
                  ProjectRows.instant(row, "updated_at"),
                  row.getBoolean("changer_assigned")))
          .optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "The project");
    }
  }

  @Override
  public Optional<Revision> revise(Project revised, long readVersion) {
    Objects.requireNonNull(revised, "revised");
    guard.requireActive(revised.tenantId());
    return jdbc.sql(REVISE)
        .param("tenantId", revised.tenantId().value())
        .param("id", revised.id().value())
        .param("name", revised.name().value())
        .param("description", revised.description().map(ProjectDescription::value).orElse(null))
        .param("version", readVersion)
        .query((row, number) ->
            new Revision(row.getLong("version"), ProjectRows.instant(row, "updated_at")))
        .optional();
  }

  @Override
  public Optional<Revision> archive(Project archived, long readVersion) {
    Objects.requireNonNull(archived, "archived");
    guard.requireActive(archived.tenantId());
    return jdbc.sql(ARCHIVE)
        .param("tenantId", archived.tenantId().value())
        .param("id", archived.id().value())
        .param("version", readVersion)
        .query((row, number) ->
            new Revision(row.getLong("version"), ProjectRows.instant(row, "updated_at")))
        .optional();
  }
}
