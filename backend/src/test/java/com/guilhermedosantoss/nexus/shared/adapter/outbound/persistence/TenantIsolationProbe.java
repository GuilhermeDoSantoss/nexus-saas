package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Tabela só de teste, protegida com a mesma forma de Row-Level Security das tabelas de negócio, e
 * os comandos que os testes da transação de tenant executam nela.
 *
 * <p>Testada só pelo valor de uma configuração da sessão, a fronteira da transação provaria pouco;
 * e uma tabela de negócio traria regras próprias para o meio do teste. Esta tabela faz os testes
 * observarem o que de fato importa: que linhas o banco deixa uma transação ver e gravar. Ela é
 * criada pela role de migrations, exatamente como faria um changeset, com {@code ENABLE} e {@code
 * FORCE} na segurança de linha, uma política restrita à role de runtime e concessões explícitas.
 *
 * <p>Ela nunca vai para produção: só existe no banco de teste. Os testes se isolam usando uma
 * organização nova a cada vez, nunca apagando linhas.
 */
final class TenantIsolationProbe {

  /**
   * A constraint única é adiada de propósito: uma duplicata só é percebida na confirmação, o que
   * deixa um teste fazer a própria confirmação falhar.
   */
  private static final List<String> SETUP_STATEMENTS =
      List.of(
          """
          create table if not exists tenant_isolation_probe (
            tenant_id uuid not null,
            id        uuid not null default gen_random_uuid(),
            note      text not null,
            primary key (tenant_id, id),
            constraint tenant_isolation_probe_note_unique
              unique (tenant_id, note) deferrable initially deferred
          )
          """,
          "alter table tenant_isolation_probe enable row level security",
          "alter table tenant_isolation_probe force row level security",
          "drop policy if exists tenant_isolation_probe_isolation on tenant_isolation_probe",
          """
          create policy tenant_isolation_probe_isolation on tenant_isolation_probe
            for all to nexus_app
            using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
            with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
          """,
          "grant select, insert, update, delete on tenant_isolation_probe to nexus_app");

  private TenantIsolationProbe() {}

  /** Cria a tabela como a role de migrations. Pode ser chamado por várias classes de teste. */
  static void createTable() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String sql : SETUP_STATEMENTS) {
        statement.execute(sql);
      }
    }
  }

  /**
   * Abre um pool que se conecta como a role de runtime, como faz a aplicação.
   *
   * <p>Um pool de uma conexão só força toda transação de um teste para a mesma conexão física, que
   * é o que torna "nada vaza pelo pool" observável. Também faz qualquer tentativa de usar uma
   * segunda conexão falhar depressa, em vez de passar despercebida.
   */
  static HikariDataSource runtimePool(String name, int size) {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    HikariConfig config = new HikariConfig();
    config.setPoolName(name);
    config.setJdbcUrl(database.jdbcUrl());
    config.setUsername(PostgresTestDatabase.RUNTIME_ROLE);
    config.setPassword(database.runtimePassword());
    config.setMaximumPoolSize(size);
    config.setMinimumIdle(size);
    // Curto de propósito: um teste que precisa de uma conexão que não pode ter tem de falhar, não
    // ficar pendurado.
    config.setConnectionTimeout(2_000);
    return new HikariDataSource(config);
  }

  /** Uma organização e um autor que nenhum outro teste usou. */
  static TenantContext newTenant() {
    return new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  }

  static void insert(JdbcClient jdbc, TenantId tenantId, String note) {
    jdbc.sql("insert into tenant_isolation_probe (tenant_id, note) values (?, ?)")
        .param(tenantId.value())
        .param(note)
        .update();
  }

  /**
   * As anotações que o banco deixa a transação atual ver. Não há filtro de organização no comando,
   * de propósito: o resultado mostra o que a Row-Level Security sozinha deixa passar.
   */
  static List<String> visibleNotes(JdbcClient jdbc) {
    return jdbc.sql("select note from tenant_isolation_probe order by note")
        .query(String.class)
        .list();
  }

  /**
   * As organizações donas das linhas que a transação atual consegue ver, de novo sem filtro nenhum.
   */
  static List<UUID> visibleTenants(JdbcClient jdbc) {
    return jdbc.sql("select distinct tenant_id from tenant_isolation_probe")
        .query(UUID.class)
        .list();
  }

  /**
   * A organização a que a expressão da política chega na conexão atual, ou {@code null} quando
   * nenhuma está definida. É com este valor que a Row-Level Security compara as linhas.
   */
  static UUID policyTenant(JdbcClient jdbc) {
    return (UUID)
        jdbc.sql("select nullif(current_setting('app.tenant_id', true), '')::uuid as tenant")
            .query()
            .singleRow()
            .get("tenant");
  }

  /** Identificador do processo do servidor por trás da conexão atual: um por sessão física. */
  static int backendPid(JdbcClient jdbc) {
    return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
  }
}
