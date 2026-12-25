--liquibase formatted sql

--changeset nexus:tasks-table
--comment: The tasks of a project (TSK-01, GOV-05, GOV-13), isolated by organization with Row-Level Security.

-- What a row is: in organization T, task X of project P, created by member C, optionally assigned
-- to participant A of P, with an optional due date. The status names are the state machine of
-- TaskStatus (GOV-05); the transitions themselves are decided in the domain, which is the only
-- writer of the status.
--
-- Integrity by composite foreign keys, all leading with tenant_id, so no row can point into another
-- organization even if a caller passed one:
--   tasks_project_fkey   the project belongs to the same organization;
--   tasks_created_by_fkey the creator is (or was) a member of the same organization;
--   tasks_assignee_fkey  the assignee takes part in this very project (project_members), not just
--                        in the organization. NO ACTION on purpose: removing a participant who
--                        still has tasks fails, so the application must first unassign them
--                        itself, in the same transaction, with an audit event for each task
--                        (GOV-05). A silent SET NULL would lose that trail.
create table public.tasks (
  tenant_id            uuid        not null,
  id                   uuid        not null,
  project_id           uuid        not null,
  title                text        not null,
  description          text,
  status               text        not null default 'TODO',
  assignee_identity_id uuid,
  due_date             date,
  created_by           uuid        not null,
  created_at           timestamptz not null default now(),
  updated_at           timestamptz not null default now(),
  version              bigint      not null default 0,
  constraint tasks_pkey primary key (tenant_id, id),
  constraint tasks_project_fkey
    foreign key (tenant_id, project_id) references public.projects (tenant_id, id),
  constraint tasks_created_by_fkey
    foreign key (tenant_id, created_by) references public.memberships (tenant_id, identity_id),
  constraint tasks_assignee_fkey
    foreign key (tenant_id, project_id, assignee_identity_id)
    references public.project_members (tenant_id, project_id, identity_id),
  constraint tasks_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  -- Mirrors TaskTitle, the same rule as projects_name_valid (BoundedText, one line).
  constraint tasks_title_valid
    check (
      char_length(title) between 1 and 150
      and title is nfc normalized
      and title !~ '[\x01-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]'
      and title !~ '[\u0085\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]'
      and title !~ '^ | $|  '
    ),
  -- Mirrors TaskDescription: the line feed is the only control character kept.
  constraint tasks_description_valid
    check (
      description is null
      or (
        char_length(description) between 1 and 2000
        and description is nfc normalized
        and description !~ '[\x01-\x09\x0b-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]'
        and description !~ '^[[:space:]]|[[:space:]]$'
      )
    ),
  constraint tasks_status_valid
    check (status in ('TODO', 'IN_PROGRESS', 'BLOCKED', 'DONE', 'CANCELED')),
  constraint tasks_version_not_negative check (version >= 0),
  constraint tasks_updated_after_created check (updated_at >= created_at)
);

alter table public.tasks enable row level security;
alter table public.tasks force row level security;

create policy tasks_tenant_isolation on public.tasks
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role. INSERT names no status, version or timestamps: a task is always born TODO at
-- version 0 with the database's time. UPDATE covers only what a task change writes (title,
-- description, status, assignee, due date); the project, the organization, the creator, the
-- version and the timestamps are never the application's to write. No DELETE: tasks are not
-- deleted in the P0.
grant select (tenant_id, id, project_id, title, description, status, assignee_identity_id,
              due_date, created_by, created_at, updated_at, version)
  on public.tasks to nexus_app;
grant insert (tenant_id, id, project_id, title, description, assignee_identity_id, due_date,
              created_by)
  on public.tasks to nexus_app;
grant update (title, description, status, assignee_identity_id, due_date)
  on public.tasks to nexus_app;

--changeset nexus:tasks-stamp-revision-function splitStatements:false
--comment: Every change of a task moves its version by one and stamps the change time; one statement, so its body is never split.

-- The same rule as projects_stamp_revision: whatever a writer put in either column is discarded, so
-- the optimistic concurrency of ADR-006 cannot be bypassed and an ETag always names one
-- representation. It also covers the unassignment the application performs when a participant
-- leaves (GOV-05): the task changed, so its version moves.
create function public.tasks_stamp_revision()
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

--changeset nexus:tasks-stamp-revision-trigger
--comment: Attaches the revision stamp to every update of a task.

revoke all on function public.tasks_stamp_revision() from public;

create trigger tasks_stamp_revision
  before update on public.tasks
  for each row execute function public.tasks_stamp_revision();

--changeset nexus:tasks-indexes
--comment: The task list of a project, and the tasks of one assignee.

-- tasks_listing: the order of a project's task list (TSK-02), newest first, ties by identifier,
-- read in index order with no sort.
create index tasks_listing on public.tasks (tenant_id, project_id, created_at desc, id desc);

-- tasks_by_assignee: the unassignment when a participant is removed from a project (tenant,
-- project, assignee) or leaves the organization (tenant, assignee), and the check the foreign key
-- tasks_assignee_fkey runs on every removal of a project_members row. Partial: unassigned tasks
-- are never looked up by assignee.
create index tasks_by_assignee on public.tasks (tenant_id, assignee_identity_id, project_id)
  where assignee_identity_id is not null;
