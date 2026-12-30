package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The complete inventory of what each application role can <em>effectively</em> do with the
 * persistent objects of the application schemas ({@code ISO-04}).
 *
 * <p>The catalog verifiers ({@code TenantIsolationCatalog}, {@code GlobalTableCatalog}, {@code
 * RestrictedLookupCatalog}) read access control lists and compare them with declarations, rule by
 * rule. This test asks PostgreSQL the other question: through every path it knows (a direct grant,
 * a column grant, {@code PUBLIC}, membership in another role), what may {@code nexus_app}, {@code
 * nexus_lookup}, {@code nexus_profile_writer} (ADR-015), {@code nexus_lifecycle} and {@code
 * nexus_platform_operator} (GOV-35), {@code nexus_payment_operations} and {@code
 * nexus_payment_operator} (PAY-06) and {@code PUBLIC} do with each table, column, function and
 * schema of {@code public}, {@code lookup} and {@code identity_profile}? The answer is compared,
 * line by line and in both directions, with the inventory below. A privilege gained by any route (a
 * careless {@code GRANT ... TO PUBLIC}, a role membership, a default privilege) or lost by a
 * migration fails here, even if it slipped past a declaration.
 *
 * <p>Row-Level Security is not part of this inventory: these are the statements a role may run;
 * which rows they reach is decided by the policies, proven by the isolation suites. Database-level
 * privileges ({@code CONNECT}, {@code TEMPORARY}) depend on how the test container created the
 * database and are proven by {@code DatabaseFoundationIntegrationTest} instead.
 *
 * <p>Changing this list is a security decision: a new line must come with the migration that grants
 * it, its declaration in the catalog verifiers, and the reason in the architecture documentation.
 */
@IntegrationTest
class EffectivePrivilegeInventoryIntegrationTest {

  /**
   * Effective privileges, one per line: {@code <role> <object> <privilege>}. A table-level
   * privilege is listed once on the table; column lines appear only where the role has the
   * privilege on some columns and not on the whole table.
   */
  private static final String EXPECTED =
      """
      nexus_app audit_events.action INSERT
      nexus_app audit_events.action SELECT
      nexus_app audit_events.actor_identity_id INSERT
      nexus_app audit_events.actor_identity_id SELECT
      nexus_app audit_events.actor_kind SELECT
      nexus_app audit_events.correlation_id INSERT
      nexus_app audit_events.id INSERT
      nexus_app audit_events.id SELECT
      nexus_app audit_events.new_role INSERT
      nexus_app audit_events.new_role SELECT
      nexus_app audit_events.occurred_at SELECT
      nexus_app audit_events.previous_role INSERT
      nexus_app audit_events.previous_role SELECT
      nexus_app audit_events.resource_id INSERT
      nexus_app audit_events.resource_id SELECT
      nexus_app audit_events.resource_type INSERT
      nexus_app audit_events.resource_type SELECT
      nexus_app audit_events.tenant_id INSERT
      nexus_app audit_events.tenant_id SELECT
      nexus_app identities.id INSERT
      nexus_app identities.issuer INSERT
      nexus_app identities.subject INSERT
      nexus_app identity_profile.record_display_name EXECUTE
      nexus_app invitations.accepted_by SELECT
      nexus_app invitations.accepted_by UPDATE
      nexus_app invitations.created_at INSERT
      nexus_app invitations.created_at SELECT
      nexus_app invitations.email INSERT
      nexus_app invitations.email SELECT
      nexus_app invitations.expires_at INSERT
      nexus_app invitations.expires_at SELECT
      nexus_app invitations.id INSERT
      nexus_app invitations.id SELECT
      nexus_app invitations.invited_by INSERT
      nexus_app invitations.invited_by SELECT
      nexus_app invitations.role INSERT
      nexus_app invitations.role SELECT
      nexus_app invitations.status SELECT
      nexus_app invitations.status UPDATE
      nexus_app invitations.tenant_id INSERT
      nexus_app invitations.tenant_id SELECT
      nexus_app invitations.token_hash INSERT
      nexus_app lookup.display_names EXECUTE
      nexus_app lookup.expirations_to_record EXECUTE
      nexus_app lookup.identity_of_principal EXECUTE
      nexus_app lookup.invitation_by_token_hash EXECUTE
      nexus_app lookup.memberships_of_principal EXECUTE
      nexus_app lookup.migration_lock_held EXECUTE
      nexus_app lookup.missing_changesets EXECUTE
      nexus_app lookup.organizations_of_principal EXECUTE
      nexus_app lookup.overdue_payments EXECUTE
      nexus_app lookup.payment_by_identifier EXECUTE
      nexus_app lookup.payment_of_charge EXECUTE
      nexus_app lookup.payments_to_check EXECUTE
      nexus_app lookup.provisioning_result EXECUTE
      nexus_app lookup.service_principal_link EXECUTE
      nexus_app lookup.untreated_divergences EXECUTE
      nexus_app memberships SELECT
      nexus_app memberships.identity_id INSERT
      nexus_app memberships.role INSERT
      nexus_app memberships.role UPDATE
      nexus_app memberships.status UPDATE
      nexus_app memberships.tenant_id INSERT
      nexus_app payment_checks.checked_at SELECT
      nexus_app payment_checks.checked_at UPDATE
      nexus_app payment_checks.located_at SELECT
      nexus_app payment_checks.located_charge SELECT
      nexus_app payment_checks.next_check_at SELECT
      nexus_app payment_checks.next_check_at UPDATE
      nexus_app payment_checks.payment_id INSERT
      nexus_app payment_checks.payment_id SELECT
      nexus_app payment_checks.tenant_id INSERT
      nexus_app payment_checks.tenant_id SELECT
      nexus_app payment_divergences.amount_cents INSERT
      nexus_app payment_divergences.amount_cents SELECT
      nexus_app payment_divergences.currency INSERT
      nexus_app payment_divergences.currency SELECT
      nexus_app payment_divergences.detected_at SELECT
      nexus_app payment_divergences.id INSERT
      nexus_app payment_divergences.id SELECT
      nexus_app payment_divergences.payment_id INSERT
      nexus_app payment_divergences.payment_id SELECT
      nexus_app payment_divergences.provider_reference INSERT
      nexus_app payment_divergences.reason INSERT
      nexus_app payment_divergences.reason SELECT
      nexus_app payment_divergences.tenant_id INSERT
      nexus_app payment_divergences.tenant_id SELECT
      nexus_app payment_notifications SELECT
      nexus_app payment_notifications.answered_at UPDATE
      nexus_app payment_notifications.payment_id INSERT
      nexus_app payment_notifications.provider_reference INSERT
      nexus_app payment_notifications.received_at UPDATE
      nexus_app payment_notifications.tenant_id INSERT
      nexus_app payment_status_changes.changed_at INSERT
      nexus_app payment_status_changes.from_status INSERT
      nexus_app payment_status_changes.payment_id INSERT
      nexus_app payment_status_changes.tenant_id INSERT
      nexus_app payment_status_changes.to_status INSERT
      nexus_app payment_status_changes.version INSERT
      nexus_app payment_treatments.divergence_id SELECT
      nexus_app payment_treatments.kind SELECT
      nexus_app payment_treatments.outcome SELECT
      nexus_app payment_treatments.payment_id SELECT
      nexus_app payment_treatments.tenant_id SELECT
      nexus_app payment_treatments.treated_at SELECT
      nexus_app payments.amount_cents INSERT
      nexus_app payments.amount_cents SELECT
      nexus_app payments.confirmed_at SELECT
      nexus_app payments.confirmed_at UPDATE
      nexus_app payments.created_at SELECT
      nexus_app payments.currency INSERT
      nexus_app payments.currency SELECT
      nexus_app payments.expires_at INSERT
      nexus_app payments.expires_at SELECT
      nexus_app payments.expires_at UPDATE
      nexus_app payments.id INSERT
      nexus_app payments.id SELECT
      nexus_app payments.idempotency_key INSERT
      nexus_app payments.idempotency_key SELECT
      nexus_app payments.method INSERT
      nexus_app payments.method SELECT
      nexus_app payments.payload_hash INSERT
      nexus_app payments.payload_hash SELECT
      nexus_app payments.period_days INSERT
      nexus_app payments.period_days SELECT
      nexus_app payments.pix_code SELECT
      nexus_app payments.pix_code UPDATE
      nexus_app payments.plan_code INSERT
      nexus_app payments.plan_code SELECT
      nexus_app payments.provider INSERT
      nexus_app payments.provider SELECT
      nexus_app payments.provider_reference SELECT
      nexus_app payments.provider_reference UPDATE
      nexus_app payments.requested_by INSERT
      nexus_app payments.requested_by SELECT
      nexus_app payments.status SELECT
      nexus_app payments.status UPDATE
      nexus_app payments.tenant_id INSERT
      nexus_app payments.tenant_id SELECT
      nexus_app payments.updated_at SELECT
      nexus_app payments.version SELECT
      nexus_app plans.active_project_limit SELECT
      nexus_app plans.code SELECT
      nexus_app plans.currency SELECT
      nexus_app plans.period_days SELECT
      nexus_app plans.price_cents SELECT
      nexus_app plans.requires_payment SELECT
      nexus_app project_members DELETE
      nexus_app project_members.assigned_at SELECT
      nexus_app project_members.identity_id INSERT
      nexus_app project_members.identity_id SELECT
      nexus_app project_members.project_id INSERT
      nexus_app project_members.project_id SELECT
      nexus_app project_members.tenant_id INSERT
      nexus_app project_members.tenant_id SELECT
      nexus_app projects.created_at SELECT
      nexus_app projects.created_by INSERT
      nexus_app projects.created_by SELECT
      nexus_app projects.description INSERT
      nexus_app projects.description SELECT
      nexus_app projects.description UPDATE
      nexus_app projects.id INSERT
      nexus_app projects.id SELECT
      nexus_app projects.name INSERT
      nexus_app projects.name SELECT
      nexus_app projects.name UPDATE
      nexus_app projects.status SELECT
      nexus_app projects.status UPDATE
      nexus_app projects.tenant_id INSERT
      nexus_app projects.tenant_id SELECT
      nexus_app projects.updated_at SELECT
      nexus_app projects.version SELECT
      nexus_app provisioning_requests.idempotency_key INSERT
      nexus_app provisioning_requests.identity_id INSERT
      nexus_app provisioning_requests.operation INSERT
      nexus_app provisioning_requests.organization_id INSERT
      nexus_app provisioning_requests.payload_hash INSERT
      nexus_app schema identity_profile USAGE
      nexus_app schema lookup USAGE
      nexus_app schema public USAGE
      nexus_app subscriptions.ends_at INSERT
      nexus_app subscriptions.ends_at SELECT
      nexus_app subscriptions.expiration_recorded_at SELECT
      nexus_app subscriptions.expiration_recorded_at UPDATE
      nexus_app subscriptions.id INSERT
      nexus_app subscriptions.id SELECT
      nexus_app subscriptions.payment_id INSERT
      nexus_app subscriptions.plan_code INSERT
      nexus_app subscriptions.plan_code SELECT
      nexus_app subscriptions.starts_at INSERT
      nexus_app subscriptions.starts_at SELECT
      nexus_app subscriptions.status SELECT
      nexus_app subscriptions.tenant_id INSERT
      nexus_app subscriptions.tenant_id SELECT
      nexus_app tasks.assignee_identity_id INSERT
      nexus_app tasks.assignee_identity_id SELECT
      nexus_app tasks.assignee_identity_id UPDATE
      nexus_app tasks.created_at SELECT
      nexus_app tasks.created_by INSERT
      nexus_app tasks.created_by SELECT
      nexus_app tasks.description INSERT
      nexus_app tasks.description SELECT
      nexus_app tasks.description UPDATE
      nexus_app tasks.due_date INSERT
      nexus_app tasks.due_date SELECT
      nexus_app tasks.due_date UPDATE
      nexus_app tasks.id INSERT
      nexus_app tasks.id SELECT
      nexus_app tasks.project_id INSERT
      nexus_app tasks.project_id SELECT
      nexus_app tasks.status SELECT
      nexus_app tasks.status UPDATE
      nexus_app tasks.tenant_id INSERT
      nexus_app tasks.tenant_id SELECT
      nexus_app tasks.title INSERT
      nexus_app tasks.title SELECT
      nexus_app tasks.title UPDATE
      nexus_app tasks.updated_at SELECT
      nexus_app tasks.version SELECT
      nexus_app tenants SELECT
      nexus_app tenants.id INSERT
      nexus_app tenants.name INSERT
      nexus_app tenants.name UPDATE
      nexus_app tenants.slug INSERT
      nexus_app tenants.version UPDATE
      nexus_app usage.active_projects SELECT
      nexus_app usage.active_projects UPDATE
      nexus_app usage.tenant_id INSERT
      nexus_app usage.tenant_id SELECT
      nexus_app usage.updated_at UPDATE
      nexus_lifecycle audit_events.action INSERT
      nexus_lifecycle audit_events.actor_identity_id INSERT
      nexus_lifecycle audit_events.actor_kind INSERT
      nexus_lifecycle audit_events.correlation_id INSERT
      nexus_lifecycle audit_events.id INSERT
      nexus_lifecycle audit_events.occurred_at INSERT
      nexus_lifecycle audit_events.resource_id INSERT
      nexus_lifecycle audit_events.resource_type INSERT
      nexus_lifecycle audit_events.tenant_id INSERT
      nexus_lifecycle organization_status_changes.changed_at INSERT
      nexus_lifecycle organization_status_changes.changed_at SELECT
      nexus_lifecycle organization_status_changes.from_status INSERT
      nexus_lifecycle organization_status_changes.from_status SELECT
      nexus_lifecycle organization_status_changes.id INSERT
      nexus_lifecycle organization_status_changes.id SELECT
      nexus_lifecycle organization_status_changes.operator_id INSERT
      nexus_lifecycle organization_status_changes.operator_id SELECT
      nexus_lifecycle organization_status_changes.reason INSERT
      nexus_lifecycle organization_status_changes.reason SELECT
      nexus_lifecycle organization_status_changes.reference INSERT
      nexus_lifecycle organization_status_changes.reference SELECT
      nexus_lifecycle organization_status_changes.tenant_id INSERT
      nexus_lifecycle organization_status_changes.tenant_id SELECT
      nexus_lifecycle organization_status_changes.to_status INSERT
      nexus_lifecycle organization_status_changes.to_status SELECT
      nexus_lifecycle platform_operators.db_login SELECT
      nexus_lifecycle platform_operators.handle SELECT
      nexus_lifecycle platform_operators.id SELECT
      nexus_lifecycle platform_operators.status SELECT
      nexus_lifecycle platform_operators.status UPDATE
      nexus_lifecycle public.change_organization_status EXECUTE
      nexus_lifecycle public.organization_lifecycle_history EXECUTE
      nexus_lifecycle public.organization_lifecycle_status EXECUTE
      nexus_lifecycle schema public USAGE
      nexus_lifecycle tenants.id SELECT
      nexus_lifecycle tenants.status SELECT
      nexus_lifecycle tenants.status UPDATE
      nexus_lifecycle tenants.suspended_at SELECT
      nexus_lifecycle tenants.suspended_at UPDATE
      nexus_lifecycle tenants.suspension_reason SELECT
      nexus_lifecycle tenants.suspension_reason UPDATE
      nexus_lifecycle tenants.version SELECT
      nexus_lifecycle tenants.version UPDATE
      nexus_lookup databasechangelog.author SELECT
      nexus_lookup databasechangelog.id SELECT
      nexus_lookup databasechangeloglock.locked SELECT
      nexus_lookup identities.display_name SELECT
      nexus_lookup identities.id SELECT
      nexus_lookup identities.issuer SELECT
      nexus_lookup identities.subject SELECT
      nexus_lookup invitations.id SELECT
      nexus_lookup invitations.tenant_id SELECT
      nexus_lookup invitations.token_hash SELECT
      nexus_lookup lookup.display_names EXECUTE
      nexus_lookup lookup.expirations_to_record EXECUTE
      nexus_lookup lookup.identity_of_principal EXECUTE
      nexus_lookup lookup.invitation_by_token_hash EXECUTE
      nexus_lookup lookup.memberships_of_principal EXECUTE
      nexus_lookup lookup.migration_lock_held EXECUTE
      nexus_lookup lookup.missing_changesets EXECUTE
      nexus_lookup lookup.organizations_of_principal EXECUTE
      nexus_lookup lookup.overdue_payments EXECUTE
      nexus_lookup lookup.payment_by_identifier EXECUTE
      nexus_lookup lookup.payment_of_charge EXECUTE
      nexus_lookup lookup.payments_to_check EXECUTE
      nexus_lookup lookup.payments_to_treat EXECUTE
      nexus_lookup lookup.provisioning_result EXECUTE
      nexus_lookup lookup.service_principal_link EXECUTE
      nexus_lookup lookup.untreated_divergences EXECUTE
      nexus_lookup memberships.identity_id SELECT
      nexus_lookup memberships.role SELECT
      nexus_lookup memberships.status SELECT
      nexus_lookup memberships.tenant_id SELECT
      nexus_lookup payment_checks.next_check_at SELECT
      nexus_lookup payment_checks.payment_id SELECT
      nexus_lookup payment_checks.tenant_id SELECT
      nexus_lookup payment_divergences.detected_at SELECT
      nexus_lookup payment_divergences.id SELECT
      nexus_lookup payment_divergences.payment_id SELECT
      nexus_lookup payment_divergences.reason SELECT
      nexus_lookup payment_divergences.tenant_id SELECT
      nexus_lookup payment_treatments.divergence_id SELECT
      nexus_lookup payment_treatments.tenant_id SELECT
      nexus_lookup payments.created_at SELECT
      nexus_lookup payments.expires_at SELECT
      nexus_lookup payments.id SELECT
      nexus_lookup payments.provider SELECT
      nexus_lookup payments.provider_reference SELECT
      nexus_lookup payments.status SELECT
      nexus_lookup payments.tenant_id SELECT
      nexus_lookup provisioning_requests.idempotency_key SELECT
      nexus_lookup provisioning_requests.identity_id SELECT
      nexus_lookup provisioning_requests.operation SELECT
      nexus_lookup provisioning_requests.organization_id SELECT
      nexus_lookup provisioning_requests.payload_hash SELECT
      nexus_lookup schema public USAGE
      nexus_lookup service_principal_links.issuer SELECT
      nexus_lookup service_principal_links.status SELECT
      nexus_lookup service_principal_links.subject SELECT
      nexus_lookup service_principal_links.tenant_id SELECT
      nexus_lookup subscriptions.ends_at SELECT
      nexus_lookup subscriptions.expiration_recorded_at SELECT
      nexus_lookup subscriptions.status SELECT
      nexus_lookup subscriptions.tenant_id SELECT
      nexus_lookup tenants.id SELECT
      nexus_lookup tenants.name SELECT
      nexus_lookup tenants.slug SELECT
      nexus_lookup tenants.status SELECT
      nexus_payment_operations audit_events.action INSERT
      nexus_payment_operations audit_events.actor_identity_id INSERT
      nexus_payment_operations audit_events.actor_kind INSERT
      nexus_payment_operations audit_events.correlation_id INSERT
      nexus_payment_operations audit_events.id INSERT
      nexus_payment_operations audit_events.occurred_at INSERT
      nexus_payment_operations audit_events.resource_id INSERT
      nexus_payment_operations audit_events.resource_type INSERT
      nexus_payment_operations audit_events.tenant_id INSERT
      nexus_payment_operations lookup.payments_to_treat EXECUTE
      nexus_payment_operations payment_checks.located_at UPDATE
      nexus_payment_operations payment_checks.located_charge SELECT
      nexus_payment_operations payment_checks.located_charge UPDATE
      nexus_payment_operations payment_checks.next_check_at SELECT
      nexus_payment_operations payment_checks.next_check_at UPDATE
      nexus_payment_operations payment_checks.payment_id SELECT
      nexus_payment_operations payment_checks.tenant_id SELECT
      nexus_payment_operations payment_divergences.amount_cents SELECT
      nexus_payment_operations payment_divergences.currency SELECT
      nexus_payment_operations payment_divergences.detected_at SELECT
      nexus_payment_operations payment_divergences.id SELECT
      nexus_payment_operations payment_divergences.payment_id SELECT
      nexus_payment_operations payment_divergences.provider_reference SELECT
      nexus_payment_operations payment_divergences.reason SELECT
      nexus_payment_operations payment_divergences.tenant_id SELECT
      nexus_payment_operations payment_status_changes.changed_at INSERT
      nexus_payment_operations payment_status_changes.changed_at SELECT
      nexus_payment_operations payment_status_changes.from_status INSERT
      nexus_payment_operations payment_status_changes.from_status SELECT
      nexus_payment_operations payment_status_changes.payment_id INSERT
      nexus_payment_operations payment_status_changes.payment_id SELECT
      nexus_payment_operations payment_status_changes.tenant_id INSERT
      nexus_payment_operations payment_status_changes.tenant_id SELECT
      nexus_payment_operations payment_status_changes.to_status INSERT
      nexus_payment_operations payment_status_changes.to_status SELECT
      nexus_payment_operations payment_status_changes.version INSERT
      nexus_payment_operations payment_status_changes.version SELECT
      nexus_payment_operations payment_treatments.divergence_id INSERT
      nexus_payment_operations payment_treatments.divergence_id SELECT
      nexus_payment_operations payment_treatments.id INSERT
      nexus_payment_operations payment_treatments.id SELECT
      nexus_payment_operations payment_treatments.kind INSERT
      nexus_payment_operations payment_treatments.kind SELECT
      nexus_payment_operations payment_treatments.operator_id INSERT
      nexus_payment_operations payment_treatments.operator_id SELECT
      nexus_payment_operations payment_treatments.outcome INSERT
      nexus_payment_operations payment_treatments.outcome SELECT
      nexus_payment_operations payment_treatments.payment_id INSERT
      nexus_payment_operations payment_treatments.payment_id SELECT
      nexus_payment_operations payment_treatments.provider_reference INSERT
      nexus_payment_operations payment_treatments.provider_reference SELECT
      nexus_payment_operations payment_treatments.reference INSERT
      nexus_payment_operations payment_treatments.reference SELECT
      nexus_payment_operations payment_treatments.tenant_id INSERT
      nexus_payment_operations payment_treatments.tenant_id SELECT
      nexus_payment_operations payment_treatments.treated_at INSERT
      nexus_payment_operations payment_treatments.treated_at SELECT
      nexus_payment_operations payments.amount_cents SELECT
      nexus_payment_operations payments.confirmed_at SELECT
      nexus_payment_operations payments.created_at SELECT
      nexus_payment_operations payments.currency SELECT
      nexus_payment_operations payments.expires_at SELECT
      nexus_payment_operations payments.id SELECT
      nexus_payment_operations payments.method SELECT
      nexus_payment_operations payments.pix_code UPDATE
      nexus_payment_operations payments.provider SELECT
      nexus_payment_operations payments.provider_reference SELECT
      nexus_payment_operations payments.status SELECT
      nexus_payment_operations payments.status UPDATE
      nexus_payment_operations payments.tenant_id SELECT
      nexus_payment_operations platform_operators.db_login SELECT
      nexus_payment_operations platform_operators.handle SELECT
      nexus_payment_operations platform_operators.id SELECT
      nexus_payment_operations platform_operators.status SELECT
      nexus_payment_operations platform_operators.status UPDATE
      nexus_payment_operations public.acting_payment_operator EXECUTE
      nexus_payment_operations public.close_uncharged_payment EXECUTE
      nexus_payment_operations public.locate_payment_charge EXECUTE
      nexus_payment_operations public.payment_to_treat EXECUTE
      nexus_payment_operations public.payment_treatment_history EXECUTE
      nexus_payment_operations public.payments_to_treat EXECUTE
      nexus_payment_operations public.record_payment_operation EXECUTE
      nexus_payment_operations public.record_payment_reversal EXECUTE
      nexus_payment_operations public.treat_payment_divergence EXECUTE
      nexus_payment_operations schema lookup USAGE
      nexus_payment_operations schema public USAGE
      nexus_payment_operations subscriptions.ends_at SELECT
      nexus_payment_operations subscriptions.id SELECT
      nexus_payment_operations subscriptions.payment_id SELECT
      nexus_payment_operations subscriptions.status SELECT
      nexus_payment_operations subscriptions.status UPDATE
      nexus_payment_operations subscriptions.tenant_id SELECT
      nexus_payment_operations usage.tenant_id SELECT
      nexus_payment_operations usage.updated_at UPDATE
      nexus_payment_operator public.close_uncharged_payment EXECUTE
      nexus_payment_operator public.locate_payment_charge EXECUTE
      nexus_payment_operator public.payment_to_treat EXECUTE
      nexus_payment_operator public.payment_treatment_history EXECUTE
      nexus_payment_operator public.payments_to_treat EXECUTE
      nexus_payment_operator public.record_payment_reversal EXECUTE
      nexus_payment_operator public.treat_payment_divergence EXECUTE
      nexus_payment_operator schema public USAGE
      nexus_platform_operator public.change_organization_status EXECUTE
      nexus_platform_operator public.organization_lifecycle_history EXECUTE
      nexus_platform_operator public.organization_lifecycle_status EXECUTE
      nexus_platform_operator schema public USAGE
      nexus_profile_writer identities.display_name SELECT
      nexus_profile_writer identities.display_name UPDATE
      nexus_profile_writer identities.issuer SELECT
      nexus_profile_writer identities.subject SELECT
      nexus_profile_writer identity_profile.record_display_name EXECUTE
      nexus_profile_writer schema public USAGE
      """;

  // has_*_privilege answers for the effective privilege: direct grants, column grants, PUBLIC and
  // inherited role memberships all count. Only the application schemas are inventoried; fixture
  // schemas created by other tests and the system catalogs are out of scope.
  private static final String EFFECTIVE_PRIVILEGES =
      """
      with roles(r) as (values ('nexus_app'), ('nexus_lookup'), ('nexus_profile_writer'),
                               ('nexus_lifecycle'), ('nexus_platform_operator'),
                               ('nexus_payment_operations'), ('nexus_payment_operator'),
                               ('public')),
           rels as (
             select c.oid, c.relname
               from pg_class c
               join pg_namespace n on n.oid = c.relnamespace
              where n.nspname in ('public', 'lookup', 'identity_profile')
                and c.relkind in ('r', 'v', 'm', 'S', 'p', 'f')),
           table_privileges(p) as (
             values ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'),
                    ('TRUNCATE'), ('REFERENCES'), ('TRIGGER')),
           column_privileges(p) as (
             values ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES'))
      select r || ' ' || relname || ' ' || p
        from roles, rels, table_privileges
       where has_table_privilege(r, oid, p)
      union all
      select r || ' ' || c.relname || '.' || a.attname || ' ' || p
        from roles, rels c
        join pg_attribute a on a.attrelid = c.oid and a.attnum > 0 and not a.attisdropped,
             column_privileges
       where has_column_privilege(r, c.oid, a.attnum, p)
         and not has_table_privilege(r, c.oid, p)
      union all
      select r || ' ' || n.nspname || '.' || f.proname || ' EXECUTE'
        from roles, pg_proc f
        join pg_namespace n on n.oid = f.pronamespace
       where n.nspname in ('public', 'lookup', 'identity_profile')
         and has_function_privilege(r, f.oid, 'EXECUTE')
      union all
      select r || ' schema ' || s || ' ' || p
        from roles, (values ('public'), ('lookup'), ('identity_profile')) schemas(s),
             (values ('USAGE'), ('CREATE')) sp(p)
       where has_schema_privilege(r, s, p)
      order by 1
      """;

  @Test
  void eachRoleCanDoExactlyWhatTheInventoryLists() throws SQLException {
    assertThat(effectivePrivileges()).containsExactlyElementsOf(EXPECTED.lines().toList());
  }

  /** {@code PUBLIC} reaches nothing: every privilege of the application is granted by name. */
  @Test
  void publicHasNoPrivilegeOnAnyApplicationObject() throws SQLException {
    assertThat(effectivePrivileges()).noneMatch(line -> line.startsWith("public "));
  }

  /**
   * The runtime role cannot read, list or search identities or idempotency records, whose rows
   * belong to every customer at once. Of the audit trail it reads exactly the columns the trail
   * query shows (AUD-03, decision D4), never the correlation id, and it still cannot change or
   * remove any event: no UPDATE, DELETE or TRUNCATE on {@code audit_events}. The states that a
   * payment went through (PAY-02) are written and never read back, changed or removed.
   */
  @Test
  void theRuntimeRoleReadsNoIdentityOrIdempotencyRecordAndOnlyTheShownAuditColumns()
      throws SQLException {
    List<String> runtime =
        effectivePrivileges().stream().filter(line -> line.startsWith("nexus_app ")).toList();
    assertThat(runtime)
        .noneMatch(line ->
            line.endsWith(" SELECT")
                && (line.contains(" identities") || line.contains(" provisioning_requests")));
    assertThat(runtime)
        .filteredOn(line -> line.contains(" audit_events") && line.endsWith(" SELECT"))
        .containsExactlyInAnyOrder(
            "nexus_app audit_events.action SELECT",
            "nexus_app audit_events.actor_identity_id SELECT",
            "nexus_app audit_events.actor_kind SELECT",
            "nexus_app audit_events.id SELECT",
            "nexus_app audit_events.new_role SELECT",
            "nexus_app audit_events.occurred_at SELECT",
            "nexus_app audit_events.previous_role SELECT",
            "nexus_app audit_events.resource_id SELECT",
            "nexus_app audit_events.resource_type SELECT",
            "nexus_app audit_events.tenant_id SELECT");
    assertThat(runtime)
        .noneMatch(line ->
            line.contains(" audit_events")
                && (line.endsWith(" UPDATE")
                    || line.endsWith(" DELETE")
                    || line.endsWith(" TRUNCATE")));
    assertThat(runtime)
        .filteredOn(line -> line.contains(" payment_status_changes"))
        .isNotEmpty()
        .allMatch(line -> line.endsWith(" INSERT"));
  }

  /**
   * What happened to the money of a payment (PAY-10): the runtime role reads what the OWNER is
   * shown, and neither the charge at the provider, nor who treated it, nor under which request. It
   * records a divergence and never a treatment, which is the act of a person (GOV-39), and it
   * changes and removes nothing.
   */
  @Test
  void theRuntimeRoleReadsOnlyTheShownColumnsOfWhatHappenedToTheMoney() throws SQLException {
    List<String> runtime =
        effectivePrivileges().stream()
            .filter(line ->
                line.startsWith("nexus_app payment_divergences")
                    || line.startsWith("nexus_app payment_treatments"))
            .toList();
    assertThat(runtime)
        .filteredOn(line -> line.endsWith(" SELECT"))
        .containsExactlyInAnyOrder(
            "nexus_app payment_divergences.amount_cents SELECT",
            "nexus_app payment_divergences.currency SELECT",
            "nexus_app payment_divergences.detected_at SELECT",
            "nexus_app payment_divergences.id SELECT",
            "nexus_app payment_divergences.payment_id SELECT",
            "nexus_app payment_divergences.reason SELECT",
            "nexus_app payment_divergences.tenant_id SELECT",
            "nexus_app payment_treatments.divergence_id SELECT",
            "nexus_app payment_treatments.kind SELECT",
            "nexus_app payment_treatments.outcome SELECT",
            "nexus_app payment_treatments.payment_id SELECT",
            "nexus_app payment_treatments.tenant_id SELECT",
            "nexus_app payment_treatments.treated_at SELECT");
    assertThat(runtime)
        .filteredOn(line -> !line.endsWith(" SELECT"))
        .isNotEmpty()
        .allMatch(
            line -> line.startsWith("nexus_app payment_divergences") && line.endsWith(" INSERT"));
  }

  private static List<String> effectivePrivileges() throws SQLException {
    List<String> lines = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet rows = statement.executeQuery(EFFECTIVE_PRIVILEGES)) {
      while (rows.next()) {
        lines.add(rows.getString(1));
      }
    }
    return lines;
  }
}
