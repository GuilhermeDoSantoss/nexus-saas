--liquibase formatted sql

--changeset nexus:entitlements-project-quota-privileges
--comment: Quota reservation of ENT-02: the runtime role reads and advances the usage counter under a row lock, and reads the plan periods of its organization to find the effective plan. Column grants only; the policies of ENT-01 still confine every row to the organization of the transaction.

-- usage: the counter is read with SELECT ... FOR UPDATE, which PostgreSQL allows only with UPDATE on
-- at least one column, and advanced by one in the same transaction as the project insert. The
-- tenant_id column is not updatable: a counter never moves to another organization.
grant select (tenant_id, active_projects) on public.usage to nexus_app;
grant update (active_projects, updated_at) on public.usage to nexus_app;

-- subscriptions: the periods of the organization decide the effective plan (GOV-15): an ACTIVE PRO
-- period covering now, otherwise the FREE baseline. Read only; writing paid periods arrives with
-- payments (PAY), with its own grant.
grant select (tenant_id, plan_code, status, starts_at, ends_at) on public.subscriptions to nexus_app;
