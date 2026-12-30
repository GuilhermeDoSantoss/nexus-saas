--liquibase formatted sql

--changeset nexus:entitlements-plan-expiration-record
--comment: The end of a paid period is recorded in the audit trail once (PAY-06, ADR-012, decision D2). Checked by PlanExpirationIntegrationTest.

-- What the column is: when the end of the period was written into the audit trail, and null while it
-- was not. It decides nothing about the plan. Whether a period is in force is still computed from
-- its own dates (ADR-012, item 1), so an organization is back on FREE at the exact instant, with or
-- without this record. EXPIRED is not a status, and this column is not a way to have one.
--
-- What it protects: whoever records the end fills the column in the statement that finds the period,
-- and writes the event in the same transaction. Two instances of the application may try at the same
-- time: the row lock makes the second one find nothing left to record.
--
-- Why a column, when the checks of the payments have a table of their own: a period has no version
-- and no change time that the record would disturb, and it is recorded once, not rescheduled.
--
-- The constraint refuses a mark earlier than the end of its period, and any mark on the FREE
-- baseline, which never ends. It does not know the clock: that the end has already come is decided
-- by the statement that marks it.
--
-- Every project creation reads this table, so the lock is waited for five seconds at most: then the
-- migration fails, with nothing changed, and can be run again. No row is rewritten under it, only
-- read, for the constraint and for the index.
set local lock_timeout = '5s';

alter table public.subscriptions
  add column expiration_recorded_at timestamptz,
  add constraint subscriptions_expiration_recorded_after_the_end
    check (expiration_recorded_at is null
           or (ends_at is not null and expiration_recorded_at >= ends_at));

-- Serves "which periods ended and nobody recorded it?", asked across organizations by the lookup
-- below. It holds the periods that still run and the few that have just ended: neither the FREE
-- baselines, one for each organization, nor the history, once the first rounds of the routine have
-- recorded the periods that ended before this column existed.
create index subscriptions_expiration_to_record
  on public.subscriptions (ends_at)
  where status = 'ACTIVE' and ends_at is not null and expiration_recorded_at is null;

-- The first UPDATE of the runtime role on this table, and only of this column: the plan, the dates,
-- the status and the payment of a period are still out of its reach. The identifier is read to name
-- the period in the audit event.
grant select (id, expiration_recorded_at) on public.subscriptions to nexus_app;
grant update (expiration_recorded_at) on public.subscriptions to nexus_app;

--changeset nexus:entitlements-plan-expiration-lookup-reads
--comment: What the lookup of the expirations reads, for the lookup role only (ADR-013). Declared in ApprovedLookupAccess.APPLICATION.

-- Only what tells whether a period ended without a record: not which plan it is, when it began, nor
-- the payment that bought it.
set local lock_timeout = '5s';

grant select (tenant_id, status, ends_at, expiration_recorded_at)
  on public.subscriptions to nexus_lookup;
create policy subscriptions_lookup_read on public.subscriptions
  for select to nexus_lookup
  using (true);

--changeset nexus:entitlements-lookup-expirations-to-record splitStatements:true
--comment: lookup.expirations_to_record: which organizations have a paid period that ended and is not in the audit trail yet (PAY-06, ADR-013).

-- Contract: the organizations of at most p_limit periods (and never more than 100), the one that
-- ended first at the top, and nothing about the period. An organization with two of them is named
-- twice, and recording the first call records both.
--
-- Like lookup.payments_to_check, it lists work instead of answering about something the caller
-- already knows: the routine that asks has no organization. What it reveals is that a paid period of
-- that organization ended a moment ago. Recording it still takes a transaction of the organization,
-- under Row-Level Security.
--
-- A period that was interrupted (SUSPENDED) is left out: its end was recorded when it happened.
-- statement_timestamp(), not clock_timestamp(): it is stable, so the index can be used.
create function lookup.expirations_to_record(p_limit integer)
  returns table (tenant_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select s.tenant_id
    from public.subscriptions s
   where s.status = 'ACTIVE'
     and s.expiration_recorded_at is null
     and s.ends_at <= statement_timestamp()
   order by s.ends_at
   limit least(p_limit, 100)
$$;

revoke all on function lookup.expirations_to_record(integer) from public;
grant execute on function lookup.expirations_to_record(integer) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.expirations_to_record(integer) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
