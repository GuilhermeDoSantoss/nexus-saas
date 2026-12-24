--liquibase formatted sql

--changeset nexus:projects-table
--comment: Projects of an organization (PRJ-01): tenant-scoped with the canonical policy and composite foreign keys. A project is created ACTIVE at version 0 in the same transaction that reserves its quota slot (ENT-02). Checked by TenantIsolationCatalog.

-- Columns (relational model, docs/architecture/data/relational-model.md):
--   name         normalized by the domain (ProjectName): NFC, one space between words, no control or
--                bidirectional formatting characters, 1 to 150 characters. Not unique: two projects
--                of an organization may share a name (no requirement asks otherwise).
--   description  optional (ProjectDescription): NFC, line breaks allowed, no other control or
--                bidirectional formatting characters, no surrounding whitespace, 1 to 2000
--                characters; absent is NULL, never an empty string.
--   status       ACTIVE counts in the quota; ARCHIVED (PRJ-04) does not. Created ACTIVE by default:
--                the runtime role cannot choose another status at creation.
--   created_by   the member who created it: a membership of the same organization. A membership is
--                never deleted (revocation is a status), so the creator stays referable after leaving.
--   version      optimistic concurrency (API-04); starts at 0 by default.
--   created_at, updated_at, archived_at  the database's clock.
create table public.projects (
  tenant_id   uuid        not null,
  id          uuid        not null,
  name        text        not null,
  description text,
  status      text        not null default 'ACTIVE',
  created_by  uuid        not null,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  archived_at timestamptz,
  version     bigint      not null default 0,
  constraint projects_pkey primary key (tenant_id, id),
  constraint projects_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  constraint projects_created_by_fkey
    foreign key (tenant_id, created_by) references public.memberships (tenant_id, identity_id),
  constraint projects_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  -- Mirrors ProjectName, character by character, as tenants_name_valid mirrors OrganizationName.
  constraint projects_name_valid
    check (
      char_length(name) between 1 and 150
      and name is nfc normalized
      and name !~ '[\x01-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]'
      and name !~ '[\u0085\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]'
      and name !~ '^ | $|  '
    ),
  -- Mirrors ProjectDescription: the line feed is the only control character kept.
  constraint projects_description_valid
    check (
      description is null
      or (
        char_length(description) between 1 and 2000
        and description is nfc normalized
        and description !~ '[\x01-\x09\x0b-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]'
        and description !~ '^[[:space:]]|[[:space:]]$'
      )
    ),
  constraint projects_status_valid check (status in ('ACTIVE', 'ARCHIVED')),
  constraint projects_archive_consistent check ((status = 'ARCHIVED') = (archived_at is not null)),
  constraint projects_version_not_negative check (version >= 0),
  constraint projects_updated_after_created check (updated_at >= created_at)
);

alter table public.projects enable row level security;
alter table public.projects force row level security;

create policy projects_tenant_isolation on public.projects
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role, creation only (PRJ-01): insert gets no status, version or timestamps, so a project
-- is always born ACTIVE at version 0 with the database's time. SELECT covers only what the creation
-- reads back through RETURNING for its 201 answer. Listing, reading, updating and archiving
-- (PRJ-02 to PRJ-04) add their own grants and indexes with their own evidence.
grant insert (tenant_id, id, name, description, created_by) on public.projects to nexus_app;
grant select (tenant_id, id, status, version, created_at) on public.projects to nexus_app;

--changeset nexus:projects-members-table
--comment: Members assigned to a project (FR-PRJ-02, PRJ-05). PRJ-01 only records the creator, in the creation transaction, so a MANAGER keeps access to the project they created; assigning and removing members is PRJ-05. Checked by TenantIsolationCatalog.

-- What a row is: identity Y takes part in project P of organization X. The primary key prevents a
-- duplicate assignment; the two composite foreign keys keep project and member in one organization.
create table public.project_members (
  tenant_id   uuid        not null,
  project_id  uuid        not null,
  identity_id uuid        not null,
  assigned_at timestamptz not null default now(),
  constraint project_members_pkey primary key (tenant_id, project_id, identity_id),
  constraint project_members_project_fkey
    foreign key (tenant_id, project_id) references public.projects (tenant_id, id),
  constraint project_members_membership_fkey
    foreign key (tenant_id, identity_id) references public.memberships (tenant_id, identity_id)
);

alter table public.project_members enable row level security;
alter table public.project_members force row level security;

create policy project_members_tenant_isolation on public.project_members
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role: record an assignment, at the database's time. Nothing else until PRJ-05.
grant insert (tenant_id, project_id, identity_id) on public.project_members to nexus_app;
