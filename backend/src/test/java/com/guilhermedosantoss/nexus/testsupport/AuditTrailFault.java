package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Uma trilha de auditoria que recusa todo evento de uma organização enquanto um teste roda o corpo
 * dele: é o que prova que um procedimento do operador grava tudo ou nada. As outras organizações do
 * banco compartilhado não são afetadas.
 *
 * <p>O trigger e a função dele são texto fixo. A organização é citada numa tabela de controle e
 * ligada como parâmetro, então comando nenhum é montado a partir de um valor. A função é {@code
 * SECURITY DEFINER} porque a inserção roda como a role dona do procedimento, que não deve precisar
 * de privilégio nenhum nesta tabela de teste.
 */
public final class AuditTrailFault {

  /** O que a inserção recusada diz. */
  public static final String MESSAGE = "audit unavailable";

  private AuditTrailFault() {}

  /** O que um teste faz, e confere, enquanto a trilha recusa. */
  @FunctionalInterface
  public interface Body {
    void run() throws SQLException;
  }

  public static void during(TenantId tenant, Body body) throws SQLException {
    install(tenant);
    try {
      body.run();
    } finally {
      remove();
    }
  }

  private static void install(TenantId tenant) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute("create table public.test_audit_fault (tenant_id uuid primary key)");
      statement.execute(
          "create function public.test_audit_fault() returns trigger language plpgsql"
              + " security definer set search_path = pg_catalog as $$"
              + " begin if exists (select 1 from public.test_audit_fault f"
              + " where f.tenant_id = new.tenant_id) then raise exception 'audit unavailable';"
              + " end if; return new; end $$");
      statement.execute(
          "create trigger test_audit_fault before insert on public.audit_events"
              + " for each row execute function public.test_audit_fault()");
      try (PreparedStatement fault =
          admin.prepareStatement("insert into public.test_audit_fault (tenant_id) values (?)")) {
        fault.setObject(1, tenant.value());
        fault.executeUpdate();
      }
    }
  }

  private static void remove() throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute("drop trigger test_audit_fault on public.audit_events");
      statement.execute("drop function public.test_audit_fault()");
      statement.execute("drop table public.test_audit_fault");
    }
  }
}
