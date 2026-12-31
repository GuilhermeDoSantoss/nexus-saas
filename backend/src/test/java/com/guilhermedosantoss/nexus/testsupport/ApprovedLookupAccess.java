package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tudo o que a role de consulta ({@code nexus_lookup}) pode possuir e ler, declarado objeto por
 * objeto ({@code ISO-03}, ADR-013).
 *
 * <p>Por que uma declaração: as consultas restritas são o único caminho autorizado entre
 * organizações, antes de existir um contexto de tenant ou, nas rotinas da plataforma, sem nenhum.
 * Elas só são seguras enquanto cada uma é exatamente o que foi revisado: uma função com nome,
 * assinatura e resultado fixos, que lê colunas nomeadas por políticas somente de leitura. As
 * verificações do catálogo ({@link RestrictedLookupCatalog}, {@link TenantIsolationCatalog})
 * aceitam o que está declarado aqui e apontam todo o resto: uma função nova, um resultado mais
 * largo, uma coluna a mais ou um privilégio de escrita da role de consulta falham o build até
 * alguém mudar esta declaração de propósito, em uma mudança revisada. Não existe exceção por nome
 * de schema nem por prefixo.
 *
 * @param functions funções de consulta aprovadas: a assinatura de identidade, como {@code
 *     schema.name(argument types)}, associada ao resultado exatamente como {@code
 *     pg_get_function_result} o escreve; fixar o resultado faz de uma função que devolve mais
 *     colunas uma violação
 * @param readableColumns por tabela do schema de dados, as únicas colunas que a role de consulta
 *     pode ler
 * @param otherExecutors as funções que a role de runtime não pode executar, cada uma com a única
 *     role que pode; toda outra função é só da role de runtime
 */
public record ApprovedLookupAccess(
    Map<String, String> functions,
    Map<String, Set<String>> readableColumns,
    Map<String, String> otherExecutors) {

  /**
   * O único formato de política que a role de consulta pode receber: somente leitura e só para ela.
   */
  static final String READ_POLICY_COMMAND = "r";

  /**
   * Forma gravada de {@code using (true)}. A política não restringe linhas porque a função
   * restringe: a role de consulta só executa dentro das funções aprovadas, cuja cláusula {@code
   * WHERE} é a restrição. As permissões por coluna limitam o que um defeito em uma função poderia
   * revelar.
   */
  static final String READ_POLICY_EXPRESSION = "true";

  /** Nada aprovado: não existe função de consulta e a role de consulta não lê nada. */
  public static final ApprovedLookupAccess NONE = new ApprovedLookupAccess(Map.of(), Map.of());

  /**
   * O que o schema migrado da aplicação pode conter. Acrescentar uma entrada é uma decisão de
   * segurança e precisa de revisão própria, na mesma mudança que cria a função ou a permissão.
   *
   * <ul>
   *   <li>{@code lookup.identity_of_principal}: o identificador interno de um principal
   *       autenticado, necessário para registrar e resolver identidades sem dar à role de runtime
   *       leitura nenhuma de {@code identities} ({@code IAM-04}).
   *   <li>{@code lookup.memberships_of_principal}: as memberships ativas de um principal
   *       autenticado (organização, papel, situação da organização), a única forma de saber a quais
   *       organizações uma pessoa pertence antes de existir um contexto de tenant ({@code ORG-06},
   *       {@code ISO-03}).
   *   <li>{@code lookup.organizations_of_principal}: as organizações em que um principal
   *       autenticado tem membership ativa, com nome, slug, situação e papel, para a lista das
   *       organizações da própria pessoa ({@code ORG-03}, UC-ORG-02) em uma instrução.
   *   <li>{@code lookup.display_names}: os nomes de exibição das identidades informadas que são
   *       membros ativos da organização da transação atual ({@code GOV-27}, ADR-015), para uma
   *       página de membros em uma instrução.
   *   <li>{@code lookup.service_principal_link}: se um service principal tem vínculo ativo com a
   *       única organização perguntada, com a situação dela, e nada sobre nenhuma outra ({@code
   *       IAM-05}, ADR-016). Lê {@code service_principal_links (tenant_id, issuer, subject,
   *       status)}; nenhum instante.
   *   <li>{@code lookup.invitation_by_token_hash}: a organização e o identificador do único convite
   *       que carrega exatamente o SHA-256 informado, para que alguém que ainda não é membro aceite
   *       um convite ({@code ACC-04}); nunca o hash, o endereço nem a situação. Lê {@code
   *       invitations (tenant_id, id, token_hash)}.
   *   <li>{@code lookup.missing_changesets}: quais das entradas do changelog que a aplicação
   *       informa ({@code id::author}) não foram aplicadas, para que ela recuse iniciar com um
   *       schema atrás do código sem ler o histórico de migrations ({@code GOV-36}). Lê {@code
   *       databasechangelog (id, author)}, e nada mais do histórico.
   *   <li>{@code lookup.migration_lock_held}: se o lock do Liquibase está tomado, um booleano, para
   *       que a aplicação em execução informe um job de migração preso ({@code OBS-07}). Lê {@code
   *       databasechangeloglock (locked)}: nunca quem o tomou, nem desde quando.
   *   <li>{@code lookup.payments_to_check}: os pagamentos, de qualquer organização, que estão na
   *       hora de ser consultados no provedor ({@code PAY-06}). Ela lista trabalho em vez de
   *       responder sobre algo que quem chama nomeia, então é limitada e devolve dois
   *       identificadores e nada sobre o pagamento. Lê {@code payment_checks (tenant_id,
   *       payment_id, next_check_at)}.
   *   <li>{@code lookup.overdue_payments}: quantos pagamentos estão sem desfecho há tempo demais,
   *       um número da plataforma ({@code PAY-06}, {@code OBS-02}). Lê {@code payments (status,
   *       created_at, expires_at)}: nunca de quem, quanto ou qual cobrança.
   *   <li>{@code lookup.open_payments}: quantos pagamentos ainda não têm desfecho, vencidos ou não,
   *       um número da plataforma ({@code OBS-02}). Lê {@code payments (status)}.
   *   <li>{@code lookup.untreated_divergences}: quanto dinheiro que não serviu ao pagamento espera
   *       por uma pessoa, um número da plataforma ({@code PAY-06}, {@code OBS-02}). Lê {@code
   *       payment_divergences (tenant_id, id)} e {@code payment_treatments (tenant_id,
   *       divergence_id)}.
   *   <li>{@code lookup.untreated_contradictions}: quantos pagamentos confirmados o provedor passou
   *       a negar sem que ninguém tenha apurado, um número da plataforma ({@code PAY-06}, {@code
   *       OBS-02}). Lê {@code payment_contradictions (tenant_id, id, payment_id)} e {@code
   *       payment_treatments (tenant_id, payment_id, kind, contradiction_id)}: nunca o que o
   *       provedor respondeu.
   *   <li>{@code lookup.payments_to_treat}: quais pagamentos, de qualquer organização, esperam por
   *       uma pessoa, com limite, identificadores, motivo e instante ({@code PAY-06}, {@code
   *       GOV-39}). É a lista de trabalho dos operadores, então a única role que a executa é a dona
   *       das funções deles ({@link ApprovedOperatorAccess#PAYMENT_OPERATIONS}), que responde a um
   *       operador ativo; a aplicação não pode perguntar. Lê o que as três consultas acima leem, e
   *       ainda {@code payment_divergences (payment_id, reason, detected_at)}, {@code
   *       payment_contradictions (detected_at)} e {@code payments (tenant_id, id)}.
   *   <li>{@code lookup.expirations_to_record}: as organizações com um período pago que terminou e
   *       ainda não está na trilha de auditoria delas ({@code PAY-06}, ADR-012). Como {@code
   *       payments_to_check}, lista trabalho, então é limitada; devolve a organização e nada sobre
   *       o período. Lê {@code subscriptions (tenant_id, status, ends_at, expiration_recorded_at)}:
   *       nunca qual plano, nem qual pagamento.
   *   <li>{@code lookup.payment_of_charge}: qual pagamento tem exatamente a cobrança informada no
   *       provedor informado ({@code PAY-05}). Não se pode confiar em uma notificação para dizer a
   *       organização, então ela vem do que a plataforma associou à cobrança. Devolve dois
   *       identificadores e nada sobre o pagamento. {@code payments (provider, provider_reference)}
   *       é com o que ela compara, e nunca o que responde.
   *   <li>{@code lookup.payment_by_identifier}: a organização do único pagamento, feito com o
   *       provedor informado, que tem o identificador informado ({@code PAY-05}): é como a
   *       notificação de uma cobrança que esta plataforma nunca conheceu chega ao pagamento dela.
   *   <li>{@code identities (id, issuer, subject, display_name)}: o que leem as funções de
   *       principal e a dos nomes de exibição.
   *   <li>{@code tenants (id, status, name, slug)} e {@code memberships (tenant_id, identity_id,
   *       role, status)}: o que leem as consultas de membership e de organização, e nada mais: nem
   *       versão, nem instantes. Nome e slug entraram com a consulta de organizações.
   * </ul>
   */
  public static final ApprovedLookupAccess APPLICATION =
      new ApprovedLookupAccess(
          Map.ofEntries(
              Map.entry("lookup.identity_of_principal(text, text)", "uuid"),
              Map.entry(
                  "lookup.memberships_of_principal(text, text)",
                  "TABLE(tenant_id uuid, role text, tenant_status text)"),
              Map.entry(
                  "lookup.organizations_of_principal(text, text)",
                  "TABLE(tenant_id uuid, name text, slug text, tenant_status text, role text)"),
              Map.entry(
                  "lookup.provisioning_result(uuid, text, text)",
                  "TABLE(payload_hash text, organization_id uuid)"),
              Map.entry(
                  "lookup.display_names(uuid[])", "TABLE(identity_id uuid, display_name text)"),
              Map.entry(
                  "lookup.service_principal_link(text, text, uuid)", "TABLE(tenant_status text)"),
              Map.entry(
                  "lookup.invitation_by_token_hash(bytea)",
                  "TABLE(tenant_id uuid, invitation_id uuid)"),
              Map.entry("lookup.missing_changesets(text[])", "SETOF text"),
              Map.entry("lookup.migration_lock_held()", "boolean"),
              Map.entry(
                  "lookup.payments_to_check(integer)", "TABLE(tenant_id uuid, payment_id uuid)"),
              Map.entry(
                  "lookup.payment_of_charge(text, text)", "TABLE(tenant_id uuid, payment_id uuid)"),
              Map.entry(
                  "lookup.payment_by_identifier(text, uuid)",
                  "TABLE(tenant_id uuid, payment_id uuid)"),
              Map.entry("lookup.overdue_payments()", "bigint"),
              Map.entry("lookup.untreated_divergences()", "bigint"),
              Map.entry("lookup.untreated_contradictions()", "bigint"),
              Map.entry("lookup.open_payments()", "bigint"),
              Map.entry("lookup.expirations_to_record(integer)", "TABLE(tenant_id uuid)"),
              Map.entry(
                  "lookup.payments_to_treat(integer)",
                  "TABLE(tenant_id uuid, payment_id uuid, divergence_id uuid, reason text,"
                      + " since timestamp with time zone)")),
          Map.ofEntries(
              Map.entry("identities", Set.of("id", "issuer", "subject", "display_name")),
              Map.entry("tenants", Set.of("id", "status", "name", "slug")),
              Map.entry("memberships", Set.of("tenant_id", "identity_id", "role", "status")),
              Map.entry(
                  "provisioning_requests",
                  Set.of(
                      "identity_id",
                      "operation",
                      "idempotency_key",
                      "payload_hash",
                      "organization_id")),
              Map.entry(
                  "service_principal_links", Set.of("tenant_id", "issuer", "subject", "status")),
              Map.entry("invitations", Set.of("tenant_id", "id", "token_hash")),
              Map.entry("databasechangelog", Set.of("id", "author")),
              Map.entry("databasechangeloglock", Set.of("locked")),
              Map.entry("payment_checks", Set.of("tenant_id", "payment_id", "next_check_at")),
              Map.entry(
                  "payments",
                  Set.of(
                      "tenant_id",
                      "id",
                      "status",
                      "created_at",
                      "expires_at",
                      "provider",
                      "provider_reference")),
              Map.entry(
                  "payment_divergences",
                  Set.of("tenant_id", "id", "payment_id", "reason", "detected_at")),
              Map.entry(
                  "payment_contradictions", Set.of("tenant_id", "id", "payment_id", "detected_at")),
              Map.entry(
                  "payment_treatments",
                  Set.of("tenant_id", "payment_id", "kind", "divergence_id", "contradiction_id")),
              Map.entry(
                  "subscriptions",
                  Set.of("tenant_id", "status", "ends_at", "expiration_recorded_at"))),
          Map.of(
              "lookup.payments_to_treat(integer)",
              ApprovedOperatorAccess.PAYMENT_OPERATIONS.owner()));

  public ApprovedLookupAccess {
    functions = Map.copyOf(functions);
    readableColumns = Map.copyOf(readableColumns);
    otherExecutors = Map.copyOf(otherExecutors);
    if (!functions.keySet().containsAll(otherExecutors.keySet())) {
      throw new IllegalArgumentException("An executor is declared for a function that is not");
    }
  }

  /** Funções só da role de runtime, como quase toda consulta. */
  public ApprovedLookupAccess(
      Map<String, String> functions, Map<String, Set<String>> readableColumns) {
    this(functions, readableColumns, Map.of());
  }

  /** A única role que pode executar {@code signature}. */
  String executorOf(String signature) {
    return otherExecutors.getOrDefault(signature, PostgresTestDatabase.RUNTIME_ROLE);
  }

  /**
   * Se {@code role} executa alguma consulta, e por isso precisa alcançar o schema das consultas.
   */
  boolean mayUseTheSchema(String role) {
    return role.equals(PostgresTestDatabase.RUNTIME_ROLE) || otherExecutors.containsValue(role);
  }

  boolean allowsRead(String table, String column) {
    return readableColumns.getOrDefault(table, Set.of()).contains(column);
  }

  /** Uma política só é aceita em uma tabela declarada, para SELECT, permissiva e sem condição. */
  boolean isApprovedReadPolicy(
      String table,
      String command,
      boolean permissive,
      List<String> roles,
      String using,
      String check) {
    return readableColumns.containsKey(table)
        && READ_POLICY_COMMAND.equals(command)
        && permissive
        && roles.equals(List.of(PostgresTestDatabase.LOOKUP_ROLE))
        && READ_POLICY_EXPRESSION.equals(using)
        && check == null;
  }
}
