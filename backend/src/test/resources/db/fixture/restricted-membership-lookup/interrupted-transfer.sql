--liquibase formatted sql

-- Test fixture: a changeset that fails after granting the transient CREATE and before revoking
-- it. Liquibase runs a formatted SQL changeset in one transaction, so the failure must leave no
-- trace: no function, no CREATE for nexus_lookup, no row in the changelog history.

--changeset nexus-fixture:interrupted-lookup-transfer splitStatements:true
create function fixture_lookup.interrupted_lookup(p_value text)
  returns table (value text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$ select p_value $$;
revoke all on function fixture_lookup.interrupted_lookup(text) from public;
grant execute on function fixture_lookup.interrupted_lookup(text) to nexus_app;
grant create on schema fixture_lookup to nexus_lookup;
alter function fixture_lookup.interrupted_lookup(text) owner to nexus_lookup;
-- Stands in for any statement that fails between the transfer and the revoke.
select 1 / 0;
revoke create on schema fixture_lookup from nexus_lookup;
