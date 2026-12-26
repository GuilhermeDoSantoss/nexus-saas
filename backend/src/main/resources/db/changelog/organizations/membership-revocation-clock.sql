--liquibase formatted sql

--changeset nexus:memberships-stamp-revocation-clock splitStatements:false
--comment: The end of a membership is the moment of the revocation (clock_timestamp), not the start of the revoking transaction, so it never precedes the membership's creation.

-- Same defect as tasks_stamp_revision (tasks/task-revision-clock.sql): a removal that began before
-- a membership was created (an invitation accepted while the removal waited for its locks) would
-- stamp revoked_at earlier than created_at and be refused by memberships_revoked_after_created.
-- The transitions are unchanged: ACTIVE to REVOKED stamps the end, a return to ACTIVE clears it, and
-- anything else keeps the stored value.
create or replace function public.memberships_stamp_revocation()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if new.status = 'REVOKED' and old.status = 'ACTIVE' then
    new.revoked_at := clock_timestamp();
  elsif new.status = 'ACTIVE' then
    new.revoked_at := null;
  else
    new.revoked_at := old.revoked_at;
  end if;
  return new;
end
$$;
