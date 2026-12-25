--liquibase formatted sql

--changeset nexus:projects-archive-privilege
--comment: Project archiving (PRJ-04): the runtime role may change the status of a project, and the database decides when it was archived and that it never comes back.

-- What changes: archiving is the only change of status the product has (DELETE means archive, no
-- physical deletion, FR-PRJ-07), so the runtime role gains UPDATE on status. Not on archived_at:
-- when a project was archived is the database's, like the time of an audit event, stamped by the
-- trigger below. Isolation is unchanged: the canonical policy of projects is FOR ALL, so the update
-- reaches only the organization of the transaction and cannot move a row to another one.
grant update (status) on public.projects to nexus_app;

--changeset nexus:projects-stamp-archive-function splitStatements:false
--comment: The function that stamps the archiving of a project and refuses its reactivation; one statement, so its body is never split.

-- ACTIVE to ARCHIVED: archived_at becomes the transaction's time. ARCHIVED to anything else: refused,
-- because reactivating a project would take a slot of the plan's quota outside the quota's own
-- transaction (DOMAIN_RULES section 1, rule 5: unarchiving is out of scope, and would have to pass
-- the same atomic check as a creation). Otherwise the stored archived_at is kept, which also discards
-- any value a privileged writer tried to put there. The constraint projects_archive_consistent still
-- checks the result. The version and change time are moved by projects_stamp_revision, which fires on
-- every update, so an archive moves the version exactly once. Runs with the caller's rights and reads
-- nothing.
create function public.projects_stamp_archive()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if old.status = 'ARCHIVED' and new.status <> 'ARCHIVED' then
    raise exception 'an archived project cannot be reactivated'
      using errcode = 'check_violation', constraint = 'projects_archive_is_final';
  elsif old.status = 'ACTIVE' and new.status = 'ARCHIVED' then
    new.archived_at := now();
  else
    new.archived_at := old.archived_at;
  end if;
  return new;
end
$$;

--changeset nexus:projects-stamp-archive-trigger
--comment: Fires the archive stamp on every update of a project.

revoke all on function public.projects_stamp_archive() from public;

create trigger projects_stamp_archive
  before update on public.projects
  for each row execute function public.projects_stamp_archive();
