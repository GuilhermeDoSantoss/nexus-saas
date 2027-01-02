package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Grant;
import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Policy;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration.RuntimePolicy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cobra de toda tabela global declarada a {@link GlobalTableDeclaration} dela ({@code ISO-04}).
 *
 * <p>O que protege: uma tabela global é o único lugar em que a Row-Level Security não pode recorrer
 * à organização: o que a role de runtime pode ler ali, pode ler de todos os clientes. A conferência
 * de isolamento só aceita uma tabela dessas porque ela é declarada; esta torna a declaração
 * obrigatória, regra por regra (uma {@link Rule} cada): a tabela existe, está sob {@code ENABLE} e
 * {@code FORCE} na Row-Level Security, pertence à role de migrations e concede à role de runtime
 * exatamente os privilégios declarados, por exatamente as políticas declaradas. As leituras da role
 * de consulta só são aceitas como declaradas em {@link ApprovedLookupAccess}; as roles com exceção
 * própria e nominal são a que grava o nome de exibição e as donas das funções do operador; nenhuma
 * outra, nem PUBLIC, pode ter coisa alguma.
 *
 * <p>Só apoio de teste. As tabelas do catálogo podem ser lidas por qualquer role.
 */
public final class GlobalTableCatalog {

  private GlobalTableCatalog() {}

  /** Uma regra quebrada numa tabela declarada. */
  public record Violation(String table, Rule rule, String detail) {

    @Override
    public String toString() {
      return table + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** A declaração, regra por regra. Cada constante nomeia a exposição que evita. */
  public enum Rule {
    /** Uma tabela declarada que não existe: a declaração não descreve mais o schema. */
    GLOBAL_TABLE_MISSING,
    /** Sem ela, qualquer concessão expõe todas as linhas: política nenhuma é avaliada. */
    GLOBAL_TABLE_RLS_NOT_ENABLED,
    /** Sem ela, o dono lê e grava todas as linhas sem política nenhuma. */
    GLOBAL_TABLE_RLS_NOT_FORCED,
    /** O dono consegue apagar as políticas; só a role de migrations pode ser um. */
    GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE,
    /**
     * Um privilégio que ninguém declarou: uma leitura das linhas de todos os clientes, uma escrita
     * ou PUBLIC.
     */
    GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED,
    /**
     * Uma política que ninguém declarou: entre políticas permissivas, uma a mais é mais uma porta
     * de entrada.
     */
    GLOBAL_TABLE_POLICY_NOT_DECLARED,
    /** Declarado, mas não aplicado: o modelo de acesso documentado não é o verdadeiro. */
    GLOBAL_TABLE_DECLARED_ACCESS_MISSING,
    /**
     * Uma declaração que deixa a role de runtime ler uma tabela global que não é o catálogo de
     * planos: o que ela lê ali, lê de todos os clientes. Declarar não torna isso permitido
     * (ADR-014: a leitura do catálogo é uma exceção nominal, não uma forma a reaproveitar).
     */
    GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL
  }

  /**
   * Toda violação das declarações, em {@code schema}.
   *
   * @param declared as tabelas globais do schema e o que a role de runtime pode fazer com cada uma
   * @param lookupAccess as leituras aprovadas da role de consulta; conferidas por inteiro por
   *     {@link RestrictedLookupCatalog}, aceitas aqui
   */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Map<String, GlobalTableDeclaration> declared,
      ApprovedLookupAccess lookupAccess)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    for (Map.Entry<String, GlobalTableDeclaration> entry : declared.entrySet()) {
      checkTable(connection, schema, entry.getKey(), entry.getValue(), lookupAccess, violations);
    }
    return violations;
  }

  private static void checkTable(
      Connection connection,
      String schema,
      String table,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.oid, c.relrowsecurity, c.relforcerowsecurity, pg_get_userbyid(c.relowner)
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and c.relname = ? and c.relkind in ('r', 'p')
            """)) {
      statement.setString(1, schema);
      statement.setString(2, table);
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_MISSING, ""));
          return;
        }
        long oid = row.getLong(1);
        if (!row.getBoolean(2)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RLS_NOT_ENABLED, ""));
        }
        if (!row.getBoolean(3)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RLS_NOT_FORCED, ""));
        }
        String owner = row.getString(4);
        if (!PostgresTestDatabase.MIGRATION_ROLE.equals(owner)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE, owner));
        }
        if (declaresRuntimeRead(declaration)
            && !GlobalTableDeclaration.NOMINAL_CATALOG_READ.equals(table)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL, ""));
        }
        checkGrants(connection, table, oid, owner, declaration, lookupAccess, violations);
        checkPolicies(connection, table, oid, declaration, lookupAccess, violations);
      }
    }
  }

  /**
   * Se a declaração dá alguma leitura à role de runtime: uma concessão de SELECT ou uma política de
   * leitura.
   */
  private static boolean declaresRuntimeRead(GlobalTableDeclaration declaration) {
    return declaration.runtimeGrants().stream().anyMatch(grant -> grant.startsWith("SELECT"))
        || declaration.runtimePolicies().stream()
            .anyMatch(policy -> policy.command().equals("r") || policy.command().equals("*"));
  }

  private static void checkGrants(
      Connection connection,
      String table,
      long oid,
      String owner,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    Set<String> granted = new HashSet<>();
    Set<String> writerGranted = new HashSet<>();
    for (Grant grant : CatalogReader.grants(connection, oid)) {
      if (grant.grantee().equals(owner)) {
        continue;
      }
      boolean approvedLookupRead =
          grant.grantee().equals(PostgresTestDatabase.LOOKUP_ROLE)
              && grant.privilege().equals("SELECT")
              && !grant.column().isEmpty()
              && lookupAccess.allowsRead(table, grant.column());
      if (approvedLookupRead) {
        continue;
      }
      String privilege =
          grant.privilege() + (grant.column().isEmpty() ? "" : "(" + grant.column() + ")");
      // As donas das funções do operador (GOV-35, GOV-39) leem o cadastro de operadores; os
      // privilégios exatos delas são declarados em ApprovedOperatorAccess.
      if (ApprovedOperatorAccess.allowsGrant(grant.grantee(), table, privilege)) {
        continue;
      }
      if (grant.grantee().equals(PostgresTestDatabase.RUNTIME_ROLE)
          && declaration.runtimeGrants().contains(privilege)) {
        granted.add(privilege);
      } else if (grant.grantee().equals(PostgresTestDatabase.PROFILE_WRITER_ROLE)
          && declaration.writerGrants().contains(privilege)) {
        writerGranted.add(privilege);
      } else {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED, grant.toString()));
      }
    }
    for (String privilege : declaration.runtimeGrants()) {
      if (!granted.contains(privilege)) {
        violations.add(new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, privilege));
      }
    }
    for (String privilege : declaration.writerGrants()) {
      if (!writerGranted.contains(privilege)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, "writer " + privilege));
      }
    }
  }

  private static void checkPolicies(
      Connection connection,
      String table,
      long oid,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    Set<RuntimePolicy> present = new HashSet<>();
    Set<RuntimePolicy> writerPresent = new HashSet<>();
    for (Policy policy : CatalogReader.policies(connection, oid)) {
      boolean approvedLookupRead =
          lookupAccess.isApprovedReadPolicy(
              table,
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check());
      if (approvedLookupRead
          || ApprovedOperatorAccess.allowsPolicy(
              table,
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check())) {
        continue;
      }
      RuntimePolicy shape = new RuntimePolicy(policy.command(), policy.using(), policy.check());
      boolean declaredRuntimePolicy =
          policy.permissive()
              && policy.roles().equals(List.of(PostgresTestDatabase.RUNTIME_ROLE))
              && declaration.runtimePolicies().contains(shape);
      // A role que grava o nome de exibição (ADR-015) é a única outra que uma tabela global pode
      // citar, e só com as políticas exatas que a declaração dela lista.
      boolean declaredWriterPolicy =
          policy.permissive()
              && policy.roles().equals(List.of(PostgresTestDatabase.PROFILE_WRITER_ROLE))
              && declaration.writerPolicies().contains(shape);
      if (declaredRuntimePolicy) {
        present.add(shape);
      } else if (declaredWriterPolicy) {
        writerPresent.add(shape);
      } else {
        violations.add(
            new Violation(
                table,
                Rule.GLOBAL_TABLE_POLICY_NOT_DECLARED,
                "%s for %s to %s using %s check %s"
                    .formatted(
                        policy.name(),
                        policy.command(),
                        policy.roles(),
                        policy.using(),
                        policy.check())));
      }
    }
    for (RuntimePolicy policy : declaration.runtimePolicies()) {
      if (!present.contains(policy)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, policy.toString()));
      }
    }
    for (RuntimePolicy policy : declaration.writerPolicies()) {
      if (!writerPresent.contains(policy)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, "writer " + policy));
      }
    }
  }
}
