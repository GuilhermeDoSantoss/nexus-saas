--liquibase formatted sql

--changeset nexus:audit-events-runtime-read
--comment: The audit trail query (AUD-03, decision D4): the runtime role reads the columns the trail shows, filtered to the organization of the transaction by the existing policy. Still no UPDATE, DELETE or TRUNCATE.

-- Why a column grant and not a function: the existing policy audit_events_tenant_isolation already
-- limits every statement of nexus_app to the organization of the transaction, as for every other
-- tenant table; a column list keeps out what the trail does not show (correlation_id, an internal
-- request reference). Immutability is untouched: the triggers audit_events_reject_update_delete
-- and audit_events_reject_truncate refuse changes even from the owner, and nexus_app still has no
-- UPDATE, DELETE or TRUNCATE privilege on the table.
grant select (tenant_id, id, actor_identity_id, action, resource_type, resource_id, occurred_at,
              previous_role, new_role)
  on public.audit_events to nexus_app;

--rollback revoke select on public.audit_events from nexus_app;

--changeset nexus:audit-events-query-indexes
--comment: Indexes for the two selective audit filters (AUD-03): one resource's history and one action. Measured: without them a filter that matches little reads the organization's whole trail.

-- Why: the base index (tenant_id, occurred_at, id) serves the unfiltered trail and periods in the
-- cost of the page alone, but a filter on one resource or on a rare action had to walk the whole
-- trail of the organization (546 buffers for 20,000 events, linear in its size). Each index below
-- keeps the same order as the query (occurred_at desc, id desc, read backwards), so those filters
-- also cost only the rows they return. The price is two more index entries per audit insert,
-- written once and never updated (the trail is append-only).
create index audit_events_tenant_resource_idx
  on public.audit_events (tenant_id, resource_type, resource_id, occurred_at, id);
create index audit_events_tenant_action_idx
  on public.audit_events (tenant_id, action, occurred_at, id);

--rollback drop index public.audit_events_tenant_action_idx;
--rollback drop index public.audit_events_tenant_resource_idx;
