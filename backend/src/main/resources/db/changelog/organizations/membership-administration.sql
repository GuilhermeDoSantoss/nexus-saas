--liquibase formatted sql

--changeset nexus:organizations-membership-administration
--comment: Member administration of ACC-02: the runtime role may change the role and the status of a membership, and the database stamps when a membership ends.

-- What changes: until now the runtime role could only insert a membership (ORG-06). Member
-- administration changes the role of a member and revokes a membership, so the runtime role gains
-- UPDATE on exactly those two columns. Not on tenant_id or identity_id (a membership never moves to
-- another organization or person), not on created_at, and not on revoked_at: when a membership
-- ended is the database's, like the time of an audit event, so no caller can backdate or hide a
-- removal. DELETE stays forbidden: a removed member is a revoked row, kept as history.
--
-- Isolation is unchanged: the canonical policy of memberships is FOR ALL, so an UPDATE reaches only
-- the rows of the organization bound to the transaction (USING) and cannot move a row to another
-- one (WITH CHECK).
--
-- The same grant is what lets the application lock membership rows (SELECT ... FOR UPDATE needs
-- UPDATE on a column): the protection of the last OWNER locks the active OWNER rows of the
-- organization, in identity order, before any change (ADR-005, ADR-006).
grant update (role, status) on public.memberships to nexus_app;

--changeset nexus:organizations-memberships-stamp-revocation-function splitStatements:false
--comment: The function that stamps when a membership ends; one statement, so its body is never split.

-- Stamps revoked_at from the status transition, so the column follows the status whoever writes
-- it. ACTIVE to REVOKED: now. REVOKED to ACTIVE (the return through a new invitation, ACC-04): the
-- end is cleared. Otherwise the stored value is kept, which also discards any value a privileged
-- writer tried to put there. The constraints memberships_revocation_consistent and
-- memberships_revoked_after_created still check the result. Runs with the caller's rights and reads
-- nothing.
create function public.memberships_stamp_revocation()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if new.status = 'REVOKED' and old.status = 'ACTIVE' then
    new.revoked_at := now();
  elsif new.status = 'ACTIVE' then
    new.revoked_at := null;
  else
    new.revoked_at := old.revoked_at;
  end if;
  return new;
end
$$;

--changeset nexus:organizations-memberships-stamp-revocation-trigger
--comment: Fires the stamping function on every update of a membership.

revoke all on function public.memberships_stamp_revocation() from public;

create trigger memberships_stamp_revocation
  before update on public.memberships
  for each row execute function public.memberships_stamp_revocation();
