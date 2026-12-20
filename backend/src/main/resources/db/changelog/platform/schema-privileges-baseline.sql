--liquibase formatted sql

--changeset nexus:platform-schema-privileges-baseline
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:2 select count(*) from pg_roles where rolname in ('nexus_app', 'nexus_lookup')
--comment: Deny-by-default schema privileges. Roles are provisioned by infrastructure (infra/postgres/init), never by a migration.

-- Nothing in the schema is reachable through the PUBLIC pseudo-role: every privilege below is an
-- explicit grant.
revoke all on schema public from public;

-- PostgreSQL grants EXECUTE on every new function to PUBLIC by default, which would hand any
-- future SECURITY DEFINER function to the runtime role unless each changeset remembered to revoke
-- it. Applies to functions created from now on by the role running the migrations.
alter default privileges revoke execute on functions from public;

-- Runtime roles may resolve objects in the schema but can never create any. Table and function
-- privileges are granted one by one in the changeset that creates each object.
grant usage on schema public to nexus_app;
grant usage on schema public to nexus_lookup;
