--liquibase formatted sql

--changeset nexus:organizations-provisioning-requests-table
--comment: Idempotency record of organization provisioning (ORG-02), a global table decided by ADR-014 (GOV-24, alternative A): the runtime role only inserts, bound to the tenant of its transaction; a previous result is read only through lookup.provisioning_result. Checked by GlobalTableCatalog.

-- What a row is: identity X asked to perform operation Y with key K; the command's fingerprint was
-- F and it created organization T. It exists before the organization does (the key arrives with the
-- request), which is why it cannot be tenant-scoped, and it tells who created which organization,
-- which is why the runtime role may not read it (ADR-014).
--
-- Why these columns: the approved relational model, with operation in the key (ADR-014) so one key
-- can serve different operations. payload_hash is a SHA-256 of the canonical command, never the
-- command itself: no name or slug is stored here. created_at is the database's. The organization
-- created is organization_id, not tenant_id: it is a reference to the result, not an isolation key,
-- and every table with a tenant_id column is held to the tenant-scoped baseline (ISO-02).
--
-- Retention: rows are kept. ADR-014 states that keys expire and leaves the period to ORG-02; no
-- period has been approved and there is no scheduler, so none is invented here (pending decision,
-- registered in the checklist). Expiring keys later is a new changeset and a purge job.
create table public.provisioning_requests (
  identity_id     uuid        not null,
  operation       text        not null,
  idempotency_key text        not null,
  payload_hash    text        not null,
  organization_id uuid        not null,
  created_at      timestamptz not null default now(),
  constraint provisioning_requests_pkey primary key (identity_id, operation, idempotency_key),
  constraint provisioning_requests_identity_fkey
    foreign key (identity_id) references public.identities (id),
  -- Deferred to commit: the request row is the first write of the provisioning transaction, so
  -- that two concurrent requests with the same key serialize on this primary key before anything
  -- else is written; the organization it points to is inserted right after, in the same
  -- transaction. A transaction that commits without that organization fails here.
  constraint provisioning_requests_organization_fkey
    foreign key (organization_id) references public.tenants (id) deferrable initially deferred,
  constraint provisioning_requests_operation_valid check (operation in ('organization.create')),
  -- The key format the API accepts: an opaque token, typically a UUID; never free text.
  constraint provisioning_requests_key_format
    check (idempotency_key ~ '^[A-Za-z0-9_-]{16,128}$'),
  constraint provisioning_requests_payload_hash_format check (payload_hash ~ '^[0-9a-f]{64}$')
);

-- One organization is created by at most one request row; this index also keeps the tenant foreign
-- key cheap to check.
create unique index provisioning_requests_organization_id_key
  on public.provisioning_requests (organization_id);

alter table public.provisioning_requests enable row level security;
alter table public.provisioning_requests force row level security;

-- The runtime role registers a request only for the organization its transaction is bound to: a
-- request row can never point at an organization other than the one being created. No read policy:
-- the runtime role cannot select from this table at all (ADR-014).
create policy provisioning_requests_runtime_registration on public.provisioning_requests
  for insert to nexus_app
  with check (organization_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant insert (identity_id, operation, idempotency_key, payload_hash, organization_id)
  on public.provisioning_requests to nexus_app;

--changeset nexus:organizations-provisioning-lookup-reads
--comment: What the provisioning lookup reads, column by column, for the lookup role only (ADR-013, ADR-014). Declared in ApprovedLookupAccess.APPLICATION.

grant select (identity_id, operation, idempotency_key, payload_hash, organization_id)
  on public.provisioning_requests to nexus_lookup;
create policy provisioning_requests_lookup_read on public.provisioning_requests
  for select to nexus_lookup
  using (true);

--changeset nexus:organizations-lookup-provisioning-result splitStatements:true
--comment: Restricted lookup of a previous provisioning result (ADR-014 item 4, ADR-013 recipe): exactly one (identity, operation, key), two columns out. Called by the provisioning use case when its request row already exists.

-- Contract: for exactly this identity, operation and key, the fingerprint of the original command
-- and the organization it created; nothing for any other combination. Equality only, STRICT, at
-- most one row (the primary key). The caller compares the fingerprint itself and never learns
-- anything about another identity's requests.
--
-- Trust boundary: p_identity must be the identity of the authenticated session, registered at
-- login; the database cannot check that. The provisioning use case is the only intended caller and
-- takes the identity from the tenant context that access built from the session.
create function lookup.provisioning_result(p_identity uuid, p_operation text, p_key text)
  returns table (payload_hash text, organization_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select r.payload_hash, r.organization_id
    from public.provisioning_requests r
   where r.identity_id = p_identity
     and r.operation = p_operation
     and r.idempotency_key = p_key
$$;

revoke all on function lookup.provisioning_result(uuid, text, text) from public;
grant execute on function lookup.provisioning_result(uuid, text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.provisioning_result(uuid, text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
