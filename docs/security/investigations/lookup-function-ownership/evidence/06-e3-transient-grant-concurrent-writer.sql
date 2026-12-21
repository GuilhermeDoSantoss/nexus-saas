\echo ==== E3 concurrency, WRITER session: holds the transient grant open for 6 seconds
\c nexus nexus_migrator
select current_user, session_user;
begin;
create function public.transient_grant_probe() returns integer
  language sql security definer set search_path = pg_catalog, pg_temp
as $$ select 1 $$;
grant create on schema public to nexus_lookup;
alter function public.transient_grant_probe() owner to nexus_lookup;
select has_schema_privilege('nexus_lookup', 'public', 'CREATE') as writer_sees_create_for_lookup;
select pg_sleep(6);
revoke create on schema public from nexus_lookup;
commit;
select pg_get_userbyid(p.proowner) as owner_after_commit from pg_proc p where p.oid = 'public.transient_grant_probe()'::regprocedure;
