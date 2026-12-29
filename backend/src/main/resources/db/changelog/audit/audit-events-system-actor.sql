--liquibase formatted sql

--changeset nexus:audit-events-system-actor splitStatements:false
--comment: An event may have the platform itself as its author (PAY-04, FR-ENT-08): no person behind it, and the trail says so. Only an event without an identity is one, and the runtime role still cannot choose the kind of author.

-- Why: a payment is confirmed, and the PRO plan activated, because the provider was asked and
-- showed the money. No member does it: the trigger is a notification, a schedule or somebody else's
-- request. Recording the person who once asked for the charge would say that they did something
-- they did not do.
--
-- How the kind is decided: by the event itself. Without an identity, the author is the platform,
-- and the database writes SYSTEM; the runtime role has no INSERT privilege on actor_kind, before
-- and after this change, so it can neither call a person's action the platform's nor sign as a
-- platform operator. The constraint ties the two columns, in both directions, for every other path:
-- the operator procedure (ORG-04) states its own kind, and an operator without an identity is still
-- refused, never recorded as the platform.
--
-- Safe while the previous version runs: everything it writes has an identity. It cannot read a
-- SYSTEM event, and only the version that comes with this migration records one, so going back to
-- the previous version after the first activation needs this in mind (ADR-019: one instance).
--
-- Every audited operation of the platform writes this table, so the lock is waited for five seconds
-- at most and held for an instant: the constraints are created NOT VALID, which checks every new row
-- from now on and leaves the reading of the existing ones to the next changeset.
set local lock_timeout = '5s';

alter table public.audit_events alter column actor_identity_id drop not null;

alter table public.audit_events
  drop constraint audit_events_actor_kind_valid,
  add constraint audit_events_actor_kind_valid
    check (actor_kind in ('IDENTITY', 'PLATFORM_OPERATOR', 'SYSTEM')) not valid,
  -- actor_kind is never null, so the comparison is never null either.
  add constraint audit_events_only_the_system_has_no_identity
    check ((actor_kind = 'SYSTEM') = (actor_identity_id is null)) not valid;

create function public.audit_events_name_the_system()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  new.actor_kind := 'SYSTEM';
  return new;
end
$$;

revoke all on function public.audit_events_name_the_system() from public;

-- The condition is on the trigger, so an event of a person costs nothing more than before.
-- 'IDENTITY' is the default of the column: what a writer that says nothing about the kind gets.
create trigger audit_events_without_identity_is_the_system
  before insert on public.audit_events
  for each row when (new.actor_identity_id is null and new.actor_kind = 'IDENTITY')
  execute function public.audit_events_name_the_system();

--changeset nexus:audit-events-system-actor-validated
--comment: Checks the events that already existed against the rules of their author, without stopping the ones being written.

-- Apart from the previous changeset, and so in another transaction: this reads the whole trail, which
-- grows forever, and only with a lock that lets events be written and read meanwhile. No existing
-- event can fail it: until the previous changeset, the identity was mandatory and SYSTEM did not
-- exist.
alter table public.audit_events validate constraint audit_events_actor_kind_valid;
alter table public.audit_events validate constraint audit_events_only_the_system_has_no_identity;
