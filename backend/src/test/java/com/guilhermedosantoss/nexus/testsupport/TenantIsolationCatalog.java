package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Grant;
import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Policy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Lê o catálogo do PostgreSQL de um schema e relata toda relação que quebra as regras de base do
 * isolamento entre organizações ({@code ISO-02}).
 *
 * <p>Por que conferir o catálogo: a Row-Level Security só protege as tabelas a que é aplicada, e é
 * aplicada tabela a tabela, em changesets escritos por pessoas. Uma tabela criada sem {@code
 * FORCE}, uma política escrita sem {@code WITH CHECK}, uma concessão de {@code TRUNCATE} ou uma
 * view que roda com os privilégios da dona reabrem, cada uma em silêncio, o acesso entre
 * organizações, enquanto todo teste funcional continua passando. O teste de integração que roda
 * esta conferência no schema migrado transforma cada um desses erros numa falha do build, inclusive
 * para tabelas que ainda vão ser criadas.
 *
 * <p>As regras, uma por {@link Rule}, são a forma que toda tabela restrita à organização tem de
 * ter:
 *
 * <pre>{@code
 * create table <name> (tenant_id uuid not null, id uuid not null, ..., primary key (tenant_id, id));
 * alter table <name> enable row level security;
 * alter table <name> force row level security;
 * create policy <name>_tenant_isolation on <name> for all to nexus_app
 *   using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
 *   with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
 * grant select, insert, update, delete on <name> to nexus_app;
 * }</pre>
 *
 * <p>Uma relação sem a coluna {@code tenant_id} é global e tem de ser declarada assim por quem
 * chama; as tabelas globais são assunto de {@link GlobalTableCatalog} ({@code ISO-04}). A única
 * exceção é a raiz das organizações ({@link TenantRootDeclaration}, {@code ORG-01}): a tabela de
 * organizações, isolada pela mesma política canônica aplicada ao próprio {@code id} e conferida por
 * uma regra só dela. Fora a role de runtime, só duas espécies de role podem ter um privilégio ou
 * uma política numa tabela restrita à organização. A de consulta, para o que quem chama declara em
 * {@link ApprovedLookupAccess} ({@code ISO-03}): um {@code SELECT} por coluna numa coluna declarada
 * e uma política só de leitura numa tabela declarada. E as donas das funções do operador, para o
 * que está em {@link ApprovedOperatorAccess} ({@code GOV-35}, {@code GOV-39}). Qualquer outra coisa
 * para outra role é relatada. As próprias funções de consulta, e o acesso da role de consulta às
 * tabelas globais, são conferidos por {@link RestrictedLookupCatalog}.
 *
 * <p>Só apoio de teste; nunca é usado por código de produção. As tabelas do catálogo podem ser
 * lidas por qualquer role, então a conexão pode ser a da role de migrations.
 */
public final class TenantIsolationCatalog {

  public static final String RUNTIME_ROLE = PostgresTestDatabase.RUNTIME_ROLE;
  public static final String MIGRATION_ROLE = PostgresTestDatabase.MIGRATION_ROLE;

  /**
   * A expressão da política como o PostgreSQL 17 a guarda para {@code tenant_id =
   * nullif(current_setting('app.tenant_id', true), '')::uuid}. Comparar a forma guardada, e não o
   * texto de origem, torna a conferência independente de como um changeset formata a expressão.
   */
  public static final String CANONICAL_EXPRESSION =
      "(tenant_id = (NULLIF(current_setting('app.tenant_id'::text, true), ''::text))::uuid)";

  /**
   * A mesma expressão na raiz das organizações, cuja chave de isolamento é o próprio {@code id}.
   */
  public static final String TENANT_ROOT_EXPRESSION =
      "(id = (NULLIF(current_setting('app.tenant_id'::text, true), ''::text))::uuid)";

  /** Os únicos privilégios que a role de runtime pode ter numa tabela restrita à organização. */
  private static final Set<String> RUNTIME_PRIVILEGES =
      Set.of("SELECT", "INSERT", "UPDATE", "DELETE");

  private static final Set<String> INVOKER_OPTIONS =
      Set.of(
          "security_invoker=true",
          "security_invoker=on",
          "security_invoker=1",
          "security_invoker=yes");

  /** Registros do Liquibase: globais por natureza, e nunca legíveis pela role de runtime. */
  public static final Set<String> MIGRATION_BOOKKEEPING =
      Set.of("databasechangelog", "databasechangeloglock");

  private TenantIsolationCatalog() {}

  /** Uma regra quebrada numa relação. */
  public record Violation(String relation, Rule rule, String detail) {

    @Override
    public String toString() {
      return relation + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** As regras de base, uma a uma. Cada constante nomeia o vazamento que evita. */
  public enum Rule {
    /** Sem ela, as políticas são ignoradas, e toda linha de toda organização fica visível. */
    RLS_NOT_ENABLED,
    /** Sem ela, a role dona da tabela fica isenta das políticas. */
    RLS_NOT_FORCED,
    /** O dono consegue apagar ou reescrever políticas; só a role de migrations pode ser um. */
    OWNER_NOT_MIGRATION_ROLE,
    /** Uma linha sem organização é invisível para todas e não pertence a nenhuma. */
    TENANT_ID_NULLABLE,
    /** A política converte a configuração para uuid; outro tipo compara de outro jeito ou falha. */
    TENANT_ID_NOT_UUID,
    /**
     * Chaves compostas que começam pela organização tornam impossíveis as referências entre
     * organizações.
     */
    PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID,
    /**
     * Nenhuma política para a role de runtime quer dizer nenhum acesso, ou uma tabela desprotegida.
     */
    MISSING_TENANT_POLICY,
    /**
     * Uma política permissiva que alcança a role de runtime e não é exatamente a canônica.
     * Políticas permissivas são combinadas com OR, então uma só a mais amplia o que toda
     * organização consegue ver.
     */
    NON_CANONICAL_TENANT_POLICY,
    /**
     * Uma política de uma role que não é a de runtime, a não ser uma de leitura da role de consulta
     * declarada em {@link ApprovedLookupAccess}, ou uma das donas das funções do operador.
     */
    POLICY_FOR_UNEXPECTED_ROLE,
    /** TRUNCATE, TRIGGER, REFERENCES e MAINTAIN não são limitados pela Row-Level Security. */
    RUNTIME_PRIVILEGE_NOT_ALLOWED,
    /** O que é concedido a PUBLIC é concedido a toda role do cluster. */
    PRIVILEGE_GRANTED_TO_PUBLIC,
    /**
     * Um privilégio de uma role que não é a de runtime, a não ser uma leitura por coluna da role de
     * consulta declarada em {@link ApprovedLookupAccess}, ou o das donas das funções do operador.
     */
    PRIVILEGE_FOR_UNEXPECTED_ROLE,
    /** Uma filha tem de referenciar o pai por (tenant_id, id), nunca só por id. */
    FOREIGN_KEY_WITHOUT_TENANT_ID,
    /** Tabelas sem tenant_id têm de ser declaradas globais e protegidas nos próprios termos. */
    UNDECLARED_GLOBAL_TABLE,
    /** O histórico e os locks das migrations não são dados da aplicação. */
    RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING,
    /**
     * Uma view roda com os privilégios da dona, a não ser com security_invoker: a RLS é contornada.
     */
    VIEW_WITHOUT_SECURITY_INVOKER,
    /** Views materializadas e tabelas externas não podem ter Row-Level Security. */
    UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME,
    /** Uma função SECURITY DEFINER roda como a dona dela e pode ler todas as organizações. */
    SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME,
    /** A raiz das organizações declarada não existe: a declaração não descreve mais o schema. */
    TENANT_ROOT_MISSING,
    /**
     * A raiz das organizações também está declarada global: as globais respondem à própria
     * declaração, e dela nunca seria exigida a política da organização.
     */
    TENANT_ROOT_DECLARED_GLOBAL,
    /**
     * Uma raiz com uma coluna tenant_id leva o próprio identificador duas vezes; os dois podem
     * divergir.
     */
    TENANT_ROOT_WITH_TENANT_ID,
    /**
     * A chave da raiz das organizações não é exatamente um {@code id} uuid não nulo: a política
     * compara essa coluna, então qualquer outra coisa falha ou isola por algo que não é único.
     */
    TENANT_ROOT_KEY_NOT_ID
  }

  /** Toda violação em {@code schema}, sem nenhum acesso de consulta aprovado. */
  public static List<Violation> violations(
      Connection connection, String schema, Set<String> globalTables) throws SQLException {
    return violations(connection, schema, globalTables, ApprovedLookupAccess.NONE);
  }

  /** Toda violação em {@code schema}, para um schema sem raiz das organizações. */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess)
      throws SQLException {
    return violations(connection, schema, globalTables, lookupAccess, TenantRootDeclaration.NONE);
  }

  /**
   * Toda violação em {@code schema}.
   *
   * @param globalTables relações do schema sem {@code tenant_id} que são globais de propósito; as
   *     tabelas de registro das migrations são sempre aceitas como tais
   * @param lookupAccess as leituras por coluna e as políticas de leitura aprovadas da role de
   *     consulta; nada mais é aceito para essa role
   * @param tenantRoot a única tabela isolada pelo próprio {@code id}, ou {@link
   *     TenantRootDeclaration#NONE}
   */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      TenantRootDeclaration tenantRoot)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    boolean rootFound = false;
    for (Relation relation : relations(connection, schema)) {
      if (tenantRoot.declares(relation.name()) && isTable(relation)) {
        rootFound = true;
        checkTenantRoot(connection, relation, globalTables, lookupAccess, tenantRoot, violations);
        continue;
      }
      switch (relation.kind()) {
        case "r", "p" -> checkTable(connection, relation, globalTables, lookupAccess, violations);
        case "v" -> checkView(connection, relation, violations);
        default -> checkUnprotectable(connection, relation, violations);
      }
    }
    if (tenantRoot.isDeclared() && !rootFound) {
      violations.add(new Violation(tenantRoot.table(), Rule.TENANT_ROOT_MISSING, ""));
    }
    checkFunctions(connection, schema, violations);
    return violations;
  }

  private static boolean isTable(Relation relation) {
    return relation.kind().equals("r") || relation.kind().equals("p");
  }

  private record Relation(
      long oid,
      String name,
      String kind,
      boolean rlsEnabled,
      boolean rlsForced,
      String owner,
      List<String> options) {}

  private static void checkTable(
      Connection connection,
      Relation table,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    List<Grant> grants = CatalogReader.grants(connection, table.oid());
    if (!hasColumn(connection, table.oid(), "tenant_id")) {
      if (MIGRATION_BOOKKEEPING.contains(table.name())) {
        // As leituras aprovadas: as colunas da role de consulta por trás de
        // lookup.missing_changesets (GOV-36) e lookup.migration_lock_held (OBS-07). Nunca a role de
        // runtime, nunca mais nada.
        grants.stream()
            .filter(grant -> !grant.grantee().equals(table.owner()))
            .filter(grant -> !isApprovedLookupRead(table, grant, lookupAccess))
            .forEach(grant ->
                add(violations, table, Rule.RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING, grant));
      } else if (!globalTables.contains(table.name())) {
        add(violations, table, Rule.UNDECLARED_GLOBAL_TABLE, "");
      }
      return;
    }

    if (!table.rlsEnabled()) {
      add(violations, table, Rule.RLS_NOT_ENABLED, "");
    }
    if (!table.rlsForced()) {
      add(violations, table, Rule.RLS_NOT_FORCED, "");
    }
    if (!MIGRATION_ROLE.equals(table.owner())) {
      add(violations, table, Rule.OWNER_NOT_MIGRATION_ROLE, table.owner());
    }
    checkTenantColumn(connection, table, violations);
    checkPrimaryKey(connection, table, violations);
    checkPolicies(connection, table, CANONICAL_EXPRESSION, lookupAccess, violations);
    checkGrants(
        table,
        grants,
        grant -> RUNTIME_PRIVILEGES.contains(grant.privilege()),
        lookupAccess,
        violations);
    checkForeignKeys(connection, table, violations);
  }

  /**
   * A regra da raiz das organizações: toda proteção de uma tabela restrita à organização, com a
   * expressão canônica aplicada a {@code id}, uma chave que é exatamente {@code (id uuid not
   * null)}, nenhum {@code tenant_id} e os privilégios declarados da role de runtime, mais nada.
   */
  private static void checkTenantRoot(
      Connection connection,
      Relation table,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      TenantRootDeclaration tenantRoot,
      List<Violation> violations)
      throws SQLException {
    if (globalTables.contains(table.name())) {
      add(violations, table, Rule.TENANT_ROOT_DECLARED_GLOBAL, "");
    }
    if (!table.rlsEnabled()) {
      add(violations, table, Rule.RLS_NOT_ENABLED, "");
    }
    if (!table.rlsForced()) {
      add(violations, table, Rule.RLS_NOT_FORCED, "");
    }
    if (!MIGRATION_ROLE.equals(table.owner())) {
      add(violations, table, Rule.OWNER_NOT_MIGRATION_ROLE, table.owner());
    }
    if (hasColumn(connection, table.oid(), "tenant_id")) {
      add(violations, table, Rule.TENANT_ROOT_WITH_TENANT_ID, "");
    }
    String keyProblem = rootKeyProblem(connection, table);
    if (!keyProblem.isEmpty()) {
      add(violations, table, Rule.TENANT_ROOT_KEY_NOT_ID, keyProblem);
    }
    checkPolicies(connection, table, TENANT_ROOT_EXPRESSION, lookupAccess, violations);
    checkGrants(
        table,
        CatalogReader.grants(connection, table.oid()),
        grant -> tenantRoot.runtimeGrants().contains(runtimeGrant(grant)),
        lookupAccess,
        violations);
  }

  /**
   * Vazio quando a chave primária é exatamente {@code (id)}, um uuid não nulo; senão, o problema.
   */
  private static String rootKeyProblem(Connection connection, Relation table) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select array_to_string(array(
                     select a.attname
                       from unnest(i.indkey) with ordinality as k(attnum, position)
                       join pg_attribute a on a.attrelid = i.indrelid and a.attnum = k.attnum
                      order by k.position), ','),
                   (select format_type(a.atttypid, a.atttypmod)
                      from pg_attribute a
                     where a.attrelid = i.indrelid and a.attname = 'id' and not a.attisdropped)
              from pg_index i
             where i.indrelid = ? and i.indisprimary
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          return "no primary key";
        }
        if (!"id".equals(row.getString(1))) {
          return "primary key (" + row.getString(1) + ")";
        }
        // Uma coluna da chave primária é NOT NULL por definição, então só falta conferir o tipo.
        return "uuid".equals(row.getString(2)) ? "" : "id is " + row.getString(2);
      }
    }
  }

  /** {@code PRIVILEGE} ou {@code PRIVILEGE(column)}, a notação das declarações. */
  private static String runtimeGrant(Grant grant) {
    return grant.privilege() + (grant.column().isEmpty() ? "" : "(" + grant.column() + ")");
  }

  private static void checkTenantColumn(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select a.attnotnull, format_type(a.atttypid, a.atttypmod)
              from pg_attribute a
             where a.attrelid = ? and a.attname = 'tenant_id' and not a.attisdropped
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        if (!row.getBoolean(1)) {
          add(violations, table, Rule.TENANT_ID_NULLABLE, "");
        }
        if (!"uuid".equals(row.getString(2))) {
          add(violations, table, Rule.TENANT_ID_NOT_UUID, row.getString(2));
        }
      }
    }
  }

  private static void checkPrimaryKey(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select a.attname
              from pg_index i
              join pg_attribute a on a.attrelid = i.indrelid and a.attnum = i.indkey[0]
             where i.indrelid = ? and i.indisprimary
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        String leading = row.next() ? row.getString(1) : null;
        if (!"tenant_id".equals(leading)) {
          add(
              violations,
              table,
              Rule.PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID,
              leading == null ? "no primary key" : "leads with " + leading);
        }
      }
    }
  }

  /**
   * Toda política permissiva que alcança a role de runtime tem de ser a canônica, para todo
   * comando, e pelo menos uma tem de existir. Políticas restritivas só estreitam o acesso e são
   * aceitas. Uma que só alcança outras roles é relatada, a não ser que seja uma política de leitura
   * declarada da role de consulta ou uma declarada das donas das funções do operador; uma dessas
   * nunca alcança a role de runtime, então não amplia o que uma organização vê.
   */
  private static void checkPolicies(
      Connection connection,
      Relation table,
      String expectedExpression,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    List<Policy> policies = CatalogReader.policies(connection, table.oid());
    boolean canonicalFound = false;
    boolean nonCanonicalFound = false;
    for (Policy policy : policies) {
      boolean reachesRuntime =
          policy.roles().contains(RUNTIME_ROLE) || policy.roles().contains("public");
      boolean approvedLookupRead =
          lookupAccess.isApprovedReadPolicy(
              table.name(),
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check());
      if (approvedLookupRead) {
        continue;
      }
      // As donas das funções do operador (GOV-35, GOV-39): só as políticas declaradas delas, cada
      // uma amarrada à organização da transação.
      if (ApprovedOperatorAccess.allowsPolicy(
          table.name(),
          policy.command(),
          policy.permissive(),
          policy.roles(),
          policy.using(),
          policy.check())) {
        continue;
      }
      if (!reachesRuntime) {
        add(violations, table, Rule.POLICY_FOR_UNEXPECTED_ROLE, policy.name());
        continue;
      }
      if (!policy.permissive()) {
        continue;
      }
      boolean canonical =
          policy.roles().equals(List.of(RUNTIME_ROLE))
              && "*".equals(policy.command())
              && expectedExpression.equals(policy.using())
              && expectedExpression.equals(policy.check());
      if (canonical) {
        canonicalFound = true;
      } else {
        nonCanonicalFound = true;
        add(violations, table, Rule.NON_CANONICAL_TENANT_POLICY, describe(policy));
      }
    }
    // Só políticas restritivas negam tudo: é seguro, mas não são as regras de base, então ainda é
    // relatado.
    if (!canonicalFound && !nonCanonicalFound) {
      add(violations, table, Rule.MISSING_TENANT_POLICY, "");
    }
  }

  private static void checkGrants(
      Relation table,
      List<Grant> grants,
      Predicate<Grant> allowedForRuntime,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations) {
    for (Grant grant : grants) {
      if (grant.grantee().equals(table.owner())
          || isApprovedLookupRead(table, grant, lookupAccess)
          || ApprovedOperatorAccess.allowsGrant(
              grant.grantee(), table.name(), runtimeGrant(grant))) {
        continue;
      }
      if (grant.grantee().equals("public")) {
        add(violations, table, Rule.PRIVILEGE_GRANTED_TO_PUBLIC, grant.privilege());
      } else if (!grant.grantee().equals(RUNTIME_ROLE)) {
        add(violations, table, Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE, grant.toString());
      } else if (!allowedForRuntime.test(grant)) {
        add(violations, table, Rule.RUNTIME_PRIVILEGE_NOT_ALLOWED, runtimeGrant(grant));
      }
    }
  }

  /**
   * Só um SELECT por coluna numa coluna declarada; uma concessão na tabela inteira nunca é uma
   * leitura de consulta.
   */
  private static boolean isApprovedLookupRead(
      Relation table, Grant grant, ApprovedLookupAccess lookupAccess) {
    return grant.grantee().equals(PostgresTestDatabase.LOOKUP_ROLE)
        && grant.privilege().equals("SELECT")
        && !grant.column().isEmpty()
        && lookupAccess.allowsRead(table.name(), grant.column());
  }

  /**
   * Uma foreign key para outra tabela restrita à organização tem de ligar {@code tenant_id} a
   * {@code tenant_id}. As conferências referenciais rodam com os direitos da dona e ignoram a
   * Row-Level Security, então uma chave só em {@code id} deixaria uma filha da organização A
   * apontar para um pai da organização B.
   */
  private static void checkForeignKeys(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.conname,
                   c.confrelid,
                   exists (
                     select 1
                       from unnest(c.conkey, c.confkey) as pair(child_column, parent_column)
                       join pg_attribute child_attribute
                         on child_attribute.attrelid = c.conrelid
                        and child_attribute.attnum = pair.child_column
                       join pg_attribute parent_attribute
                         on parent_attribute.attrelid = c.confrelid
                        and parent_attribute.attnum = pair.parent_column
                      where child_attribute.attname = 'tenant_id'
                        and parent_attribute.attname = 'tenant_id') as pairs_tenant
              from pg_constraint c
             where c.conrelid = ? and c.contype = 'f'
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          if (hasColumn(connection, row.getLong(2), "tenant_id") && !row.getBoolean(3)) {
            add(violations, table, Rule.FOREIGN_KEY_WITHOUT_TENANT_ID, row.getString(1));
          }
        }
      }
    }
  }

  private static void checkView(Connection connection, Relation view, List<Violation> violations)
      throws SQLException {
    if (readableByRuntime(connection, view) && !runsAsInvoker(view)) {
      add(violations, view, Rule.VIEW_WITHOUT_SECURITY_INVOKER, "");
    }
  }

  /** O PostgreSQL guarda a opção como foi escrita; toda grafia de "true" que ele aceita conta. */
  private static boolean runsAsInvoker(Relation view) {
    return view.options().stream()
        .map(option -> option.toLowerCase(Locale.ROOT))
        .anyMatch(INVOKER_OPTIONS::contains);
  }

  private static void checkUnprotectable(
      Connection connection, Relation relation, List<Violation> violations) throws SQLException {
    if (readableByRuntime(connection, relation)) {
      add(violations, relation, Rule.UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME, relation.kind());
    }
  }

  private static void checkFunctions(
      Connection connection, String schema, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select p.oid::regprocedure::text
              from pg_proc p
              join pg_namespace n on n.oid = p.pronamespace
             where n.nspname = ?
               and p.prosecdef
               and has_function_privilege(?, p.oid, 'EXECUTE')
            """)) {
      statement.setString(1, schema);
      statement.setString(2, RUNTIME_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(
                  row.getString(1), Rule.SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME, ""));
        }
      }
    }
  }

  private static boolean readableByRuntime(Connection connection, Relation relation)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select has_table_privilege(?, ?::oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE')")) {
      statement.setString(1, RUNTIME_ROLE);
      statement.setLong(2, relation.oid());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getBoolean(1);
      }
    }
  }

  private static List<Relation> relations(Connection connection, String schema)
      throws SQLException {
    List<Relation> relations = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.oid, c.relname, c.relkind::text, c.relrowsecurity, c.relforcerowsecurity,
                   pg_get_userbyid(c.relowner), coalesce(c.reloptions, '{}')
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and c.relkind in ('r', 'p', 'v', 'm', 'f')
             order by c.relname
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          relations.add(
              new Relation(
                  row.getLong(1),
                  row.getString(2),
                  row.getString(3),
                  row.getBoolean(4),
                  row.getBoolean(5),
                  row.getString(6),
                  CatalogReader.strings(row.getArray(7))));
        }
      }
    }
    return relations;
  }

  private static boolean hasColumn(Connection connection, long relationOid, String column)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select 1 from pg_attribute where attrelid = ? and attname = ? and not attisdropped")) {
      statement.setLong(1, relationOid);
      statement.setString(2, column);
      try (ResultSet row = statement.executeQuery()) {
        return row.next();
      }
    }
  }

  private static String describe(Policy policy) {
    return "%s for %s to %s".formatted(policy.name(), policy.command(), policy.roles());
  }

  private static void add(List<Violation> violations, Relation relation, Rule rule, Object detail) {
    violations.add(new Violation(relation.name(), rule, String.valueOf(detail)));
  }
}
