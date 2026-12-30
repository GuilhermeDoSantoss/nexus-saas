package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.EnumMap;
import java.util.Map;

/**
 * The expected answer of every browser route of the product for every kind of caller ({@code
 * ACC-05}): the oracle that {@link AuthorizationBoundaryHttpIntegrationTest} proves over HTTP and
 * that {@code docs/security/AUTHORIZATION_EVIDENCE.md} reproduces cell by cell ({@link
 * AuthorizationEvidenceDocumentTest}).
 *
 * <p>Written by hand from the approved decisions, never computed from the production matrix: the
 * role cells come from {@code GOV-05}, {@code GOV-16}, {@code GOV-25} and {@code GOV-29}; the
 * tenant answers from {@code ISO-06} and {@code GOV-15}; the credential answers from {@code IAM-02}
 * and {@code IAM-05}. A regression in the matrix, the resolver or the security chains makes the
 * application disagree with this table, which is the point: deriving it from the code would make
 * the suite agree with any bug.
 *
 * <p>Every write is aimed at a target an ADMIN may act on (a VIEWER member made MEMBER, a VIEWER
 * removed, a MEMBER invited or uninvited, a project created well within the plan's quota, a project
 * nobody is assigned to read, rename or archive), so the rows measure the matrix and not the
 * special rules about OWNERs, quotas or assignments, which the escalation scenarios of the same
 * suite and the project suites cover one by one.
 */
final class AuthorizationBoundaryExpectations {

  /** Who calls: the five roles of organization A and every caller that must not reach it. */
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

  /** Every browser route of the product, with the request the suite sends. */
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
    TASK_CREATE("POST …/{tenantId}/projects/{projectId}/tasks", true, true),
    TASK_LIST("GET …/{tenantId}/projects/{projectId}/tasks", false, true),
    TASK_READ("GET …/{tenantId}/projects/{projectId}/tasks/{taskId}", false, true),
    TASK_UPDATE("PATCH …/{tenantId}/projects/{projectId}/tasks/{taskId}", true, true),
    SUMMARY_READ("GET …/{tenantId}/summary", false, true),
    USAGE_READ("GET …/{tenantId}/usage", false, true),
    SUBSCRIPTION_READ("GET …/{tenantId}/subscription", false, true),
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

  /** An answer: the status and, for a refusal with a document, its stable code. */
  enum Outcome {
    OK(200, null, "200"),
    CREATED(201, null, "201"),
    NO_CONTENT(204, null, "204"),
    UNAUTHENTICATED(401, null, "401"),
    CSRF_REFUSED(403, null, "403 CSRF"),
    PERMISSION_DENIED(403, "authorization.permission_denied", "403 permission_denied"),
    TENANT_SUSPENDED(403, "tenant.suspended", "403 tenant.suspended"),
    TENANT_NOT_FOUND(404, "tenant.not_found", "404 tenant.not_found"),
    PROJECT_NOT_FOUND(404, "project.not_found", "404 project.not_found");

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

  // Column order of every role row: OWNER, ADMIN, MANAGER, MEMBER, VIEWER.
  private static Map<Action, Map<Caller, Outcome>> build() {
    Map<Action, Map<Caller, Outcome>> rows = new EnumMap<>(Action.class);
    Outcome ok = Outcome.OK;
    Outcome no = Outcome.PERMISSION_DENIED;

    // Not tied to an organization: any signed-in person, whatever their memberships.
    roles(rows, Action.SESSION_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.ORGANIZATION_LIST, ok, ok, ok, ok, ok);
    Outcome created = Outcome.CREATED;
    roles(rows, Action.ORGANIZATION_CREATE, created, created, created, created, created);

    // FR-ORG-06 and ORG-03: every member reads the organization, only the OWNER changes it.
    roles(rows, Action.ORGANIZATION_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.ORGANIZATION_UPDATE, ok, no, no, no, no);

    // GOV-25 decision A: listing is not administering.
    roles(rows, Action.MEMBER_LIST, ok, ok, ok, no, no);
    roles(rows, Action.COLLABORATOR_LIST, ok, ok, ok, ok, no);

    // N1 to N3: OWNER and ADMIN administer members and invitations (an ADMIN never for an OWNER).
    roles(rows, Action.MEMBER_CHANGE_ROLE, ok, ok, no, no, no);
    Outcome gone = Outcome.NO_CONTENT;
    roles(rows, Action.MEMBER_REMOVE, gone, gone, no, no, no);
    roles(rows, Action.INVITATION_CREATE, created, created, no, no, no);
    roles(rows, Action.INVITATION_LIST, ok, ok, no, no, no); // GOV-29
    roles(rows, Action.INVITATION_REVOKE, gone, gone, no, no, no);

    // FR-PRJ-01 and PRJ-01: OWNER, ADMIN and MANAGER create projects; MEMBER and VIEWER do not.
    roles(rows, Action.PROJECT_CREATE, created, created, created, no, no);
    // FR-PRJ-03 to FR-PRJ-05 and N4, on a project nobody is assigned to: every role lists (its own
    // scope); only OWNER and ADMIN read or change it. For MANAGER, MEMBER and VIEWER it does not
    // exist; MEMBER and VIEWER change no project at all, so they are refused before looking.
    Outcome hidden = Outcome.PROJECT_NOT_FOUND;
    roles(rows, Action.PROJECT_LIST, ok, ok, ok, ok, ok);
    roles(rows, Action.PROJECT_READ, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.PROJECT_UPDATE, ok, ok, hidden, no, no);
    // FR-PRJ-07, PRJ-04: archiving follows changing.
    roles(rows, Action.PROJECT_ARCHIVE, gone, gone, hidden, no, no);
    // FR-PRJ-06, PRJ-05: whoever reads the project lists its members; managing them follows
    // changing the project.
    roles(rows, Action.PROJECT_MEMBER_LIST, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.PROJECT_MEMBER_ASSIGN, gone, gone, hidden, no, no);
    roles(rows, Action.PROJECT_MEMBER_UNASSIGN, gone, gone, hidden, no, no);
    // FR-TSK-01 and FR-TSK-02, TSK-02: in a project nobody is assigned to, OWNER and ADMIN create,
    // list and read tasks; for MANAGER, MEMBER and VIEWER the project does not exist; MEMBER and
    // VIEWER create no task anywhere, so they are refused before looking.
    roles(rows, Action.TASK_CREATE, created, created, hidden, no, no);
    roles(rows, Action.TASK_LIST, ok, ok, hidden, hidden, hidden);
    roles(rows, Action.TASK_READ, ok, ok, hidden, hidden, hidden);
    // TSK-03: changing the title of a task in a project nobody is assigned to. MEMBER and VIEWER
    // never change details, so they are refused before looking; MANAGER does not see the project.
    roles(rows, Action.TASK_UPDATE, ok, ok, hidden, no, no);
    // WEB-05, GOV-41: every role reads the summary, each over its own scope of projects.
    roles(rows, Action.SUMMARY_READ, ok, ok, ok, ok, ok);
    // ENT-05, decision D3: every member reads the plan, limits, usage and period dates.
    roles(rows, Action.USAGE_READ, ok, ok, ok, ok, ok);
    roles(rows, Action.SUBSCRIPTION_READ, ok, ok, ok, ok, ok);
    // PAY-03, PAY-10, FR-PAY-01, FR-PAY-11: what the organization pays is the OWNER's alone,
    // reading it and its history included.
    roles(rows, Action.PAYMENT_CREATE, created, no, no, no, no);
    roles(rows, Action.PAYMENT_LIST, ok, no, no, no, no);
    roles(rows, Action.PAYMENT_READ, ok, no, no, no, no);
    // AUD-03, decision D7: OWNER and ADMIN read the trail (AUDIT_READ); everyone else is refused.
    roles(rows, Action.AUDIT_LIST, ok, ok, no, no, no);

    for (Action action : Action.values()) {
      Map<Caller, Outcome> row = rows.get(action);
      Outcome personOutside = action.isTenantScoped() ? null : row.get(Caller.OWNER);
      // ISO-06: without an active membership the organization does not exist for the caller.
      row.put(Caller.OUTSIDER, personOutside == null ? Outcome.TENANT_NOT_FOUND : personOutside);
      row.put(Caller.REVOKED, personOutside == null ? Outcome.TENANT_NOT_FOUND : personOutside);
      // GOV-15: an active member of a suspended organization is told it is suspended.
      row.put(Caller.SUSPENDED, personOutside == null ? Outcome.TENANT_SUSPENDED : personOutside);
      // IAM-02: the CSRF token is checked before anything else on a write; without a session
      // nothing is authenticated.
      row.put(Caller.ANONYMOUS, Outcome.UNAUTHENTICATED);
      // IAM-05: a token is never a browser session, linked or not, with a scope or not. A client
      // never holds the CSRF cookie, so its writes stop at the first check.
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
