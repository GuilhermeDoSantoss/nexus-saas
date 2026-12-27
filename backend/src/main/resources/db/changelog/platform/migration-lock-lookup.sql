--liquibase formatted sql

--changeset nexus:platform-migration-lock-lookup splitStatements:true
--comment: lookup.migration_lock_held: whether Liquibase's lock is held now. Lets the running application report a migration job that is stuck, without reading the lock table (OBS-07).

-- A migration job killed halfway leaves the lock row marked as held, and the next job waits for it
-- without a time limit: the new release never starts and nothing reports it. The application of the
-- previous release keeps running meanwhile, so it is the one that can tell. The runtime role reads
-- nothing of the bookkeeping (it receives no grant on it), so the check goes through this function,
-- which answers one boolean: no host, address or process of who holds the lock, and no time.
-- The time is left out on purpose: Liquibase writes it from the clock and time zone of the machine
-- that ran the job, in a column without time zone, so an age computed from it could be wrong by
-- hours. How long the lock has been held is measured by the alert rule that watches the answer.
-- STRICT changes nothing without arguments; the catalog rule asks it of every lookup function.
grant select (locked) on public.databasechangeloglock to nexus_lookup;

create function lookup.migration_lock_held()
  returns boolean
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select exists (select 1 from public.databasechangeloglock l where l.locked)
$$;

revoke all on function lookup.migration_lock_held() from public;
grant execute on function lookup.migration_lock_held() to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.migration_lock_held() owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
