package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the lookup role ({@code nexus_lookup}) is allowed to own and read, declared object by
 * object ({@code ISO-03}, ADR-013).
 *
 * <p>Why a declaration: the restricted lookups are the only sanctioned path across tenants, before
 * a tenant context exists or, for the routines of the platform, without any. They are safe only
 * while each one is exactly what was reviewed: a named function with a fixed signature and result,
 * reading named columns through read-only policies. The catalog checks ({@link
 * RestrictedLookupCatalog}, {@link TenantIsolationCatalog}) accept what is declared here and report
 * everything else, so a new function, a wider result, an extra column or a write privilege for the
 * lookup role fails the build until someone changes this declaration on purpose, in a reviewed
 * change. There is no exception by schema name or prefix.
 *
 * @param functions approved lookup functions: identity signature as {@code schema.name(argument
 *     types)} mapped to the result exactly as {@code pg_get_function_result} prints it; pinning the
 *     result makes a function that returns more columns a violation
 * @param readableColumns per table of the data schema, the only columns the lookup role may read
 * @param otherExecutors the functions that the runtime role may not execute, each with the only
 *     role that may; every other function is for the runtime role alone
 */
public record ApprovedLookupAccess(
    Map<String, String> functions,
    Map<String, Set<String>> readableColumns,
    Map<String, String> otherExecutors) {

  /** The only policy shape the lookup role may receive: read-only, for itself alone. */
  static final String READ_POLICY_COMMAND = "r";

  /**
   * Stored form of {@code using (true)}. The policy does not narrow rows because the function does:
   * the lookup role only ever runs inside the approved functions, whose {@code WHERE} clause is the
   * restriction. Column grants narrow what a defect in a function could reveal.
   */
  static final String READ_POLICY_EXPRESSION = "true";

  /** Nothing approved: no lookup function exists and the lookup role reads nothing. */
  public static final ApprovedLookupAccess NONE = new ApprovedLookupAccess(Map.of(), Map.of());

  /**
   * What the migrated application schema may contain. Adding an entry is a security decision and
   * needs its own review, in the same change that creates the function or the grant.
   *
   * <ul>
   *   <li>{@code lookup.identity_of_principal}: the internal identifier of one authenticated
   *       principal, needed to register and resolve identities without giving the runtime role any
   *       read access to {@code identities} ({@code IAM-04}).
   *   <li>{@code lookup.memberships_of_principal}: the active memberships of one authenticated
   *       principal (organization, role, organization status), the only way to learn which
   *       organizations a person belongs to before a tenant context exists ({@code ORG-06}, {@code
   *       ISO-03}).
   *   <li>{@code lookup.organizations_of_principal}: the organizations where one authenticated
   *       principal holds an active membership, with name, slug, status and role, for the list of
   *       the person's own organizations ({@code ORG-03}, UC-ORG-02) in one statement.
   *   <li>{@code lookup.display_names}: the display names of the given identities that are active
   *       members of the organization of the current transaction ({@code GOV-27}, ADR-015), for a
   *       page of members in one statement.
   *   <li>{@code lookup.service_principal_link}: whether one service principal has an active link
   *       to the one organization asked for, with that organization's status, and nothing about any
   *       other organization ({@code IAM-05}, ADR-016). {@code service_principal_links (tenant_id,
   *       issuer, subject, status)} is what it reads; no timestamps.
   *   <li>{@code lookup.invitation_by_token_hash}: the organization and identifier of the one
   *       invitation that carries exactly the given SHA-256, for the acceptance of an invitation by
   *       someone who is not a member yet ({@code ACC-04}); never the hash, the address or the
   *       status. {@code invitations (tenant_id, id, token_hash)} is what it reads.
   *   <li>{@code lookup.missing_changesets}: which of the changelog entries the application passes
   *       ({@code id::author}) are not applied, so the application refuses to start on a schema
   *       behind its code without reading the migration history ({@code GOV-36}). {@code
   *       databasechangelog (id, author)} is what it reads; nothing else of the history.
   *   <li>{@code lookup.migration_lock_held}: whether Liquibase's lock is held, one boolean, so the
   *       running application reports a stuck migration job ({@code OBS-07}). {@code
   *       databasechangeloglock (locked)} is what it reads: never who holds it, nor since when.
   *   <li>{@code lookup.payments_to_check}: the payments, of any organization, that are due to be
   *       asked about at the provider ({@code PAY-06}). It lists work instead of answering about
   *       something the caller names, so it is bounded and returns two identifiers and nothing
   *       about the payment. {@code payment_checks (tenant_id, payment_id, next_check_at)} is what
   *       it reads.
   *   <li>{@code lookup.overdue_payments}: how many payments have been without an outcome for too
   *       long, one number for the platform ({@code PAY-06}, {@code OBS-02}). {@code payments
   *       (status, created_at, expires_at)} is what it reads: never whose, how much or which
   *       charge.
   *   <li>{@code lookup.untreated_divergences}: how much money that did not fit its payment waits
   *       for a person, one number for the platform ({@code PAY-06}, {@code OBS-02}). {@code
   *       payment_divergences (tenant_id, id)} and {@code payment_treatments (tenant_id,
   *       divergence_id)} are what it reads.
   *   <li>{@code lookup.payments_to_treat}: which payments, of any organization, wait for a person,
   *       bounded, with identifiers, reason and instant ({@code PAY-06}, {@code GOV-39}). It is the
   *       work list of the operators, so the only role that executes it is the owner of their
   *       functions ({@link ApprovedOperatorAccess#PAYMENT_OPERATIONS}), which answers to an active
   *       operator; the application cannot ask. {@code payment_divergences (tenant_id, id,
   *       payment_id, reason, detected_at)}, {@code payment_treatments (tenant_id, divergence_id)}
   *       and {@code payments (tenant_id, id, status, created_at, expires_at)} are what it reads.
   *   <li>{@code lookup.expirations_to_record}: the organizations that have a paid period which
   *       ended and is not in their audit trail yet ({@code PAY-06}, ADR-012). Like {@code
   *       payments_to_check}, it lists work, so it is bounded; it returns the organization and
   *       nothing about the period. {@code subscriptions (tenant_id, status, ends_at,
   *       expiration_recorded_at)} is what it reads: never which plan, nor which payment.
   *   <li>{@code lookup.payment_of_charge}: which payment has exactly the given charge at the given
   *       provider ({@code PAY-05}). A notification cannot be trusted to name an organization, so
   *       the organization comes from what the platform associated to the charge. It returns two
   *       identifiers and nothing about the payment. {@code payments (provider,
   *       provider_reference)} is what it compares with, and never what it answers.
   *   <li>{@code lookup.payment_by_identifier}: the organization of the one payment, made with the
   *       given provider, that has the given identifier ({@code PAY-05}): how the notification of a
   *       charge that this platform never heard of reaches its payment.
   *   <li>{@code identities (id, issuer, subject, display_name)}: what the principal functions and
   *       the display name function read.
   *   <li>{@code tenants (id, status, name, slug)} and {@code memberships (tenant_id, identity_id,
   *       role, status)}: what the membership and organization lookups read, and nothing more: no
   *       version, no timestamps. Name and slug were added with the organization lookup.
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
              Map.entry("payment_treatments", Set.of("tenant_id", "divergence_id")),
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

  /** Functions for the runtime role alone, as almost every lookup is. */
  public ApprovedLookupAccess(
      Map<String, String> functions, Map<String, Set<String>> readableColumns) {
    this(functions, readableColumns, Map.of());
  }

  /** The only role that may execute {@code signature}. */
  String executorOf(String signature) {
    return otherExecutors.getOrDefault(signature, PostgresTestDatabase.RUNTIME_ROLE);
  }

  /** Whether {@code role} executes some lookup, and so needs to reach the schema of the lookups. */
  boolean mayUseTheSchema(String role) {
    return role.equals(PostgresTestDatabase.RUNTIME_ROLE) || otherExecutors.containsValue(role);
  }

  boolean allowsRead(String table, String column) {
    return readableColumns.getOrDefault(table, Set.of()).contains(column);
  }

  /** A policy is accepted only on a declared table, for SELECT, permissive and unconditional. */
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
