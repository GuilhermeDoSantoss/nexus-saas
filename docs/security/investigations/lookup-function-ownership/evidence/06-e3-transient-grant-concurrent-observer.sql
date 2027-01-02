\echo ==== E3 concurrency, OBSERVER session: what other sessions see while the writer transaction is open
\c nexus postgres
select current_user, session_user;
select pg_sleep(2);
-- Quem grava está dentro da transação dele, dormindo.
select usename, state, (xact_start is not null) as in_transaction, wait_event
  from pg_stat_activity
 where usename = 'nexus_migrator' and query like '%pg_sleep(6)%';
select count(*) = 1 as ok
  from pg_stat_activity
 where usename = 'nexus_migrator' and xact_start is not null and wait_event = 'PgSleep' \gset
\echo CHECK [:ok] the writer transaction was open while the observer looked
select has_schema_privilege('nexus_lookup', 'public', 'CREATE') as observer_sees_create_for_lookup;
select (not has_schema_privilege('nexus_lookup', 'public', 'CREATE')) as ok \gset
\echo CHECK [:ok] the uncommitted CREATE grant is not visible to another session
select count(*) as probe_functions_visible from pg_proc where proname = 'transient_grant_probe';
select pg_sleep(6);
-- Quem grava já confirmou a esta altura.
select pg_get_userbyid(p.proowner) as owner, has_schema_privilege('nexus_lookup', 'public', 'CREATE') as lookup_create_on_public
  from pg_proc p where p.proname = 'transient_grant_probe';
select (pg_get_userbyid(p.proowner) = 'nexus_lookup' and not has_schema_privilege('nexus_lookup', 'public', 'CREATE')) as ok
  from pg_proc p where p.proname = 'transient_grant_probe' \gset
\echo CHECK [:ok] after the writer committed: function owned by nexus_lookup, CREATE on public never became visible
\c nexus nexus_migrator
select current_user, session_user;
drop function public.transient_grant_probe();
