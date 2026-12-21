--liquibase formatted sql

-- Test fixture: the membership lookup created exactly as ADR-013 (alternative A2) prescribes for
-- the application, one changeset, one transaction. Only the schema names differ from the
-- application (fixture_lookup for lookup, fixture_membership_lookup for public).

--changeset nexus-fixture:membership-lookup-function splitStatements:true
-- Contract: the organizations in which one authenticated identity holds an ACTIVE membership,
-- with the role it holds there and the organization status. Nothing else leaves the function:
-- no slug, no name, no other member, no REVOKED membership (state-machines.md section 5: REVOKED
-- ends access). A SUSPENDED organization is returned with its status, because the decision
-- between "403 suspended" and "404 not a member" is the caller's (GOV-15).
--
-- Why each clause:
--   security definer             runs as nexus_lookup, the only role that reads across tenants
--   set search_path = pg_catalog, pg_temp
--                                pg_temp last, so no temporary relation can stand in for a table
--   language sql stable          no dynamic SQL; a write statement in the body is rejected
--                                (not a read-only guarantee: nexus_lookup's privileges are)
--   strict                       a NULL issuer or subject returns no row instead of matching
--   schema-qualified names       the body never depends on the caller's search_path
--   equality on (issuer, subject) no pattern, so no enumeration of identities
create function fixture_lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, t.status
    from fixture_membership_lookup.identities i
    join fixture_membership_lookup.memberships m on m.identity_id = i.id
    join fixture_membership_lookup.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
     and m.status = 'ACTIVE'
   order by m.tenant_id
$$;

-- Functions created by the migration role already have no EXECUTE for PUBLIC (default privileges
-- of the schema baseline); the revoke keeps the changeset correct on its own.
revoke all on function fixture_lookup.memberships_of_principal(text, text) from public;

-- Granted while the migration role still owns the function: after the transfer it can no longer
-- change the function's privileges.
grant execute on function fixture_lookup.memberships_of_principal(text, text) to nexus_app;

-- The new owner needs CREATE on the schema for ALTER ... OWNER TO to succeed. It exists only
-- inside this transaction: no other session ever sees it, and a failure anywhere in this
-- migration rolls it back together with everything else.
grant create on schema fixture_lookup to nexus_lookup;
alter function fixture_lookup.memberships_of_principal(text, text) owner to nexus_lookup;
revoke create on schema fixture_lookup from nexus_lookup;
