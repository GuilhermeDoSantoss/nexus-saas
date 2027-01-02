package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Por que uma tabela do schema da aplicação não tem {@code tenant_id}, e exatamente o que a role de
 * runtime pode fazer com ela ({@code ISO-04}).
 *
 * <p>Por que uma declaração: uma tabela sem {@code tenant_id} não pode levar a política canônica da
 * organização, então a conferência de isolamento ({@link TenantIsolationCatalog}) só consegue
 * perguntar se ela é declarada global. Só com isso, uma tabela global escaparia de toda regra: uma
 * concessão de {@code SELECT} ou uma política {@code USING (true)} para a role de runtime exporia
 * todas as linhas de todos os clientes. {@link GlobalTableCatalog} cobra este registro de cada
 * tabela declarada, nos dois sentidos: o que é concedido e não está declarado, e o que está
 * declarado e não é concedido, é uma violação. As leituras da role de consulta não são declaradas
 * aqui; pertencem a {@link ApprovedLookupAccess}.
 *
 * @param purpose por que a tabela é global; lido na revisão, nunca pela conferência
 * @param runtimeGrants todo privilégio da role de runtime, como {@code PRIVILEGE} numa concessão na
 *     tabela inteira ou {@code PRIVILEGE(column)} numa por coluna
 * @param runtimePolicies toda política da role de runtime, permissiva e só dessa role
 * @param writerGrants todo privilégio da role que grava o nome de exibição ({@code
 *     nexus_profile_writer}, ADR-015), na mesma notação; vazio em toda tabela, menos {@code
 *     identities}
 * @param writerPolicies toda política da role que grava o nome de exibição
 */
public record GlobalTableDeclaration(
    String purpose,
    Set<String> runtimeGrants,
    List<RuntimePolicy> runtimePolicies,
    Set<String> writerGrants,
    List<RuntimePolicy> writerPolicies) {

  /** Uma tabela global em que a role do nome de exibição não toca. */
  public GlobalTableDeclaration(
      String purpose, Set<String> runtimeGrants, List<RuntimePolicy> runtimePolicies) {
    this(purpose, runtimeGrants, runtimePolicies, Set.of(), List.of());
  }

  /**
   * Uma política como o PostgreSQL a guarda.
   *
   * @param command {@code r} (select), {@code a} (insert), {@code w} (update), {@code d} (delete)
   *     ou {@code *} (todos)
   * @param using expressão {@code USING} reescrita pelo banco, ou nula quando o comando não tem uma
   * @param check expressão {@code WITH CHECK} reescrita pelo banco, ou nula quando o comando não
   *     tem uma
   */
  public record RuntimePolicy(String command, String using, String check) {}

  /**
   * As tabelas globais do schema migrado da aplicação. Acrescentar uma tabela, ou ampliar uma, é
   * uma decisão de segurança, revisada junto com a mudança que a faz.
   */
  /**
   * A única tabela global cujas linhas a role de runtime pode ler (ADR-014, GOV-24): o catálogo de
   * planos. A exceção é pelo nome; {@link GlobalTableCatalog} acusa qualquer outra declaração que
   * dê uma leitura à role de runtime, então a exceção não vira precedente por cópia.
   */
  public static final String NOMINAL_CATALOG_READ = "plans";

  public static final Map<String, GlobalTableDeclaration> APPLICATION =
      Map.of(
          "identities",
          new GlobalTableDeclaration(
              "One row per (issuer, subject) of the identity provider; a person who works for"
                  + " several organizations is one identity with one membership in each (IAM-04)."
                  + " The runtime role only registers: it cannot list, change or delete identities"
                  + " and resolves one through lookup.identity_of_principal. The display name"
                  + " (GOV-27, ADR-015) is changed only by identity_profile.record_display_name,"
                  + " owned by the writer role, which finds the row by issuer and subject and"
                  + " changes nothing but the display name.",
              Set.of("INSERT(id)", "INSERT(issuer)", "INSERT(subject)"),
              List.of(new RuntimePolicy("a", null, "true")),
              Set.of(
                  "SELECT(issuer)",
                  "SELECT(subject)",
                  "SELECT(display_name)",
                  "UPDATE(display_name)"),
              List.of(
                  new RuntimePolicy("r", "true", null), new RuntimePolicy("w", "true", "true"))),
          NOMINAL_CATALOG_READ,
          new GlobalTableDeclaration(
              "The product's plan catalog, the same for every organization and free of customer,"
                  + " personal or private financial data (ENT-01); the price is the public price of"
                  + " the plan (PAY-01, GOV-38). The named read exception of"
                  + " ADR-014: the runtime role selects the catalog columns and writes nothing; the"
                  + " catalog changes only by migration.",
              Set.of(
                  "SELECT(code)",
                  "SELECT(active_project_limit)",
                  "SELECT(requires_payment)",
                  "SELECT(price_cents)",
                  "SELECT(currency)",
                  "SELECT(period_days)"),
              List.of(new RuntimePolicy("r", "true", null))),
          "platform_operators",
          new GlobalTableDeclaration(
              "The platform operators allowed to suspend and reactivate organizations (ORG-04,"
                  + " GOV-21, GOV-35) or to treat payments (PAY-06, GOV-39), each tied to one"
                  + " PostgreSQL login. Written only by the database administrator through the"
                  + " runbooks; read by the owners of the operator functions"
                  + " (ApprovedOperatorAccess). The runtime role has no"
                  + " privilege and no policy on it, so the application can neither list operators"
                  + " nor make one.",
              Set.of(),
              List.of()),
          "provisioning_requests",
          new GlobalTableDeclaration(
              "The idempotency record of organization provisioning (ORG-02, ADR-014): it exists"
                  + " before the organization does and tells who created which organization. The"
                  + " runtime role only registers a request for the organization its transaction is"
                  + " bound to, never reads the table, and learns a previous result only through"
                  + " lookup.provisioning_result, for its own identity and key.",
              Set.of(
                  "INSERT(identity_id)",
                  "INSERT(operation)",
                  "INSERT(idempotency_key)",
                  "INSERT(payload_hash)",
                  "INSERT(organization_id)"),
              List.of(
                  new RuntimePolicy(
                      "a",
                      null,
                      "(organization_id = (NULLIF(current_setting('app.tenant_id'::text, true),"
                          + " ''::text))::uuid)"))));

  public GlobalTableDeclaration {
    runtimeGrants = Set.copyOf(runtimeGrants);
    runtimePolicies = List.copyOf(runtimePolicies);
    writerGrants = Set.copyOf(writerGrants);
    writerPolicies = List.copyOf(writerPolicies);
  }
}
