--liquibase formatted sql

--changeset nexus:projects-participant-privileges
--comment: Project participants (PRJ-05): the runtime role reads when a member was assigned and removes assignments.

-- assigned_at is what the participant list shows. DELETE removes one assignment at a manager's
-- request, or all of a member's assignments when its membership ends (GOV-05 Q6), always under
-- the project_members_tenant_isolation policy. No UPDATE: an assignment is recorded or removed,
-- never edited, so the database time in assigned_at stays the one of the assignment.
grant select (assigned_at) on public.project_members to nexus_app;
grant delete on public.project_members to nexus_app;

--changeset nexus:projects-participants-by-identity-index
--comment: Every assignment of one member in one organization, for the cleanup when its membership ends.

-- The primary key leads with (tenant_id, project_id) and cannot find a member's rows across
-- projects without scanning the organization's assignments. The departure of a member deletes
-- exactly those rows inside the removal's transaction, so the lookup must not grow with the
-- organization's projects. It also serves the foreign key to memberships.
create index project_members_by_identity on public.project_members (tenant_id, identity_id);
