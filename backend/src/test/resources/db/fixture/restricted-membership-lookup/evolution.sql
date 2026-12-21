--liquibase formatted sql

-- Test fixture: how a published lookup function changes, on a function of its own so that the
-- membership lookup every other test exercises is never replaced. CREATE OR REPLACE is refused to
-- the migration role once it no longer owns a function, which is intended: a published lookup
-- only changes by going through every step of the recipe again. The schema owner may drop a
-- function it does not own, so the change is DROP + CREATE + revoke + grant + transfer, in one
-- transaction.

--changeset nexus-fixture:evolution-probe-published splitStatements:true
create function fixture_lookup_evolution.version_probe(p_value text)
  returns table (version text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$ select 'published'::text where p_value is not null $$;
revoke all on function fixture_lookup_evolution.version_probe(text) from public;
grant execute on function fixture_lookup_evolution.version_probe(text) to nexus_app;
grant create on schema fixture_lookup_evolution to nexus_lookup;
alter function fixture_lookup_evolution.version_probe(text) owner to nexus_lookup;
revoke create on schema fixture_lookup_evolution from nexus_lookup;
