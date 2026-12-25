--liquibase formatted sql

--changeset nexus:projects-read-and-update-privileges
--comment: Project reading and updating (PRJ-02, PRJ-03): the runtime role reads every column a project representation shows, reads assignments, and may change only the name and the description.

-- What changes: until now the runtime role could insert a project and read back what the insert
-- returns (PRJ-01). Listing and reading a project need the name, the description, the creator and
-- the last change time; the visibility of a project for MANAGER, MEMBER and VIEWER depends on their
-- assignment, so the role reads assignments too (never writes them: administering participants is
-- PRJ-05).
--
-- UPDATE is granted on exactly the two columns a person edits. Not on status or archived_at
-- (archiving is PRJ-04), not on tenant_id, id, created_by or created_at (a project never moves,
-- changes creator or rewrites its history), and not on version or updated_at: the trigger below
-- moves those on every change, so no statement of the application can reset a version, skip one or
-- backdate a change. The same grant is what lets the application lock a project row before
-- changing it (SELECT ... FOR UPDATE needs UPDATE on a column). DELETE stays forbidden.
--
-- Isolation is unchanged: both canonical policies are FOR ALL, so a read or an update reaches only
-- the rows of the organization bound to the transaction (USING) and cannot move a row to another
-- one (WITH CHECK).
grant select (name, description, created_by, updated_at) on public.projects to nexus_app;
grant update (name, description) on public.projects to nexus_app;
grant select (tenant_id, project_id, identity_id) on public.project_members to nexus_app;

--changeset nexus:projects-stamp-revision-function splitStatements:false
--comment: The function that moves the version and the change time of a project; one statement, so its body is never split.

-- Every update of a project is a new revision: the version becomes the stored one plus one and the
-- change time becomes the transaction's. Whatever a writer put in either column is discarded, so
-- the optimistic concurrency of ADR-006 ("update ... where version = :read") cannot be bypassed and
-- a strong ETag always names one representation. The constraints projects_version_not_negative and
-- projects_updated_after_created still check the result. Runs with the caller's rights and reads
-- nothing.
create function public.projects_stamp_revision()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  new.version := old.version + 1;
  new.updated_at := now();
  return new;
end
$$;

--changeset nexus:projects-stamp-revision-trigger
--comment: Fires the revision stamp on every update of a project.

revoke all on function public.projects_stamp_revision() from public;

create trigger projects_stamp_revision
  before update on public.projects
  for each row execute function public.projects_stamp_revision();

--changeset nexus:projects-listing-index
--comment: The order of the project list (PRJ-02): newest first, ties by identifier, within one organization.

-- Measured before adding it (EXPLAIN ANALYZE as the runtime role, laboratory organizations of 10,
-- 1000 and 10000 projects, docs/architecture/PROJECT_ACCESS.md section 9): without it, the first
-- page of a 10000-project organization was a sequential scan of the whole table (11034 rows, other
-- organizations' included, removed by the filter) and a sort of every project of the organization,
-- 6.1 ms; with it, an index scan that reads the 51 rows the page needs, 0.15 ms, and no row of
-- another organization. Archived projects accumulate without bound, so the cost would grow with the
-- organization's history. The keyset predicate (created_at, id) < (:createdAt, :id) and the order by
-- match the index columns exactly.
create index projects_listing on public.projects (tenant_id, created_at desc, id desc);
