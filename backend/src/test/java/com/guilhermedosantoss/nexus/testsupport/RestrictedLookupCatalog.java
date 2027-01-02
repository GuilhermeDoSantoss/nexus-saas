package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lê o catálogo do PostgreSQL e relata toda forma pela qual as consultas restritas poderiam deixar
 * de ser restritas ({@code ISO-03}, ADR-013).
 *
 * <p>O que protege: as consultas que rodam antes de existir um contexto de organização são funções
 * {@code SECURITY DEFINER} que pertencem a {@code nexus_lookup}, uma role que lê através das
 * organizações. A segurança delas repousa em propriedades que ninguém vê num teste funcional: a
 * quem pertencem, quem pode executá-las, com que {@code search_path} rodam, se conseguem gravar ou
 * rodar SQL dinâmico, que colunas a role de consulta pode ler e se essa role consegue criar alguma
 * coisa. Um changeset que erra uma delas mantém todo teste funcional verde. Esta conferência faz
 * disso uma falha do build.
 *
 * <p>O modelo aprovado, regra por regra (uma {@link Rule} cada):
 *
 * <ul>
 *   <li>o schema de consulta existe, pertence à role de migrations, só concede {@code USAGE} às
 *       roles que executam uma função aprovada e só contém funções;
 *   <li>toda função dele é declarada em {@link ApprovedLookupAccess} com a assinatura e o resultado
 *       exatos, pertence à role de consulta, roda como {@code SECURITY DEFINER} com {@code
 *       search_path = pg_catalog, pg_temp}, é uma função SQL simples {@code STABLE STRICT} (sem
 *       linguagem procedural, portanto sem SQL dinâmico; não volátil, então um comando que muda
 *       dados escrito no corpo dela é recusado; STABLE sozinho não a torna só de leitura, veja a
 *       regra abaixo) e só pode ser executada pelo executor declarado: a role de runtime, a não ser
 *       que a declaração cite outra;
 *   <li>a role de consulta só lê colunas declaradas de tabelas declaradas, por políticas só de
 *       leitura, não é dona de nada além das funções aprovadas e não consegue criar nada em lugar
 *       nenhum.
 * </ul>
 *
 * <p>Os atributos e as participações das roles são preparados pela infraestrutura, que changeset
 * nenhum consegue alterar (a role de migrations não tem {@code CREATEROLE} nem {@code ADMIN} em
 * role nenhuma); são conferidos diretamente em {@code DatabaseFoundationIntegrationTest} e {@code
 * RestrictedLookupPrivilegesIntegrationTest}.
 *
 * <p>Só apoio de teste. As tabelas do catálogo podem ser lidas por qualquer role, então a conexão
 * pode ser a da role de migrations; pode também ser uma dentro de uma transação não confirmada, que
 * é como os exemplos provam regras do banco inteiro sem deixar nada para trás.
 */
public final class RestrictedLookupCatalog {

  public static final String LOOKUP_ROLE = PostgresTestDatabase.LOOKUP_ROLE;
  public static final String MIGRATION_ROLE = PostgresTestDatabase.MIGRATION_ROLE;

  /**
   * {@code pg_temp} por último: quando ele não é listado, o PostgreSQL o procura primeiro para
   * relações, e uma tabela temporária poderia se passar por uma verdadeira (reproduzido no roteiro
   * da ADR-013, experimento 10).
   */
  public static final String PINNED_SEARCH_PATH = "search_path=pg_catalog, pg_temp";

  /** O sujeito das regras que valem para o banco inteiro. */
  public static final String DATABASE = "database";

  private RestrictedLookupCatalog() {}

  /** Uma regra quebrada num sujeito (schema, assinatura de função, relação ou o banco). */
  public record Violation(String subject, Rule rule, String detail) {

    @Override
    public String toString() {
      return subject + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** O modelo aprovado, regra por regra. Cada constante nomeia a ampliação que evita. */
  public enum Rule {
    /**
     * Sem o schema, as consultas não têm onde ficar, ou acabam ao lado das tabelas das
     * organizações.
     */
    LOOKUP_SCHEMA_MISSING,
    /** Só a role de migrations pode ser a dona, para só as migrations mudarem o que ele contém. */
    LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE,
    /**
     * Qualquer coisa além de USAGE para um executor declarado: CREATE deixaria uma role acrescentar
     * funções.
     */
    LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED,
    /** Uma tabela ou view aqui guardaria dados fora das conferências de isolamento. */
    RELATION_IN_LOOKUP_SCHEMA,
    /**
     * Uma função que ninguém revisou, rodando com as leituras da role de consulta, que atravessam
     * organizações.
     */
    LOOKUP_FUNCTION_NOT_APPROVED,
    /** A função aprovada agora devolve mais do que foi revisado. */
    LOOKUP_FUNCTION_RESULT_NOT_APPROVED,
    /**
     * Pertence a outra role: à de migrations, não veria nada sob FORCE (ou tentaria alguém a tirar
     * o FORCE); à de runtime, poderia ser alterada em runtime.
     */
    LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE,
    /**
     * Com os direitos de quem chama: a função vê o que quem chama vê, então não é consulta nenhuma.
     */
    LOOKUP_FUNCTION_NOT_SECURITY_DEFINER,
    /** Sem o caminho fixado, uma relação ou função temporária pode sequestrar o corpo. */
    LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED,
    /**
     * Uma linguagem procedural consegue montar e rodar texto SQL; uma procedure consegue controlar
     * transações.
     */
    LOOKUP_FUNCTION_NOT_PLAIN_SQL,
    /**
     * Uma função volátil é planejada como uma que pode mudar o banco. STABLE é uma promessa mais
     * estreita, mas não garante só leitura: o PostgreSQL recusa um INSERT, UPDATE ou DELETE escrito
     * no corpo de uma função SQL não volátil, mas essa função ainda pode chamar uma volátil que
     * grava, ou {@code set_config}. O que mantém uma consulta só de leitura são os privilégios da
     * role de consulta (só SELECT por coluna, nenhum EXECUTE em algo que grave), provados por
     * {@code privilegesNotVolatilityKeepALookupFromWriting}.
     */
    LOOKUP_FUNCTION_VOLATILE,
    /** STRICT faz um argumento NULL não devolver nada, em vez de corresponder a qualquer coisa. */
    LOOKUP_FUNCTION_NOT_STRICT,
    /** EXECUTE para PUBLIC ou outra role, ou não exatamente para o executor declarado. */
    LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED,
    /**
     * Uma concessão na tabela inteira, uma coluna não declarada ou qualquer privilégio que não seja
     * SELECT.
     */
    LOOKUP_READ_NOT_APPROVED,
    /** Uma política da role de consulta que não tem a forma declarada, só de leitura. */
    LOOKUP_POLICY_NOT_APPROVED,
    /** Um dono consegue alterar o que lhe pertence, desligar a Row-Level Security ou apagar. */
    LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT,
    /** CREATE num schema ou no banco, ou TEMPORARY, deixa a role acrescentar objetos. */
    LOOKUP_ROLE_CAN_CREATE
  }

  /**
   * Toda violação do modelo aprovado de consultas.
   *
   * @param lookupSchema schema que guarda as funções de consulta
   * @param dataSchema schema das tabelas que as consultas leem
   * @param approved as funções e leituras aprovadas; nada mais é aceito
   */
  public static List<Violation> violations(
      Connection connection, String lookupSchema, String dataSchema, ApprovedLookupAccess approved)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    checkLookupSchema(connection, lookupSchema, approved, violations);
    checkRelationsIn(connection, lookupSchema, violations);
    checkFunctions(connection, lookupSchema, approved, violations);
    checkReads(connection, dataSchema, approved, violations);
    checkPolicies(connection, dataSchema, approved, violations);
    checkOwnership(connection, List.of(lookupSchema, dataSchema), approved, violations);
    checkCreatePrivileges(connection, List.of(lookupSchema, dataSchema), violations);
    return violations;
  }

  private static void checkLookupSchema(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    // Num schema, uma ACL NULL quer dizer os valores padrão: só o dono. acldefault torna isso
    // explícito, em vez de ler NULL como "nada concedido" por acidente.
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select pg_get_userbyid(n.nspowner),
                   array(select (case when a.grantee = 0 then 'public'
                                      else pg_get_userbyid(a.grantee) end)
                                || ' ' || a.privilege_type
                           from aclexplode(coalesce(n.nspacl, acldefault('n', n.nspowner))) a
                          where a.grantee <> n.nspowner
                          order by 1)
              from pg_namespace n
             where n.nspname = ?
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          violations.add(new Violation(schema, Rule.LOOKUP_SCHEMA_MISSING, ""));
          return;
        }
        if (!MIGRATION_ROLE.equals(row.getString(1))) {
          violations.add(
              new Violation(
                  schema, Rule.LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE, row.getString(1)));
        }
        for (String entry : strings(row.getArray(2))) {
          boolean usage = entry.endsWith(" USAGE");
          if (!usage || !approved.mayUseTheSchema(entry.substring(0, entry.indexOf(' ')))) {
            violations.add(new Violation(schema, Rule.LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED, entry));
          }
        }
      }
    }
  }

  private static void checkRelationsIn(
      Connection connection, String schema, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, c.relkind::text
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ?
             order by 1
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(row.getString(1), Rule.RELATION_IN_LOOKUP_SCHEMA, row.getString(2)));
        }
      }
    }
  }

  private static void checkFunctions(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    // Numa função, um proacl NULL quer dizer os valores padrão, que incluem EXECUTE para PUBLIC.
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname || '.' || p.proname || '(' || oidvectortypes(p.proargtypes) || ')',
                   coalesce(pg_get_function_result(p.oid), ''),
                   pg_get_userbyid(p.proowner),
                   p.prosecdef,
                   coalesce(p.proconfig, '{}'),
                   l.lanname,
                   p.prokind::text,
                   p.provolatile::text,
                   p.proisstrict,
                   array(select (case when a.grantee = 0 then 'public'
                                      else pg_get_userbyid(a.grantee) end)
                                || ' ' || a.privilege_type
                           from aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a
                          where a.grantee <> p.proowner
                          order by 1)
              from pg_proc p
              join pg_namespace n on n.oid = p.pronamespace
              join pg_language l on l.oid = p.prolang
             where n.nspname = ?
             order by 1
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          checkFunction(
              new Function(
                  row.getString(1),
                  row.getString(2),
                  row.getString(3),
                  row.getBoolean(4),
                  strings(row.getArray(5)),
                  row.getString(6),
                  row.getString(7),
                  row.getString(8),
                  row.getBoolean(9),
                  strings(row.getArray(10))),
              approved,
              violations);
        }
      }
    }
  }

  private record Function(
      String signature,
      String result,
      String owner,
      boolean securityDefiner,
      List<String> config,
      String language,
      String kind,
      String volatility,
      boolean strict,
      List<String> acl) {}

  /**
   * Toda propriedade é conferida até numa função não aprovada, para a revisão do relatório mostrar
   * de uma vez tudo o que está errado nela.
   */
  private static void checkFunction(
      Function function, ApprovedLookupAccess approved, List<Violation> violations) {
    String signature = function.signature();
    String approvedResult = approved.functions().get(signature);
    if (approvedResult == null) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_APPROVED, ""));
    } else if (!approvedResult.equals(function.result())) {
      violations.add(
          new Violation(signature, Rule.LOOKUP_FUNCTION_RESULT_NOT_APPROVED, function.result()));
    }
    if (!LOOKUP_ROLE.equals(function.owner())) {
      violations.add(
          new Violation(
              signature, Rule.LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE, function.owner()));
    }
    if (!function.securityDefiner()) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_SECURITY_DEFINER, ""));
    }
    if (!function.config().equals(List.of(PINNED_SEARCH_PATH))) {
      violations.add(
          new Violation(
              signature,
              Rule.LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED,
              String.valueOf(function.config())));
    }
    if (!"sql".equals(function.language()) || !"f".equals(function.kind())) {
      violations.add(
          new Violation(
              signature,
              Rule.LOOKUP_FUNCTION_NOT_PLAIN_SQL,
              function.language() + " " + function.kind()));
    }
    if ("v".equals(function.volatility())) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_VOLATILE, ""));
    }
    if (!function.strict()) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_STRICT, ""));
    }
    if (!function.acl().equals(List.of(approved.executorOf(signature) + " EXECUTE"))) {
      violations.add(
          new Violation(
              signature, Rule.LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED, String.valueOf(function.acl())));
    }
  }

  /** As concessões na tabela e por coluna à role de consulta, em toda relação do schema. */
  private static void checkReads(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, acl.privilege_type, ''
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace,
                   aclexplode(c.relacl) acl
             where n.nspname = ? and acl.grantee = to_regrole(?)
            union all
            select c.relname, acl.privilege_type, a.attname
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
              join pg_attribute a on a.attrelid = c.oid and not a.attisdropped,
                   aclexplode(a.attacl) acl
             where n.nspname = ? and acl.grantee = to_regrole(?)
             order by 1, 3, 2
            """)) {
      statement.setString(1, schema);
      statement.setString(2, LOOKUP_ROLE);
      statement.setString(3, schema);
      statement.setString(4, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          String table = row.getString(1);
          String privilege = row.getString(2);
          String column = row.getString(3);
          boolean approvedRead =
              "SELECT".equals(privilege) && !column.isEmpty() && approved.allowsRead(table, column);
          if (!approvedRead) {
            violations.add(
                new Violation(
                    table,
                    Rule.LOOKUP_READ_NOT_APPROVED,
                    privilege + (column.isEmpty() ? " (whole table)" : " (" + column + ")")));
          }
        }
      }
    }
  }

  /** As políticas que citam a role de consulta. As de PUBLIC são da conferência de isolamento. */
  private static void checkPolicies(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, p.polname, p.polcmd::text, p.polpermissive,
                   pg_get_expr(p.polqual, p.polrelid), pg_get_expr(p.polwithcheck, p.polrelid),
                   array(select (case when r = 0 then 'public' else pg_get_userbyid(r) end)
                           from unnest(p.polroles) r
                          order by 1)
              from pg_policy p
              join pg_class c on c.oid = p.polrelid
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and to_regrole(?) = any (p.polroles)
             order by 1, 2
            """)) {
      statement.setString(1, schema);
      statement.setString(2, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          boolean approvedPolicy =
              approved.isApprovedReadPolicy(
                  row.getString(1),
                  row.getString(3),
                  row.getBoolean(4),
                  strings(row.getArray(7)),
                  row.getString(5),
                  row.getString(6));
          if (!approvedPolicy) {
            violations.add(
                new Violation(
                    row.getString(1),
                    Rule.LOOKUP_POLICY_NOT_APPROVED,
                    "%s for %s using %s"
                        .formatted(row.getString(2), row.getString(3), row.getString(5))));
          }
        }
      }
    }
  }

  /**
   * Relações, funções, tipos e schemas que pertencem à role de consulta. Só as funções aprovadas
   * podem. Índices, tipos de linha e tipos de array sempre têm o dono da tabela ou do tipo a que
   * pertencem, então são pulados: são relatados por aquele objeto.
   */
  private static void checkOwnership(
      Connection connection,
      List<String> schemas,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname || '.' || c.relname, 'relation'
              from pg_class c join pg_namespace n on n.oid = c.relnamespace
             where c.relowner = to_regrole(?) and n.nspname = any (?)
               and c.relkind not in ('i', 'I')
            union all
            select n.nspname || '.' || p.proname || '(' || oidvectortypes(p.proargtypes) || ')',
                   'function'
              from pg_proc p join pg_namespace n on n.oid = p.pronamespace
             where p.proowner = to_regrole(?) and n.nspname = any (?)
            union all
            select n.nspname || '.' || t.typname, 'type'
              from pg_type t join pg_namespace n on n.oid = t.typnamespace
             where t.typowner = to_regrole(?) and n.nspname = any (?)
               and t.typrelid = 0 and t.typelem = 0
            union all
            select n.nspname, 'schema'
              from pg_namespace n
             where n.nspowner = to_regrole(?)
             order by 1
            """)) {
      Array schemaArray = connection.createArrayOf("text", schemas.toArray());
      for (int index = 0; index < 3; index++) {
        statement.setString(index * 2 + 1, LOOKUP_ROLE);
        statement.setArray(index * 2 + 2, schemaArray);
      }
      statement.setString(7, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          String object = row.getString(1);
          boolean approvedFunction =
              "function".equals(row.getString(2)) && approved.functions().containsKey(object);
          if (!approvedFunction) {
            violations.add(
                new Violation(object, Rule.LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT, row.getString(2)));
          }
        }
      }
    }
  }

  /**
   * {@code has_*_privilege} também conta privilégios alcançados por participação em roles, então
   * uma concessão a qualquer role a que a de consulta pertença também é pega.
   */
  private static void checkCreatePrivileges(
      Connection connection, List<String> schemas, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname, 'CREATE'
              from pg_namespace n
             where n.nspname = any (?) and has_schema_privilege(?, n.oid, 'CREATE')
            union all
            select ?, privilege
              from unnest(array['CREATE', 'TEMPORARY']) privilege
             where has_database_privilege(?, current_database(), privilege)
             order by 1, 2
            """)) {
      statement.setArray(1, connection.createArrayOf("text", schemas.toArray()));
      statement.setString(2, LOOKUP_ROLE);
      statement.setString(3, DATABASE);
      statement.setString(4, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(row.getString(1), Rule.LOOKUP_ROLE_CAN_CREATE, row.getString(2)));
        }
      }
    }
  }

  private static List<String> strings(Array array) throws SQLException {
    return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
  }
}
