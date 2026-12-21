--liquibase formatted sql

-- Test fixture: the replacement of the function published by evolution.sql.

--changeset nexus-fixture:evolution-probe-replaced splitStatements:true
drop function fixture_lookup_evolution.version_probe(text);
create function fixture_lookup_evolution.version_probe(p_value text)
  returns table (version text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$ select 'replaced'::text where p_value is not null $$;
revoke all on function fixture_lookup_evolution.version_probe(text) from public;
grant execute on function fixture_lookup_evolution.version_probe(text) to nexus_app;
grant create on schema fixture_lookup_evolution to nexus_lookup;
alter function fixture_lookup_evolution.version_probe(text) owner to nexus_lookup;
revoke create on schema fixture_lookup_evolution from nexus_lookup;
