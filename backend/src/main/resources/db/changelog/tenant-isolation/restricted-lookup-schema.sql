--liquibase formatted sql

--changeset nexus:tenant-isolation-restricted-lookup-schema
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:1 select count(*) from pg_namespace where nspname = 'lookup' and pg_get_userbyid(nspowner) = 'nexus_migrator'
--comment: Privileges of the lookup schema (ADR-013, ISO-03). The schema is created by the role provisioning; a database provisioned before it existed must be fixed by an operator, see docs/operations/runbooks.

-- Why this schema exists: a few lookups must run before a tenant context exists (the memberships
-- of the authenticated identity, the invitation behind a token hash, the payment behind a provider
-- reference). Each one is a narrow SECURITY DEFINER function owned by nexus_lookup, created in a
-- later changeset together with the tables it reads, by the recipe of ADR-013:
--
--   create function lookup.<name>(...) ... security definer set search_path = pg_catalog, pg_temp
--   revoke all on function lookup.<name>(...) from public;
--   grant execute on function lookup.<name>(...) to nexus_app;   -- before the transfer
--   grant create on schema lookup to nexus_lookup;                 -- transient
--   alter function lookup.<name>(...) owner to nexus_lookup;
--   revoke create on schema lookup from nexus_lookup;              -- same transaction
--
-- The precondition halts the migration, instead of creating the schema, on a database whose
-- provisioning predates it: the migration role cannot create schemas, and must not be widened to.

-- A new schema already grants nothing to PUBLIC; the revoke states the intent and survives a
-- schema created by hand with different defaults.
revoke all on schema lookup from public;

-- The runtime role may resolve the lookup functions (USAGE) and execute the ones granted to it one
-- by one. It never receives CREATE: a function it could create here would not be a lookup.
-- nexus_lookup receives nothing on this schema: an owner needs no privilege on the schema of its
-- own functions, and CREATE only exists inside the transfer transaction above.
grant usage on schema lookup to nexus_app;
