--liquibase formatted sql

--changeset nexus:organizations-invitation-acceptance-privileges
--comment: The runtime may record who accepted an invitation (ACC-04). The trigger invitations_guard_transition and the CHECK invitations_acceptance_consistent already bind it to the PENDING to ACCEPTED transition.

grant update (accepted_by) on public.invitations to nexus_app;

--changeset nexus:organizations-invitation-acceptance-lookup-reads
--comment: What the acceptance lookup reads, for the lookup role only (ADR-013). Declared in ApprovedLookupAccess.APPLICATION.

-- The token hash is readable by the lookup role only, through the function below; the runtime role
-- still has no privilege on that column.
grant select (tenant_id, id, token_hash) on public.invitations to nexus_lookup;
create policy invitations_lookup_read on public.invitations
  for select to nexus_lookup
  using (true);

--changeset nexus:organizations-lookup-invitation-by-token-hash splitStatements:true
--comment: Restricted lookup of the one invitation a token belongs to, before any tenant context exists (ACC-04, ADR-013).

-- Contract: for exactly this SHA-256 (32 bytes), the organization and the identifier of the one
-- invitation that carries it; nothing for any other value. Equality on a unique column, so at most
-- one row: no listing, no search by address or organization, and the hash is never returned. The
-- status is not filtered here: the acceptance decides, under a row lock, inside the organization's
-- transaction, after checking that the signed-in person is the recipient.
--
-- Trust boundary: the argument must be the hash the application computed from the token the person
-- presented. Knowing an organization or an invitation identifier gives nothing: only the secret
-- token leads here.
create function lookup.invitation_by_token_hash(p_token_hash bytea)
  returns table (tenant_id uuid, invitation_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select i.tenant_id, i.id
    from public.invitations i
   where i.token_hash = p_token_hash
$$;

revoke all on function lookup.invitation_by_token_hash(bytea) from public;
grant execute on function lookup.invitation_by_token_hash(bytea) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.invitation_by_token_hash(bytea) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
