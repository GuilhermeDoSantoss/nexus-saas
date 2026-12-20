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
#   nexus_lookup    NOLOGIN owner of the narrow SECURITY DEFINER lookup functions (ADR-002).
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

-- The migration role must be able to make nexus_lookup the owner of the lookup functions, which
-- requires membership with SET. INHERIT FALSE: it may assume the role explicitly but does not
-- carry its privileges implicitly. Membership alone is not sufficient: the new owner of a function
-- also needs CREATE on the function's schema, and nexus_lookup has none. Where those functions
-- live and how ownership is transferred is the subject of ADR-013, accepted as the direction
-- (GOV-23): a dedicated schema owned by nexus_migrator, which this script creates together with
-- the first lookup function (ISO-03), because nexus_migrator deliberately lacks CREATE on the
-- database. No such schema exists yet.
grant nexus_lookup to nexus_migrator with inherit false, set true;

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
