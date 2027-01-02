package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Estados de projeto gravados diretamente como o superusuário, só em testes, para um teste partir
 * deles sem percorrer as operações que levariam até lá.
 *
 * <ul>
 *   <li>Uma participação: a visibilidade de MANAGER, MEMBER e VIEWER é testada com participações
 *       gravadas aqui; a administração de participantes ({@code PRJ-05}) tem testes próprios.
 *   <li>Um arquivamento: a recusa de mudanças num projeto arquivado é testada com uma situação
 *       gravada aqui; o arquivamento em si ({@code PRJ-04}) tem testes próprios.
 *   <li>Projetos com instante de criação escolhido deixam testar a ordem e a paginação por chave em
 *       empates e em posições conhecidas, que o relógio do banco nunca produz sob encomenda.
 * </ul>
 *
 * <p>Só {@link #counted} toca no contador de uso; os outros projetos servem à visibilidade, não à
 * quota. Nenhuma destas escritas está ao alcance da role de runtime.
 */
public final class ProjectFixture {

  private ProjectFixture() {}

  /** Um novo projeto ativo de {@code tenant}, criado por {@code creator} em {@code createdAt}. */
  public static ProjectId project(
      TenantId tenant, IdentityId creator, String name, Instant createdAt) throws SQLException {
    ProjectId id = ProjectId.generate();
    update(
        "insert into public.projects (tenant_id, id, name, created_by, created_at, updated_at)"
            + " values (?, ?, ?, ?, ?, ?)",
        tenant.value(),
        id.value(),
        name,
        creator.value(),
        Timestamp.from(createdAt),
        Timestamp.from(createdAt));
    return id;
  }

  /**
   * Um novo projeto ativo que também ocupa a vaga dele na quota, como se tivesse passado pela
   * criação real: o contador de uso sobe um com ele. Para testes que liberam vagas.
   */
  public static ProjectId counted(TenantId tenant, IdentityId creator, String name)
      throws SQLException {
    ProjectId id = project(tenant, creator, name, Instant.now());
    update(
        "update public.usage set active_projects = active_projects + 1 where tenant_id = ?",
        tenant.value());
    return id;
  }

  /** Grava que {@code member} participa do projeto. */
  public static void assign(TenantId tenant, ProjectId project, IdentityId member)
      throws SQLException {
    update(
        "insert into public.project_members (tenant_id, project_id, identity_id) values (?, ?, ?)",
        tenant.value(),
        project.value(),
        member.value());
  }

  /** Tira {@code member} do projeto. */
  public static void unassign(TenantId tenant, ProjectId project, IdentityId member)
      throws SQLException {
    update(
        "delete from public.project_members"
            + " where tenant_id = ? and project_id = ? and identity_id = ?",
        tenant.value(),
        project.value(),
        member.value());
  }

  /** Arquiva o projeto sem tocar no contador, ao contrário do arquivamento real. */
  public static void archive(TenantId tenant, ProjectId project) throws SQLException {
    update(
        "update public.projects set status = 'ARCHIVED', archived_at = now()"
            + " where tenant_id = ? and id = ?",
        tenant.value(),
        project.value());
  }

  /** A versão gravada do projeto. */
  public static long version(TenantId tenant, ProjectId project) throws SQLException {
    return number(
        "select version from public.projects where tenant_id = ? and id = ?",
        tenant.value(),
        project.value());
  }

  /** {@code name|description|version|status} como gravados; descrição {@code -} quando ausente. */
  public static String stored(TenantId tenant, ProjectId project) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select name || '|' || coalesce(description, '-') || '|' || version || '|'"
                    + " || status from public.projects where tenant_id = ? and id = ?")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, project.value());
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as("project stored").isTrue();
        return rows.getString(1);
      }
    }
  }

  /** Eventos de auditoria que citam {@code project} com {@code action}. */
  public static long audited(TenantId tenant, ProjectId project, String action)
      throws SQLException {
    return number(
        "select count(*) from public.audit_events"
            + " where tenant_id = ? and action = ? and resource_id = ?",
        tenant.value(),
        action,
        project.toString());
  }

  /** Um identificador aleatório que não é de projeto nenhum. */
  public static ProjectId unknown() {
    return new ProjectId(UUID.randomUUID());
  }

  private static void update(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
    }
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as(sql).isTrue();
        return rows.getLong(1);
      }
    }
  }
}
