--liquibase formatted sql

--changeset nexus:payments-notifications-table
--comment: The charges that the provider announced and has not been asked about yet (PAY-05), isolated by organization with Row-Level Security.

-- What a row is: one charge of one payment about which the provider sent a notification. It is a
-- reason to ask, and never evidence: what happened to the charge is only what the provider answers
-- when it is asked with our credentials (ADR-007, section 6). So nothing the notification says
-- about the money is kept here, nor anything about the payer.
--
-- Why by charge, and not one row for each message. The official message has no identifier of its
-- own, so there is nothing to recognize a repetition by. And there is no need: a repetition, or a
-- message out of order, finds the same row and asks the same question again. The table grows with
-- the charges, and not with how many times the provider insists.
--
-- Why not a column of payment_checks, where the charge that a person located is. Two charges of one
-- payment may be announced within seconds, and that is exactly the case that must not be lost: the
-- second one would hide the first, and somebody's money with it.
--
-- answered_at null means that the provider has not answered about the charge since the last time it
-- announced something.
--
-- The foreign key locks payments against writes while it is created. It waits five seconds at most:
-- then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

create table public.payment_notifications (
  tenant_id          uuid        not null,
  payment_id         uuid        not null,
  provider_reference text        not null,
  -- The last time it was announced.
  received_at        timestamptz not null default clock_timestamp(),
  answered_at        timestamptz,
  constraint payment_notifications_pkey
    primary key (tenant_id, payment_id, provider_reference),
  constraint payment_notifications_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  -- The same shape of payments.provider_reference: the value goes into the path of a request.
  constraint payment_notifications_provider_reference_valid
    check (provider_reference ~ '^[A-Za-z0-9_-]{1,64}$')
);

alter table public.payment_notifications enable row level security;
alter table public.payment_notifications force row level security;

create policy payment_notifications_tenant_isolation on public.payment_notifications
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Nothing is deleted: a charge that was announced and never answered about is what explains, to
-- whoever investigates it, why the payment is still being asked about.
grant select on public.payment_notifications to nexus_app;
grant insert (tenant_id, payment_id, provider_reference) on public.payment_notifications to nexus_app;
grant update (received_at, answered_at) on public.payment_notifications to nexus_app;

--changeset nexus:payments-identifier-index
--comment: A payment is found by its own identifier alone, without knowing the organization (PAY-05).

-- The key of payments begins with the organization, which is what a notification cannot tell. The
-- index is unique because the answer has to be one payment, whatever the organization: the
-- identifier is random, so no legitimate row is ever refused.
--
-- Creating the index holds the writes of the table until it ends. The wait for that lock is
-- bounded: then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

create unique index payments_identifier_once on public.payments (id);

--changeset nexus:payments-notification-lookup-reads
--comment: What the two lookups below read besides what the lookup role already reads (ADR-013). Declared in ApprovedLookupAccess.APPLICATION.

-- Which charge, at which provider. It is what they compare with, and never what they answer.
set local lock_timeout = '5s';

grant select (provider, provider_reference) on public.payments to nexus_lookup;

--changeset nexus:payments-lookup-payment-of-charge splitStatements:true
--comment: lookup.payment_of_charge: which payment has exactly this charge at this provider (PAY-05, ADR-013).

-- Contract: the organization and the identifier of the one payment that has the charge, or no row.
-- Nothing else about it: no status, no amount, no person.
--
-- Why it exists: a notification names a charge and cannot be trusted to name an organization. The
-- organization comes from this association, which the platform wrote when it created the charge,
-- and is known before there is a tenant transaction to work in.
create function lookup.payment_of_charge(p_provider text, p_charge text)
  returns table (tenant_id uuid, payment_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select p.tenant_id, p.id
    from public.payments p
   where p.provider = p_provider and p.provider_reference = p_charge
$$;

revoke all on function lookup.payment_of_charge(text, text) from public;
grant execute on function lookup.payment_of_charge(text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.payment_of_charge(text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-lookup-payment-by-identifier splitStatements:true
--comment: lookup.payment_by_identifier: the organization of one payment of this provider, by our own identifier (PAY-05, ADR-013).

-- Contract: as above, for a payment that does not know its charge yet, because the answer to its
-- creation was lost or has not arrived. The provider returns our identifier in the notification,
-- and this is the only automatic way to such a payment (ADR-007, section 3).
--
-- The provider is part of the question: a notification of one provider never reaches a payment that
-- was made with another, such as one of the simulated provider.
create function lookup.payment_by_identifier(p_provider text, p_payment uuid)
  returns table (tenant_id uuid, payment_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select p.tenant_id, p.id
    from public.payments p
   where p.id = p_payment and p.provider = p_provider
$$;

revoke all on function lookup.payment_by_identifier(text, uuid) from public;
grant execute on function lookup.payment_by_identifier(text, uuid) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.payment_by_identifier(text, uuid) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
