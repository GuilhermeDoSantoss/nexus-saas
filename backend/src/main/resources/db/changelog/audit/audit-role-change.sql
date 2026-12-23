--liquibase formatted sql

--changeset nexus:audit-events-role-change-columns
--comment: Typed context for role changes (ACC-02): the previous and the new role of a member, both or neither. Not free-form metadata.

-- Why columns and not metadata: the audit trail keeps no free-form field, because that is where
-- personal data enters by accident (AUD-01). A role change must say which role the member had and
-- which one it received (use case UC-ACC-06), so the trail gains exactly that, typed: two closed
-- values, checked here as the domain checks them. Every other event leaves both empty.
alter table public.audit_events
  add column previous_role text,
  add column new_role      text,
  add constraint audit_events_role_change_valid
    check (
      (previous_role is null and new_role is null)
      -- The IS NOT NULL tests are not redundant: with one role missing, IN would yield NULL and a
      -- CHECK accepts NULL, so the pair would pass half-filled.
      or (previous_role is not null and new_role is not null
          and previous_role in ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER')
          and new_role in ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER')
          and previous_role <> new_role)
    );

-- The runtime role still only appends; it may now fill the two columns of a role change.
grant insert (previous_role, new_role) on public.audit_events to nexus_app;
