package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.EnumMap;
import java.util.Map;

/**
 * A resposta esperada de cada rota de navegador do produto para cada tipo de chamador ({@code
 * ACC-05}): o oráculo que {@link AuthorizationBoundaryHttpIntegrationTest} prova por HTTP e que
 * {@code docs/security/AUTHORIZATION_EVIDENCE.md} reproduz célula a célula ({@link
 * AuthorizationEvidenceDocumentTest}).
 *
 * <p>Escrito à mão a partir das decisões aprovadas, nunca calculado da matriz de produção: as
 * células de papel vêm de {@code GOV-05}, {@code GOV-16}, {@code GOV-25} e {@code GOV-29}; as
 * respostas de tenant, de {@code ISO-06} e {@code GOV-15}; as de credencial, de {@code IAM-02} e
 * {@code IAM-05}. Uma regressão na matriz, no resolver ou nas cadeias de segurança faz a aplicação
 * discordar desta tabela, e é para isso que ela existe: derivá-la do código faria a suíte concordar
 * com qualquer defeito.
 *
 * <p>Toda escrita mira um alvo em que um ADMIN pode agir (um VIEWER que passa a MEMBER, um VIEWER
 * removido, um MEMBER convidado ou com convite revogado, um projeto criado bem dentro da quota do
 * plano, um projeto de que ninguém participa para ler, renomear ou arquivar), para as linhas
 * medirem a matriz e não as regras especiais sobre OWNERs, quotas ou participações, que os cenários
 * de escalada desta suíte e as suítes de projetos cobrem um a um.
 */
final class AuthorizationBoundaryExpectations {

  /** Quem chama: os cinco papéis da organização A e todo chamador que não pode alcançá-la. */
  enum Caller {
    OWNER("OWNER de A"),
    ADMIN("ADMIN de A"),
    MANAGER("MANAGER de A"),
    MEMBER("MEMBER de A"),
    VIEWER("VIEWER de A"),
    OUTSIDER("Membro só de B"),
    REVOKED("Ex-ADMIN de A (revogado)"),
    SUSPENDED("OWNER de organização suspensa"),
    ANONYMOUS("Sem sessão"),
    SERVICE_PRINCIPAL_LINKED("Service principal vinculado a A, com escopo"),
    SERVICE_PRINCIPAL_UNLINKED("Service principal sem vínculo, com escopo"),
    SERVICE_PRINCIPAL_WITHOUT_SCOPE("Service principal vinculado a A, sem escopo");

    private final String label;

    Caller(String label) {
      this.label = label;
    }

    String label() {
      return label;
    }

    boolean isPerson() {
      return ordinal() <= SUSPENDED.ordinal();
    }

    boolean isServicePrincipal() {
      return name().startsWith("SERVICE_PRINCIPAL");
    }
  }

  /** Toda rota de navegador do produto, com a requisição que a suíte envia. */
  enum Action {
    SESSION_READ("GET /app/api/v1/session", false, false),
    ORGANIZATION_LIST("GET /app/api/v1/organizations", false, false),
    ORGANIZATION_CREATE("POST /app/api/v1/organizations", true, false),
    ORGANIZATION_READ("GET /app/api/v1/organizations/{tenantId}", false, true),
    ORGANIZATION_UPDATE("PATCH /app/api/v1/organizations/{tenantId}", true, true),
    MEMBER_LIST("GET …/{tenantId}/members", false, true),
    COLLABORATOR_LIST("GET …/{tenantId}/collaborators", false, true),
    MEMBER_CHANGE_ROLE("PATCH …/{tenantId}/members/{identityId}", true, true),
    MEMBER_REMOVE("DELETE …/{tenantId}/members/{identityId}", true, true),
    INVITATION_CREATE("POST …/{tenantId}/invitations", true, true),
    INVITATION_LIST("GET …/{tenantId}/invitations", false, true),
    INVITATION_REVOKE("DELETE …/{tenantId}/invitations/{invitationId}", true, true),
    PROJECT_CREATE("POST …/{tenantId}/projects", true, true),
    PROJECT_LIST("GET …/{tenantId}/projects", false, true),
    PROJECT_READ("GET …/{tenantId}/projects/{projectId}", false, true),
    PROJECT_UPDATE("PATCH …/{tenantId}/projects/{projectId}", true, true),
    PROJECT_ARCHIVE("DELETE …/{tenantId}/projects/{projectId}", true, true),
    PROJECT_MEMBER_LIST("GET …/{tenantId}/projects/{projectId}/members", false, true),
    PROJECT_MEMBER_ASSIGN("PUT …/{tenantId}/projects/{projectId}/members/{identityId}", true, true),
    PROJECT_MEMBER_UNASSIGN(
        "DELETE …/{tenantId}/projects/{projectId}/members/{identityId}", true, true),
    PROJECT_HISTORY_READ("GET …/{tenantId}/projects/{projectId}/history", false, true),
    TASK_CREATE("POST …/{tenantId}/projects/{projectId}/tasks", true, true),
    TASK_LIST("GET …/{tenantId}/projects/{projectId}/tasks", false, true),
    TASK_READ("GET …/{tenantId}/projects/{projectId}/tasks/{taskId}", false, true),
    TASK_UPDATE("PATCH …/{tenantId}/projects/{projectId}/tasks/{taskId}", true, true),
    SUMMARY_READ("GET …/{tenantId}/summary", false, true),
    USAGE_READ("GET …/{tenantId}/usage", false, true),
    SUBSCRIPTION_READ("GET …/{tenantId}/subscription", false, true),
    PAYMENT_OPTIONS("GET …/{tenantId}/payment-options", false, true),
    CARD_AUTHENTICATION_OPEN("POST …/{tenantId}/card-authentications", true, true),
    PAYMENT_CREATE("POST …/{tenantId}/payments", true, true),
    PAYMENT_LIST("GET …/{tenantId}/payments", false, true),
    PAYMENT_READ("GET …/{tenantId}/payments/{paymentId}", false, true),
    AUDIT_LIST("GET …/{tenantId}/audit", false, true);

    private final String route;
    private final boolean write;
    private final boolean tenantScoped;

    Action(String route, boolean write, boolean tenantScoped) {
      this.route = route;
      this.write = write;
      this.tenantScoped = tenantScoped;
    }

    String route() {
      return route;
    }

    boolean isWrite() {
      return write;
    }

    boolean isTenantScoped() {
      return tenantScoped;
    }
  }

  /** Uma resposta: o status e, para uma recusa com documento, o seu código estável. */
  enum Outcome {
    OK(200, null, "200"),
    CREATED(201, null, "201"),
    NO_CONTENT(204, null, "204"),
    UNAUTHENTICATED(401, null, "401"),
    CSRF_REFUSED(403, null, "403 CSRF"),
    PERMISSION_DENIED(403, "authorization.permission_denied", "403 permission_denied"),
    TENANT_SUSPENDED(403, "tenant.suspended", "403 tenant.suspended"),
    TENANT_NOT_FOUND(404, "tenant.not_found", "404 tenant.not_found"),
    PROJECT_NOT_FOUND(404, "project.not_found", "404 project.not_found"),
    METHOD_UNAVAILABLE(422, "payment.method_unavailable", "422 payment.method_unavailable");

    private final int status;
    private final String code;
    private final String label;

    Outcome(int status, String code, String label) {
      this.status = status;
      this.code = code;
      this.label = label;
    }

    int status() {
      return status;
    }

    String code() {
      return code;
    }

    String label() {
      return label;
    }

    boolean succeeds() {
      return status < 300;
    }
  }

  private static final Map<Action, Map<Caller, Outcome>> EXPECTED = build();

  private AuthorizationBoundaryExpectations() {}

  static Outcome expected(Action action, Caller caller) {
    return EXPECTED.get(action).get(caller);
  }

  // Ordem das colunas de toda linha de papel: OWNER, ADMIN, MANAGER, MEMBER, VIEWER.
  private static Map<Action, Map<Caller, Outcome>> build() {
    Map<Action, Map<Caller, Outcome>> rows = new EnumMap<>(Action.class);
    Outcome ok = Outcome.OK;
    Outcome no = Outcome.PERMISSION_DENIED;

    // Sem relação com uma organização: qualquer pessoa com sessão, sejam quais forem as
    // memberships.
    roles(rows, Action.SESSION_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.ORGANIZATION_LIST, ok, ok, ok, ok, ok);
    Outcome created = Outcome.CREATED;
    roles(rows, Action.ORGANIZATION_CREATE, created, created, created, created, created);

    // FR-ORG-06 e ORG-03: todo membro lê a organização, só o OWNER a muda.
    roles(rows, Action.ORGANIZATION_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.ORGANIZATION_UPDATE, ok, no, no, no, no);

    // GOV-25, decisão A: listar não é administrar.
    roles(rows, Action.MEMBER_LIST, ok, ok, ok, no, no);
    roles(rows, Action.COLLABORATOR_LIST, ok, ok, ok, ok, no);

    // N1 a N3: OWNER e ADMIN administram membros e convites (um ADMIN, nunca os de um OWNER).
    roles(rows, Action.MEMBER_CHANGE_ROLE, ok, ok, no, no, no);
    Outcome gone = Outcome.NO_CONTENT;
    roles(rows, Action.MEMBER_REMOVE, gone, gone, no, no, no);
    roles(rows, Action.INVITATION_CREATE, created, created, no, no, no);
    roles(rows, Action.INVITATION_LIST, ok, ok, no, no, no); // GOV-29
    roles(rows, Action.INVITATION_REVOKE, gone, gone, no, no, no);

    // FR-PRJ-01 e PRJ-01: OWNER, ADMIN e MANAGER criam projetos; MEMBER e VIEWER não.
    roles(rows, Action.PROJECT_CREATE, created, created, created, no, no);
    // FR-PRJ-03 a FR-PRJ-05 e N4, em um projeto de que ninguém participa: todo papel lista (o seu
    // próprio escopo); só OWNER e ADMIN o leem ou mudam. Para MANAGER, MEMBER e VIEWER ele não
    // existe; MEMBER e VIEWER não mudam projeto nenhum, então são recusados antes da busca.
    Outcome hidden = Outcome.PROJECT_NOT_FOUND;
    roles(rows, Action.PROJECT_LIST, ok, ok, ok, ok, ok);
    roles(rows, Action.PROJECT_READ, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.PROJECT_UPDATE, ok, ok, hidden, no, no);
    // FR-PRJ-07, PRJ-04: arquivar segue mudar.
    roles(rows, Action.PROJECT_ARCHIVE, gone, gone, hidden, no, no);
    // FR-PRJ-06, PRJ-05: quem lê o projeto lista os participantes; gerenciá-los segue mudar o
    // projeto.
    roles(rows, Action.PROJECT_MEMBER_LIST, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.PROJECT_MEMBER_ASSIGN, gone, gone, hidden, no, no);
    roles(rows, Action.PROJECT_MEMBER_UNASSIGN, gone, gone, hidden, no, no);
    // FR-PRJ-09, PRJ-06: OWNER e ADMIN leem o histórico; para o MANAGER, um projeto de que não
    // participa não existe; MEMBER e VIEWER não leem histórico nenhum, então a recusa vem antes.
    roles(rows, Action.PROJECT_HISTORY_READ, ok, ok, hidden, no, no);
    // FR-TSK-01 e FR-TSK-02, TSK-02: em um projeto de que ninguém participa, OWNER e ADMIN criam,
    // listam e leem tarefas; para MANAGER, MEMBER e VIEWER o projeto não existe; MEMBER e VIEWER
    // não criam tarefa em lugar nenhum, então são recusados antes da busca.
    roles(rows, Action.TASK_CREATE, created, created, hidden, no, no);
    roles(rows, Action.TASK_LIST, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.TASK_READ, ok, ok, hidden, hidden, hidden);
    // TSK-03: mudar o título de uma tarefa em um projeto de que ninguém participa. MEMBER e VIEWER
    // nunca mudam detalhes, então são recusados antes da busca; o MANAGER não vê o projeto.
    roles(rows, Action.TASK_UPDATE, ok, ok, hidden, no, no);
    // WEB-05, GOV-41: todo papel lê o resumo, cada um sobre o seu próprio escopo de projetos.
    roles(rows, Action.SUMMARY_READ, ok, ok, ok, ok, ok);
    // ENT-05, decisão D3: todo membro lê o plano, os limites, o consumo e as datas do período.
    roles(rows, Action.USAGE_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.SUBSCRIPTION_READ, ok, ok, ok, ok, ok);
    // PAY-03, PAY-08, PAY-10, FR-PAY-01, FR-PAY-11: o que a organização paga é só do OWNER,
    // inclusive saber por quais meios se pode pagar, ler o pagamento e o histórico dele.
    roles(rows, Action.PAYMENT_OPTIONS, ok, no, no, no, no);
    // PAY-09: o provedor deste contexto não pede cartão, e então não há o que autenticar. A
    // resposta ainda prova o que importa aqui: só o OWNER passa da permissão e chega a essa regra.
    roles(rows, Action.CARD_AUTHENTICATION_OPEN, Outcome.METHOD_UNAVAILABLE, no, no, no, no);
    roles(rows, Action.PAYMENT_CREATE, created, no, no, no, no);
    roles(rows, Action.PAYMENT_LIST, ok, no, no, no, no);
    roles(rows, Action.PAYMENT_READ, ok, no, no, no, no);
    // AUD-03, decisão D7: OWNER e ADMIN leem a trilha (AUDIT_READ); todos os outros são recusados.
    roles(rows, Action.AUDIT_LIST, ok, ok, no, no, no);

    for (Action action : Action.values()) {
      Map<Caller, Outcome> row = rows.get(action);
      Outcome personOutside = action.isTenantScoped() ? null : row.get(Caller.OWNER);
      // ISO-06: sem membership ativa, a organização não existe para quem chama.
      row.put(Caller.OUTSIDER, personOutside == null ? Outcome.TENANT_NOT_FOUND : personOutside);
      row.put(Caller.REVOKED, personOutside == null ? Outcome.TENANT_NOT_FOUND : personOutside);
      // GOV-15: um membro ativo de uma organização suspensa é avisado de que ela está suspensa.
      row.put(Caller.SUSPENDED, personOutside == null ? Outcome.TENANT_SUSPENDED : personOutside);
      // IAM-02: o token CSRF é conferido antes de tudo em uma escrita; sem sessão, nada está
      // autenticado.
      row.put(Caller.ANONYMOUS, Outcome.UNAUTHENTICATED);
      // IAM-05: um token nunca é uma sessão de navegador, vinculado ou não, com scope ou não. Um
      // client nunca tem o cookie CSRF, então as escritas dele param na primeira verificação.
      Outcome client = action.isWrite() ? Outcome.CSRF_REFUSED : Outcome.UNAUTHENTICATED;
      row.put(Caller.SERVICE_PRINCIPAL_LINKED, client);
      row.put(Caller.SERVICE_PRINCIPAL_UNLINKED, client);
      row.put(Caller.SERVICE_PRINCIPAL_WITHOUT_SCOPE, client);
    }
    return rows;
  }

  private static void roles(
      Map<Action, Map<Caller, Outcome>> rows,
      Action action,
      Outcome owner,
      Outcome admin,
      Outcome manager,
      Outcome member,
      Outcome viewer) {
    Map<Caller, Outcome> row = new EnumMap<>(Caller.class);
    row.put(Caller.OWNER, owner);
    row.put(Caller.ADMIN, admin);
    row.put(Caller.MANAGER, manager);
    row.put(Caller.MEMBER, member);
    row.put(Caller.VIEWER, viewer);
    rows.put(action, row);
  }
}
