package com.guilhermedosantoss.nexus.bootstrap.security;

/**
 * As capacidades que um service principal pode receber na API de integração ({@code IAM-01}, {@code
 * IAM-03}).
 *
 * <p>Cada constante é um scope OAuth2 declarado no provedor de identidade (arquivo do realm {@code
 * infra/keycloak/realm/nexus-realm.json}) e pedido pelo cliente na concessão client credentials. Um
 * scope nomeia <em>o que</em> o cliente pode fazer; nunca diz <em>em qual organização</em>. A
 * organização vem da rota e tem de ser conferida contra o vínculo gravado do service principal
 * ({@code IAM-05}), então um token com {@code projects:read} nunca lê, por si só, os projetos de
 * todas as organizações.
 *
 * <p>Só existem capacidades de leitura. São o mínimo de que a primeira integração empresarial
 * precisa (o sistema parceiro lê projetos e tarefas). Scopes de escrita só entram com uma
 * necessidade funcional aprovada e com a rota que os usa; acrescentar um aqui sem essa revisão
 * permitiria ao provedor de identidade emitir uma capacidade que ninguém autorizou.
 *
 * <p>O valor é comparado exatamente: {@code projects:read} não implica {@code projects:read:all},
 * {@code projects:write} nem nada mais, e não há hierarquia entre scopes.
 */
public enum IntegrationScope {
  /** Ler os projetos de uma organização a que o service principal está vinculado. */
  PROJECTS_READ("projects:read"),
  /** Ler as tarefas de uma organização a que o service principal está vinculado. */
  TASKS_READ("tasks:read");

  /** O Spring Security transforma cada valor da claim {@code scope} neste tipo de autoridade. */
  private static final String AUTHORITY_PREFIX = "SCOPE_";

  private final String value;

  IntegrationScope(String value) {
    this.value = value;
  }

  /** O scope exatamente como o provedor de identidade o emite na claim {@code scope}. */
  public String value() {
    return value;
  }

  /** A autoridade concedida que o resource server deriva do scope. */
  public String authority() {
    return AUTHORITY_PREFIX + value;
  }
}
