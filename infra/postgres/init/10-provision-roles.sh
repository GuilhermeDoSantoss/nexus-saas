#!/bin/sh
# Provisions the database roles of Nexus SaaS. Executed once by the official PostgreSQL image when
# the data directory is initialised (docker-entrypoint-initdb.d), with superuser privileges.
#
# Why here and not in a Liquibase changeset: roles are cluster-level objects and creating them
# requires CREATEROLE. The migration role must not have that privilege, so role provisioning is an
# infrastructure concern. The same script is mounted by the integration tests, which keeps a single
# definition of the privilege model.
#
#   nexus_migrator  owns the schema objects and runs Liquibase (DDL). No BYPASSRLS.
#   nexus_app       runtime role of the application. Owns nothing, no BYPASSRLS, DML only through
#                   explicit grants issued by migrations.
#   nexus_lookup    NOLOGIN owner of the narrow SECURITY DEFINER lookup functions in the lookup
#                   schema (ADR-002, ADR-013). Owns nothing else and can create nothing.
#   nexus_profile_writer
#                   NOLOGIN owner of the single SECURITY DEFINER function that records the display
#                   name of an identity at sign-in (ADR-015, GOV-27). It may read only the issuer
#                   and subject of identities and change only their display name.
set -eu

: "${NEXUS_DB_MIGRATOR_PASSWORD:?NEXUS_DB_MIGRATOR_PASSWORD must be set}"
: "${NEXUS_DB_APP_PASSWORD:?NEXUS_DB_APP_PASSWORD must be set}"

# Passwords travel as psql variables and are quoted by psql (:'name'), never interpolated by the
# shell into the SQL text.
psql -v ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v migrator_password="$NEXUS_DB_MIGRATOR_PASSWORD" \
  -v app_password="$NEXUS_DB_APP_PASSWORD" <<'SQL'
create role nexus_migrator login password :'migrator_password'
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_app login password :'app_password'
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_lookup nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_profile_writer nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

-- The migration role must be able to make nexus_lookup the owner of the lookup functions, which
-- requires membership with SET. INHERIT FALSE: it may assume the role explicitly but does not
-- carry its privileges implicitly. ADMIN is not granted, so the migration role can never hand
-- nexus_lookup to anyone else (in particular not to nexus_app). Membership alone is not
-- sufficient: the new owner of a function also needs CREATE on the function's schema, which
-- nexus_lookup only receives inside the migration transaction that transfers the function
-- (ADR-013, alternative A2).
grant nexus_lookup to nexus_migrator with inherit false, set true;

-- Same arrangement for the display name writer (ADR-015): the migration role creates the function
-- and hands it over, without ever carrying the writer's privileges or passing the role on.
grant nexus_profile_writer to nexus_migrator with inherit false, set true;

-- Schema of the restricted lookups that run before a tenant context exists (ADR-013, ISO-03).
-- Created here because creating a schema needs CREATE on the database, which the migration role
-- deliberately lacks; it is owned by the migration role so that every later change (functions,
-- grants) is an ordinary changeset. A new schema grants nothing to PUBLIC; the privileges the
-- runtime role receives on it are granted by the changeset that relies on them. The schema only
-- ever holds lookup functions: tables in it would escape the tenant isolation checks.
create schema lookup authorization nexus_migrator;

-- Schema of the display name writer (ADR-015). Separate from lookup because the lookup schema
-- holds only read-only functions, a rule the build enforces. It holds exactly one function.
create schema identity_profile authorization nexus_migrator;

-- Only the two login roles may connect; PUBLIC loses CONNECT and TEMPORARY on the application
-- database and CONNECT on the maintenance databases, so the application roles cannot open a
-- session anywhere else in the cluster. Superusers are not affected.
select format('revoke all on database %I from public', current_database()) \gexec
revoke connect on database postgres from public;
revoke connect on database template1 from public;
select format('grant connect on database %I to nexus_migrator, nexus_app', current_database()) \gexec

-- Migrations own the schema so they can create objects and manage its privileges.
alter schema public owner to nexus_migrator;
SQL
