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
 * O inventário completo do que cada role da aplicação pode <em>efetivamente</em> fazer com os
 * objetos persistentes dos schemas da aplicação ({@code ISO-04}).
 *
 * <p>Os verificadores do catálogo ({@code TenantIsolationCatalog}, {@code GlobalTableCatalog},
 * {@code RestrictedLookupCatalog}) leem as listas de controle de acesso e as comparam com
 * declarações, regra a regra. Este teste faz ao PostgreSQL a outra pergunta: por todo caminho que
 * ele conhece (uma permissão direta, uma por coluna, {@code PUBLIC}, a participação em outra role),
 * o que {@code nexus_app}, {@code nexus_lookup}, {@code nexus_profile_writer} (ADR-015), {@code
 * nexus_lifecycle} e {@code nexus_platform_operator} (GOV-35), {@code nexus_payment_operations} e
 * {@code nexus_payment_operator} (PAY-06) e {@code PUBLIC} podem fazer com cada tabela, coluna,
 * função e schema de {@code public}, {@code lookup} e {@code identity_profile}? A resposta é
 * comparada, linha a linha e nos dois sentidos, com o inventário abaixo. Um privilégio ganho por
 * qualquer caminho (um {@code GRANT ... TO PUBLIC} descuidado, a participação em uma role, um
 * privilégio padrão) ou perdido por uma migration falha aqui, mesmo que tenha escapado de uma
 * declaração.
 *
 * <p>Row-Level Security não faz parte deste inventário: aqui estão as instruções que uma role pode
 * executar; quais linhas elas alcançam é decidido pelas políticas, provadas pelas suítes de
 * isolamento. Os privilégios do banco ({@code CONNECT}, {@code TEMPORARY}) dependem de como o
 * contêiner de teste criou o banco e são provados por {@code DatabaseFoundationIntegrationTest}.
 *
 * <p>Mudar esta lista é uma decisão de segurança: uma linha nova vem com a migration que a concede,
 * com a declaração dela nos verificadores do catálogo e com o motivo na documentação de
 * arquitetura.
 */
@IntegrationTest
class EffectivePrivilegeInventoryIntegrationTest {

  /**
   * Privilégios efetivos, um por linha: {@code <role> <objeto> <privilégio>}. Um privilégio da
   * tabela é listado uma vez, na tabela; as linhas de coluna só aparecem onde a role tem o
   * privilégio em algumas colunas e não na tabela inteira.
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
      nexus_app lookup.open_payments EXECUTE
      nexus_app lookup.organizations_of_principal EXECUTE
      nexus_app lookup.overdue_payments EXECUTE
      nexus_app lookup.payment_by_identifier EXECUTE
      nexus_app lookup.payment_of_charge EXECUTE
      nexus_app lookup.payments_to_check EXECUTE
      nexus_app lookup.provisioning_result EXECUTE
      nexus_app lookup.service_principal_link EXECUTE
      nexus_app lookup.untreated_contradictions EXECUTE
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
      nexus_app payment_contradictions.answer INSERT
      nexus_app payment_contradictions.id INSERT
      nexus_app payment_contradictions.id SELECT
      nexus_app payment_contradictions.payment_id INSERT
      nexus_app payment_contradictions.payment_id SELECT
      nexus_app payment_contradictions.tenant_id INSERT
      nexus_app payment_contradictions.tenant_id SELECT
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
      nexus_app payment_treatments.contradiction_id SELECT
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
      nexus_lookup lookup.open_payments EXECUTE
      nexus_lookup lookup.organizations_of_principal EXECUTE
      nexus_lookup lookup.overdue_payments EXECUTE
      nexus_lookup lookup.payment_by_identifier EXECUTE
      nexus_lookup lookup.payment_of_charge EXECUTE
      nexus_lookup lookup.payments_to_check EXECUTE
      nexus_lookup lookup.payments_to_treat EXECUTE
      nexus_lookup lookup.provisioning_result EXECUTE
      nexus_lookup lookup.service_principal_link EXECUTE
      nexus_lookup lookup.untreated_contradictions EXECUTE
      nexus_lookup lookup.untreated_divergences EXECUTE
      nexus_lookup memberships.identity_id SELECT
      nexus_lookup memberships.role SELECT
      nexus_lookup memberships.status SELECT
      nexus_lookup memberships.tenant_id SELECT
      nexus_lookup payment_checks.next_check_at SELECT
      nexus_lookup payment_checks.payment_id SELECT
      nexus_lookup payment_checks.tenant_id SELECT
      nexus_lookup payment_contradictions.detected_at SELECT
      nexus_lookup payment_contradictions.id SELECT
      nexus_lookup payment_contradictions.payment_id SELECT
      nexus_lookup payment_contradictions.tenant_id SELECT
      nexus_lookup payment_divergences.detected_at SELECT
      nexus_lookup payment_divergences.id SELECT
      nexus_lookup payment_divergences.payment_id SELECT
      nexus_lookup payment_divergences.reason SELECT
      nexus_lookup payment_divergences.tenant_id SELECT
      nexus_lookup payment_treatments.contradiction_id SELECT
      nexus_lookup payment_treatments.divergence_id SELECT
      nexus_lookup payment_treatments.kind SELECT
      nexus_lookup payment_treatments.payment_id SELECT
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
      nexus_payment_operations payment_contradictions.answer SELECT
      nexus_payment_operations payment_contradictions.detected_at SELECT
      nexus_payment_operations payment_contradictions.id SELECT
      nexus_payment_operations payment_contradictions.payment_id SELECT
      nexus_payment_operations payment_contradictions.tenant_id SELECT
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
      nexus_payment_operations payment_treatments.contradiction_id INSERT
      nexus_payment_operations payment_treatments.contradiction_id SELECT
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
      nexus_payment_operations public.dismiss_payment_contradiction EXECUTE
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
      nexus_payment_operator public.dismiss_payment_contradiction EXECUTE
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

  // has_*_privilege responde pelo privilégio efetivo: contam as permissões diretas, as por coluna,
  // as de PUBLIC e as herdadas de outras roles. Só os schemas da aplicação são inventariados; os
  // schemas de fixture criados por outros testes e os catálogos do sistema ficam de fora.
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

  /** {@code PUBLIC} não alcança nada: todo privilégio da aplicação é concedido pelo nome. */
  @Test
  void publicHasNoPrivilegeOnAnyApplicationObject() throws SQLException {
    assertThat(effectivePrivileges()).noneMatch(line -> line.startsWith("public "));
  }

  /**
   * A role de runtime não consegue ler, listar nem procurar identidades ou registros de
   * idempotência, cujas linhas são de todos os clientes ao mesmo tempo. Da trilha de auditoria ela
   * lê exatamente as colunas que a consulta da trilha mostra (AUD-03, decisão D4), nunca o
   * correlation id, e continua sem poder mudar ou remover evento nenhum: nem UPDATE, nem DELETE,
   * nem TRUNCATE em {@code audit_events}. Os estados por que um pagamento passou (PAY-02) são
   * escritos e nunca relidos, mudados ou removidos.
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
   * O que aconteceu com o dinheiro de um pagamento (PAY-10): a role de runtime lê o que o OWNER vê,
   * e nem a cobrança no provedor, nem quem a tratou, nem sob qual pedido. Ela registra uma
   * divergência ou uma contradição, da qual sabe que existe e não o que o provedor respondeu, e
   * nunca um tratamento, que é o ato de uma pessoa (GOV-39); e não muda nem remove nada.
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
            "nexus_app payment_treatments.contradiction_id SELECT",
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
