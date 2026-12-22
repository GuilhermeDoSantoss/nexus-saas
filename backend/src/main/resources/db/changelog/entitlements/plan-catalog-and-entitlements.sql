--liquibase formatted sql

--changeset nexus:entitlements-plan-catalog
--comment: Product plan catalog of ENT-01, a global table with the named read exception of ADR-014 (GOV-24, alternative A): the runtime role reads the catalog columns and writes nothing. Checked by GlobalTableCatalog.

-- What a row is: one plan of the product, the same for every organization. No customer data, no
-- personal data, no private financial data: that is what makes a read by every runtime transaction
-- acceptable here and nowhere else (ADR-014).
--
-- Why these columns and not the planned price and period: the price and the length of a PRO period
-- are still open (GOV-04). Inventing them would put a commercial decision in a migration. They
-- arrive in a later changeset with the payment capability (PAY-01), as new columns; nothing here
-- has to change. requires_payment states the rule the product already decided: FREE needs neither
-- card nor payment, PRO is activated only by a confirmed payment.
--
-- Why the limits live here and only here: the database is the single source of the numbers. The
-- domain knows plan codes, never limits; the conformance test compares these rows with the
-- documented catalog, so code, database and documentation cannot drift apart silently.
create table public.plans (
  code                 text    not null,
  active_project_limit integer not null,
  requires_payment     boolean not null,
  constraint plans_pkey primary key (code),
  -- The codes the domain knows (PlanCode). A new plan is a product decision and a migration, and
  -- the parity test fails until the domain knows it too.
  constraint plans_code_valid check (code in ('FREE', 'PRO')),
  constraint plans_active_project_limit_positive check (active_project_limit > 0)
);

-- The catalog of the Blueprint: FREE, 5 active projects, no payment; PRO, 50 active projects,
-- activated by a confirmed payment. Written before Row-Level Security is switched on because FORCE
-- applies to the owner too, and no policy lets anyone write this table: the catalog is written by
-- migrations only. A later change of the catalog does the same inside its own changeset (no force,
-- write, force again; DDL is transactional, so no other session ever sees the table unforced).
insert into public.plans (code, active_project_limit, requires_payment)
values ('FREE', 5, false),
       ('PRO', 50, true);

alter table public.plans enable row level security;
alter table public.plans force row level security;

-- The named exception of ADR-014: SELECT only, the catalog columns only, the runtime role only,
-- and a policy that does not narrow rows because every row is public product information. Declared
-- by name in GlobalTableDeclaration; any other global table with this shape fails the build.
create policy plans_catalog_read on public.plans
  for select to nexus_app
  using (true);
grant select (code, active_project_limit, requires_payment) on public.plans to nexus_app;

--changeset nexus:entitlements-subscriptions-table
--comment: Plan periods of an organization (ENT-01), tenant-scoped with the canonical policy. FREE is a permanent baseline row created at provisioning; PRO periods arrive with payments (PAY). Checked by TenantIsolationCatalog.

-- What a row is: organization X is on plan Y from starts_at to ends_at. The effective plan is
-- computed from the periods (ADR-012): a PRO period that covers now and is ACTIVE, otherwise FREE.
-- Hence FREE is one permanent row per organization, open-ended, and a PRO period is a separate,
-- bounded row bound to the payment that activated it (column added with PAY-02).
--
-- Why not "one ACTIVE row per organization" (the planned partial index): with FREE as a baseline,
-- an organization on PRO has two ACTIVE rows at once. The invariant that holds is "exactly one FREE
-- baseline"; the uniqueness of a PRO period per payment arrives with the payment column.
create table public.subscriptions (
  tenant_id uuid        not null,
  id        uuid        not null,
  plan_code text        not null,
  status    text        not null default 'ACTIVE',
  starts_at timestamptz not null default now(),
  ends_at   timestamptz,
  constraint subscriptions_pkey primary key (tenant_id, id),
  constraint subscriptions_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  constraint subscriptions_plan_fkey foreign key (plan_code) references public.plans (code),
  -- GOV-15: SUSPENDED blocks the PRO benefit after a confirmed reversal; expiry is not a status.
  constraint subscriptions_status_valid check (status in ('ACTIVE', 'SUSPENDED')),
  constraint subscriptions_period_valid check (ends_at is null or ends_at > starts_at),
  -- The baseline never ends; only paid periods are bounded.
  constraint subscriptions_free_is_open_ended check (plan_code <> 'FREE' or ends_at is null)
);

-- Exactly one FREE baseline per organization: a second provisioning of the same organization, or a
-- retry that slipped past idempotency, fails here instead of producing two baselines.
create unique index subscriptions_one_free_baseline
  on public.subscriptions (tenant_id)
  where plan_code = 'FREE';

-- The plan foreign key is checked on every insert; without an index on the referencing column, a
-- future catalog change would scan every subscription.
create index subscriptions_plan_code_idx on public.subscriptions (plan_code);

alter table public.subscriptions enable row level security;
alter table public.subscriptions force row level security;

create policy subscriptions_tenant_isolation on public.subscriptions
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role: only what provisioning does, start the FREE baseline. status and starts_at come
-- from their defaults, so a caller can neither backdate a period nor start one suspended. Reading
-- the effective plan, and writing paid periods, arrive with the capabilities that need them
-- (plan usage reading, PAY), each with its own grant.
grant insert (tenant_id, id, plan_code) on public.subscriptions to nexus_app;

--changeset nexus:entitlements-usage-table
--comment: Usage counter of an organization (ENT-01), one row per organization, created at provisioning with zero active projects. Tenant-scoped with the canonical policy. Checked by TenantIsolationCatalog.

-- What a row is: how much of its plan an organization uses now. One row, so the quota reservation
-- of ENT-02 has a single row to lock (ADR-006). Created at provisioning so that row always exists:
-- a reservation never has to decide between "no row" and "zero".
create table public.usage (
  tenant_id       uuid        not null,
  active_projects integer     not null default 0,
  updated_at      timestamptz not null default now(),
  constraint usage_pkey primary key (tenant_id),
  constraint usage_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  constraint usage_active_projects_not_negative check (active_projects >= 0)
);

alter table public.usage enable row level security;
alter table public.usage force row level security;

create policy usage_tenant_isolation on public.usage
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role: open the counter for its organization, at zero (the default). Reading and changing
-- it under a lock arrive with quota reservation (ENT-02).
grant insert (tenant_id) on public.usage to nexus_app;
