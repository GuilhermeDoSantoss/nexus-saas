package com.guilhermedosantoss.nexus.testsupport;

import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.CANONICAL_EXPRESSION;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.TENANT_ROOT_EXPRESSION;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Exatamente o que um grupo de funções de operador pode fazer, como foi revisado com a migration
 * que o cria: a dona das funções, quais privilégios e políticas ela tem em cada tabela, e quem as
 * executa ({@code GOV-35}, {@code GOV-39}).
 *
 * <p>A dona não tem login: os privilégios dela só são exercidos pelas suas funções SECURITY
 * DEFINER. Cada política por organização usa a expressão canônica de tenant, então as funções só
 * alcançam a organização que a transação delas vincula. Os verificadores do catálogo ({@link
 * TenantIsolationCatalog}, {@link GlobalTableCatalog}) aceitam estas entradas e nada mais para
 * estas roles; {@code OperatorAccessCatalogIntegrationTest} prova que o banco tem cada uma delas e
 * nenhuma outra, então uma declaração não se afasta da migration em nenhum dos dois sentidos.
 * Alargar uma é uma decisão de segurança.
 *
 * @param owner a role dona das funções
 * @param operators o grupo cujos membros as executam
 * @param functions as funções dos operadores, como {@code name(argument types)}
 * @param helpers o que essas funções compartilham e ninguém mais pode executar
 * @param grants privilégios por tabela, como {@code PRIVILEGE(column)}: só por coluna, nunca da
 *     tabela inteira
 * @param policies políticas por tabela, cada uma permissiva e só para a dona
 */
public record ApprovedOperatorAccess(
    String owner,
    String operators,
    Set<String> functions,
    Set<String> helpers,
    Map<String, Set<String>> grants,
    Map<String, Set<OwnerPolicy>> policies) {

  /**
   * Uma política como o PostgreSQL a guarda.
   *
   * @param command {@code r} (select), {@code a} (insert), {@code w} (update) ou {@code *} (todos)
   * @param using expressão {@code USING} como o banco a escreve, ou null quando o comando não tem
   * @param check expressão {@code WITH CHECK} como o banco a escreve, ou null quando o comando não
   *     tem
   */
  public record OwnerPolicy(String command, String using, String check) {}

  // O que as duas donas fazem com o cadastro de operadores. UPDATE(status) só existe porque o
  // PostgreSQL o exige para bloquear uma linha com FOR SHARE; a condição da política de alteração é
  // falsa, então nenhuma linha pode ser mudada.
  private static final Set<String> REGISTRY_GRANTS =
      Set.of(
          "SELECT(id)", "SELECT(handle)", "SELECT(status)", "SELECT(db_login)", "UPDATE(status)");

  private static final Set<OwnerPolicy> REGISTRY_POLICIES =
      Set.of(
          new OwnerPolicy("r", "true", null),
          new OwnerPolicy("w", "(db_login = (SESSION_USER)::text)", "false"));

  private static final Set<String> AUDIT_GRANTS =
      columns(
          "INSERT",
          "tenant_id",
          "id",
          "actor_identity_id",
          "actor_kind",
          "action",
          "resource_type",
          "resource_id",
          "occurred_at",
          "correlation_id");

  private static final OwnerPolicy AUDIT_POLICY = new OwnerPolicy("a", null, CANONICAL_EXPRESSION);

  private static final OwnerPolicy WITHIN_THE_ORGANIZATION =
      new OwnerPolicy("*", CANONICAL_EXPRESSION, CANONICAL_EXPRESSION);

  /** Suspender, reativar e consultar uma organização ({@code ORG-04}, {@code GOV-35}). */
  public static final ApprovedOperatorAccess ORGANIZATION_LIFECYCLE =
      new ApprovedOperatorAccess(
          "nexus_lifecycle",
          "nexus_platform_operator",
          Set.of(
              "change_organization_status(uuid,text,text,text)",
              "organization_lifecycle_status(uuid)",
              "organization_lifecycle_history(uuid)"),
          Set.of(),
          Map.of(
              "tenants",
              union(
                  columns("SELECT", "id", "status", "suspended_at", "suspension_reason", "version"),
                  columns("UPDATE", "status", "suspended_at", "suspension_reason", "version")),
              "organization_status_changes",
              readAndWritten(
                  "tenant_id",
                  "id",
                  "from_status",
                  "to_status",
                  "reason",
                  "operator_id",
                  "reference",
                  "changed_at"),
              "audit_events",
              AUDIT_GRANTS,
              "platform_operators",
              REGISTRY_GRANTS),
          Map.of(
              "tenants",
              Set.of(new OwnerPolicy("*", TENANT_ROOT_EXPRESSION, TENANT_ROOT_EXPRESSION)),
              "organization_status_changes",
              Set.of(WITHIN_THE_ORGANIZATION),
              "audit_events",
              Set.of(AUDIT_POLICY),
              "platform_operators",
              REGISTRY_POLICIES));

  /**
   * Tratar um pagamento que a plataforma não conseguiu resolver ({@code PAY-06}, {@code GOV-39}).
   *
   * <p>Três políticas dizem para que serve esta dona. Um pagamento que ela escreve é {@code
   * CANCELED}, nunca confirmado; um período que ela escreve é {@code SUSPENDED}, nunca ativo; e o
   * contador de consumo só é bloqueado.
   */
  public static final ApprovedOperatorAccess PAYMENT_OPERATIONS =
      new ApprovedOperatorAccess(
          "nexus_payment_operations",
          "nexus_payment_operator",
          Set.of(
              "treat_payment_divergence(uuid,uuid,text,text)",
              "record_payment_reversal(uuid,uuid,text,text)",
              "locate_payment_charge(uuid,uuid,text,text)",
              "close_uncharged_payment(uuid,uuid,text)",
              "dismiss_payment_contradiction(uuid,uuid,text)",
              "payments_to_treat()",
              "payment_to_treat(uuid,uuid)",
              "payment_treatment_history(uuid,uuid)"),
          Set.of(
              "acting_payment_operator()",
              "record_payment_operation(uuid,uuid,text,text,uuid,timestampwithtimezone,text)"),
          Map.of(
              "usage",
              Set.of("SELECT(tenant_id)", "UPDATE(updated_at)"),
              "subscriptions",
              union(
                  columns("SELECT", "tenant_id", "id", "status", "ends_at", "payment_id"),
                  columns("UPDATE", "status")),
              "payments",
              union(
                  columns(
                      "SELECT",
                      "tenant_id",
                      "id",
                      "amount_cents",
                      "currency",
                      "method",
                      "status",
                      "provider",
                      "provider_reference",
                      "expires_at",
                      "confirmed_at",
                      "created_at"),
                  columns("UPDATE", "status", "pix_code")),
              "payment_status_changes",
              readAndWritten(
                  "tenant_id", "payment_id", "version", "from_status", "to_status", "changed_at"),
              "payment_divergences",
              columns(
                  "SELECT",
                  "tenant_id",
                  "id",
                  "payment_id",
                  "provider_reference",
                  "amount_cents",
                  "currency",
                  "reason",
                  "detected_at"),
              "payment_contradictions",
              columns("SELECT", "tenant_id", "id", "payment_id", "answer", "detected_at"),
              "payment_checks",
              union(
                  columns("SELECT", "tenant_id", "payment_id", "next_check_at", "located_charge"),
                  columns("UPDATE", "next_check_at", "located_charge", "located_at")),
              "payment_treatments",
              readAndWritten(
                  "tenant_id",
                  "id",
                  "payment_id",
                  "kind",
                  "divergence_id",
                  "contradiction_id",
                  "outcome",
                  "provider_reference",
                  "operator_id",
                  "reference",
                  "treated_at"),
              "audit_events",
              AUDIT_GRANTS,
              "platform_operators",
              REGISTRY_GRANTS),
          Map.of(
              "usage",
              Set.of(new OwnerPolicy("*", CANONICAL_EXPRESSION, "false")),
              "subscriptions",
              Set.of(
                  new OwnerPolicy(
                      "*",
                      CANONICAL_EXPRESSION,
                      "(" + CANONICAL_EXPRESSION + " AND (status = 'SUSPENDED'::text))")),
              "payments",
              Set.of(
                  new OwnerPolicy(
                      "*",
                      CANONICAL_EXPRESSION,
                      "(" + CANONICAL_EXPRESSION + " AND (status = 'CANCELED'::text))")),
              "payment_status_changes",
              Set.of(WITHIN_THE_ORGANIZATION),
              "payment_divergences",
              Set.of(new OwnerPolicy("r", CANONICAL_EXPRESSION, null)),
              "payment_contradictions",
              Set.of(new OwnerPolicy("r", CANONICAL_EXPRESSION, null)),
              "payment_checks",
              Set.of(WITHIN_THE_ORGANIZATION),
              "payment_treatments",
              Set.of(WITHIN_THE_ORGANIZATION),
              "audit_events",
              Set.of(AUDIT_POLICY),
              "platform_operators",
              REGISTRY_POLICIES));

  /** Todos os grupos de funções de operador da plataforma. */
  public static final List<ApprovedOperatorAccess> ALL =
      List.of(ORGANIZATION_LIFECYCLE, PAYMENT_OPERATIONS);

  /**
   * Se {@code privilege} (como {@code PRIVILEGE(column)}) em {@code table} está declarado para
   * {@code grantee}, a dona de algum grupo de funções.
   */
  public static boolean allowsGrant(String grantee, String table, String privilege) {
    return ALL.stream()
        .filter(access -> access.owner.equals(grantee))
        .anyMatch(access -> access.grants.getOrDefault(table, Set.of()).contains(privilege));
  }

  /** Se uma política gravada é exatamente uma declarada para {@code table} e uma só dona. */
  public static boolean allowsPolicy(
      String table,
      String command,
      boolean permissive,
      List<String> roles,
      String using,
      String check) {
    return permissive
        && ALL.stream()
            .filter(access -> roles.equals(List.of(access.owner)))
            .anyMatch(access ->
                access
                    .policies
                    .getOrDefault(table, Set.of())
                    .contains(new OwnerPolicy(command, using, check)));
  }

  @Override
  public String toString() {
    return owner;
  }

  private static Set<String> columns(String privilege, String... names) {
    return Stream.of(names)
        .map(name -> privilege + "(" + name + ")")
        .collect(Collectors.toUnmodifiableSet());
  }

  private static Set<String> readAndWritten(String... names) {
    return union(columns("SELECT", names), columns("INSERT", names));
  }

  private static Set<String> union(Set<String> some, Set<String> others) {
    return Stream.concat(some.stream(), others.stream()).collect(Collectors.toUnmodifiableSet());
  }
}
