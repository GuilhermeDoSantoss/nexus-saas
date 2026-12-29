--liquibase formatted sql

--changeset nexus:payments-table
--comment: The charges of each organization for the paid plan (PAY-02, ADR-007), isolated by organization with Row-Level Security.

-- What a row is: member R of organization T asked to buy plan P, for this price and this many days,
-- with this method. The row exists before the provider is called, so a failure never leaves a charge
-- there that nobody knows here. The price and the period are copied from the catalog: a later change
-- of the catalog does not change what was bought.
--
-- What the database guarantees by itself, because no application code sees every concurrent request:
--   payments_idempotency_key_once    repeating a request does not create a second charge;
--   payments_one_open_per_organization  an organization has one charge without an outcome at a time,
--                                    whatever the plan and the method (ADR-007, section 5);
--   payments_provider_reference_once a charge of the provider belongs to at most one payment.
-- The transitions between statuses are decided in the domain (PaymentStatus). The trigger below
-- refuses the ones that do not exist, because the history they would leave cannot be corrected.
--
-- What is not here, on purpose: any data of the payer or of a card (GOV-19; a test compares the
-- columns with a closed list), and a column for the idempotency key sent to the provider. That key
-- is derived from the identifier of the payment, which is random, is stored before the call and
-- stands for one charge: a second value would have to be kept in step with it forever. How the
-- provider treats the key is still to be proven in its sandbox (ADR-007, section 3).
--
-- What is not checked, on purpose: that an instant is after another. The deadline is the provider's,
-- and its clock may disagree with ours. The confirmation is dated by the transaction that makes it,
-- which may have begun before the payment was created. Neither may stop the record of a charge.
--
-- requested_by and plan_code have no index: a foreign key needs one only when the row it points to
-- is deleted or changes its key, and memberships and plans do neither.
--
-- A foreign key locks the table it points to against writes while it is created. It waits five
-- seconds at most: then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

create table public.payments (
  tenant_id          uuid        not null,
  id                 uuid        not null,
  requested_by       uuid        not null,
  plan_code          text        not null,
  period_days        integer     not null,
  amount_cents       bigint      not null,
  currency           text        not null,
  method             text        not null,
  status             text        not null default 'CREATED',
  -- Which gateway made the charge: a charge of the simulated one is never asked of the real one.
  provider           text        not null,
  provider_reference text,
  idempotency_key    text        not null,
  payload_hash       text        not null,
  -- The copy and paste code of a Pix, kept so that the payer can come back to it after closing the
  -- page, and only while it can still be useful.
  pix_code           text,
  expires_at         timestamptz,
  confirmed_at       timestamptz,
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now(),
  version            bigint      not null default 0,
  constraint payments_pkey primary key (tenant_id, id),
  -- The person who asked is (or was) a member of this very organization; a membership is revoked,
  -- never deleted. It also ties the payment to an organization that exists.
  constraint payments_requested_by_fkey
    foreign key (tenant_id, requested_by) references public.memberships (tenant_id, identity_id),
  constraint payments_plan_fkey foreign key (plan_code) references public.plans (code),
  constraint payments_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  constraint payments_plan_is_paid check (plan_code <> 'FREE'),
  constraint payments_period_positive check (period_days > 0),
  constraint payments_amount_positive check (amount_cents > 0),
  constraint payments_currency_valid check (currency = 'BRL'),
  constraint payments_method_valid check (method in ('PIX', 'DEBIT_CARD', 'CREDIT_CARD')),
  constraint payments_status_valid
    check (status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING', 'CONFIRMED', 'DECLINED',
                      'EXPIRED', 'CANCELED')),
  constraint payments_provider_valid check (provider in ('PAGBANK', 'SIMULATED')),
  constraint payments_provider_reference_valid
    check (provider_reference ~ '^[A-Za-z0-9_-]{1,64}$'),
  constraint payments_idempotency_key_valid
    check (idempotency_key ~ '^[A-Za-z0-9_-]{16,128}$'),
  constraint payments_payload_hash_valid check (payload_hash ~ '^[0-9a-f]{64}$'),
  constraint payments_version_not_negative check (version >= 0),
  -- The invariants of the Payment aggregate, one constraint for each.
  constraint payments_only_pix_has_deadline
    check ((method = 'PIX') = (expires_at is not null)),
  constraint payments_only_pix_waits_or_expires
    check (method = 'PIX' or status not in ('AWAITING_PAYMENT', 'EXPIRED')),
  constraint payments_payable_has_reference
    check (provider_reference is not null or status not in ('AWAITING_PAYMENT', 'CONFIRMED')),
  constraint payments_confirmation_consistent
    check ((status = 'CONFIRMED') = (confirmed_at is not null)),
  -- Kept only for a Pix that is not finished: the statement that finishes a payment erases it.
  constraint payments_pix_code_only_while_open
    check (pix_code is null
      or (method = 'PIX' and status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
        and char_length(pix_code) between 1 and 1024))
);

create unique index payments_idempotency_key_once
  on public.payments (tenant_id, idempotency_key);

create unique index payments_one_open_per_organization
  on public.payments (tenant_id)
  where status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING');

create unique index payments_provider_reference_once
  on public.payments (provider, provider_reference)
  where provider_reference is not null;

alter table public.payments enable row level security;
alter table public.payments force row level security;

create policy payments_tenant_isolation on public.payments
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role. INSERT names no status, reference, confirmation, version or timestamps: a payment is
-- always born CREATED, at version 0, with the database's time. UPDATE covers only what the life of a
-- charge changes. What was bought, by whom, for how much and with which key is never the
-- application's to change, and nothing is deleted (GOV-39: no financial record is removed).
grant select (tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method,
              status, provider, provider_reference, idempotency_key, payload_hash, pix_code,
              expires_at, confirmed_at, created_at, updated_at, version)
  on public.payments to nexus_app;
grant insert (tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method,
              provider, idempotency_key, payload_hash, expires_at)
  on public.payments to nexus_app;
grant update (status, provider_reference, pix_code, expires_at, confirmed_at)
  on public.payments to nexus_app;

--changeset nexus:payments-status-changes-table
--comment: Append-only history of the statuses of each payment (PAY-02), written by the database itself.

-- One row for the creation and one for each change of status, with the version that the change
-- produced and the same instant that the payment carries. It answers, for one payment, what happened
-- and in which order. It does not say who asked nor through which request: that is an event of the
-- audit trail, recorded by the use case in the same transaction (AUD-02).
--
-- The rows are written by a trigger of payments, in the transaction of the change: no path of the
-- application can move a payment and forget the history, and none can move the history alone.
create table public.payment_status_changes (
  tenant_id   uuid        not null,
  payment_id  uuid        not null,
  version     bigint      not null,
  from_status text,
  to_status   text        not null,
  changed_at  timestamptz not null,
  constraint payment_status_changes_pkey primary key (tenant_id, payment_id, version),
  constraint payment_status_changes_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  -- The creation, and only it, comes from no status. The statuses are those of payments, which
  -- checks them before the trigger copies them here.
  constraint payment_status_changes_creation_comes_from_nothing
    check ((version = 0) = (from_status is null)),
  constraint payment_status_changes_moves check (from_status is distinct from to_status)
);

alter table public.payment_status_changes enable row level security;
alter table public.payment_status_changes force row level security;

create policy payment_status_changes_tenant_isolation on public.payment_status_changes
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- The trigger writes with the rights of whoever changed the payment, so the runtime role needs the
-- INSERT; payments_protect_records refuses one that does not come from the trigger. No SELECT:
-- nothing in the product reads the history yet.
grant insert (tenant_id, payment_id, version, from_status, to_status, changed_at)
  on public.payment_status_changes to nexus_app;

--changeset nexus:payments-divergences-table
--comment: Money that the provider received and that does not fit its payment (PAY-02, GOV-39): recorded once, never discarded, treated by a person.

-- A payment and the money received for it are separate facts. When they disagree nothing is activated
-- and the money is written here for a person to handle; the payment only changes when the money is
-- its own, as in a payment confirmed while a paid period is already in force.
--
-- The provider shows the same money every time it is asked, and the reason may change meanwhile (the
-- payment expires, and what was another amount becomes a late payment). So a divergence is one per
-- payment, reference at the provider and amount, and the first reason stays.
create table public.payment_divergences (
  tenant_id          uuid        not null,
  id                 uuid        not null,
  payment_id         uuid        not null,
  provider_reference text        not null,
  amount_cents       bigint      not null,
  currency           text        not null,
  reason             text        not null,
  detected_at        timestamptz not null default clock_timestamp(),
  constraint payment_divergences_pkey primary key (tenant_id, id),
  constraint payment_divergences_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  constraint payment_divergences_once
    unique (tenant_id, payment_id, provider_reference, amount_cents, currency),
  constraint payment_divergences_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  constraint payment_divergences_provider_reference_valid
    check (provider_reference ~ '^[A-Za-z0-9_-]{1,64}$'),
  constraint payment_divergences_amount_positive check (amount_cents > 0),
  -- Any currency, unlike payments: money in another one is precisely a divergence.
  constraint payment_divergences_currency_valid check (currency ~ '^[A-Z]{3}$'),
  -- DUPLICATE_PAYMENT is a valid payment made while a paid period is in force (GOV-39). The payment
  -- alone cannot know it, so the domain has no such reason yet: it comes with the activation.
  constraint payment_divergences_reason_valid
    check (reason in ('LATE_PAYMENT', 'AMOUNT_MISMATCH', 'ANOTHER_CHARGE', 'DUPLICATE_PAYMENT'))
);

alter table public.payment_divergences enable row level security;
alter table public.payment_divergences force row level security;

create policy payment_divergences_tenant_isolation on public.payment_divergences
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- The runtime role records and does not read back: whether the divergence is new is told by the
-- number of rows written.
grant insert (tenant_id, id, payment_id, provider_reference, amount_cents, currency, reason)
  on public.payment_divergences to nexus_app;

--changeset nexus:payments-guard-change splitStatements:false
--comment: A payment only makes the transitions that exist, never changes its outcome nor its charge at the provider, and every change moves its version (PAY-02, GOV-05).

-- The domain already refuses all three. They are repeated here because the harm is money: a finished
-- payment that goes back frees or blocks another charge of the organization, and a replaced reference
-- hides the charge that may have been paid. The reference may still be learned after the outcome,
-- once: the answer to the creation can be lost and arrive with a later notification.
--
-- The transitions are refused for what the history would say. A caller of the domain may take two
-- steps (CREATED, PROCESSING, CONFIRMED) and store only the last: the history would then show a
-- payment confirmed without ever having been with the provider, and it is never corrected. The two
-- conditions below, together, are the whole table of PaymentStatus; a test compares the 49 pairs.
--
-- The version and the change time are the database's, whatever the writer put in them, so optimistic
-- concurrency cannot be bypassed (the same rule as tasks_stamp_revision). clock_timestamp(), not
-- now(): the transaction may have waited for a lock before changing the row.
create function public.payments_guard_change()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if old.status in ('CONFIRMED', 'DECLINED', 'EXPIRED', 'CANCELED')
      and (new.status, new.expires_at, new.confirmed_at)
        is distinct from (old.status, old.expires_at, old.confirmed_at) then
    raise exception 'the outcome of a payment is final'
      using errcode = 'check_violation', constraint = 'payments_outcome_is_final';
  end if;
  if new.status is distinct from old.status
      and (new.status = 'CREATED'
        or old.status = 'CREATED' and new.status in ('CONFIRMED', 'EXPIRED')) then
    raise exception 'a payment does not go from % to %', old.status, new.status
      using errcode = 'check_violation', constraint = 'payments_transition_exists';
  end if;
  if old.provider_reference is not null
      and new.provider_reference is distinct from old.provider_reference then
    raise exception 'the charge of a payment at the provider is never replaced'
      using errcode = 'check_violation', constraint = 'payments_provider_reference_is_final';
  end if;
  new.version := old.version + 1;
  new.updated_at := clock_timestamp();
  return new;
end
$$;

revoke all on function public.payments_guard_change() from public;

create trigger payments_guard_change
  before update on public.payments
  for each row execute function public.payments_guard_change();

--changeset nexus:payments-record-status-change splitStatements:false
--comment: Writes the history of a payment in the statement that creates it or changes its status (PAY-02).

-- After the row, so the constraints have accepted the change and the version is the final one. A
-- change that keeps the status (a reference learned, a deadline corrected) writes no history.
create function public.payments_record_status_change()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  insert into public.payment_status_changes
      (tenant_id, payment_id, version, from_status, to_status, changed_at)
    values (new.tenant_id, new.id, new.version,
            case when tg_op = 'UPDATE' then old.status end, new.status, new.updated_at);
  return null;
end
$$;

revoke all on function public.payments_record_status_change() from public;

create trigger payments_record_creation
  after insert on public.payments
  for each row execute function public.payments_record_status_change();

create trigger payments_record_status_change
  after update on public.payments
  for each row when (old.status is distinct from new.status)
  execute function public.payments_record_status_change();

--changeset nexus:payments-protect-records splitStatements:false
--comment: No financial record is deleted, and the history and the divergences are never rewritten (PAY-02, GOV-39).

-- The runtime role has none of these privileges; the triggers refuse everyone else, as in the audit
-- trail. The history has one more rule: it is only written by the trigger of payments, which runs one
-- level deeper than a statement sent by a client.
create function public.payments_protect_records()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if tg_op = 'INSERT' and pg_trigger_depth() > 1 then
    return new;
  end if;
  raise exception '% keeps financial records: % refused', tg_table_name, tg_op
    using errcode = 'insufficient_privilege';
end
$$;

revoke all on function public.payments_protect_records() from public;

create trigger payments_reject_delete
  before delete on public.payments
  for each row execute function public.payments_protect_records();

create trigger payments_reject_truncate
  before truncate on public.payments
  for each statement execute function public.payments_protect_records();

create trigger payment_status_changes_reject_direct_write
  before insert or update or delete on public.payment_status_changes
  for each row execute function public.payments_protect_records();

create trigger payment_status_changes_reject_truncate
  before truncate on public.payment_status_changes
  for each statement execute function public.payments_protect_records();

create trigger payment_divergences_reject_change
  before update or delete on public.payment_divergences
  for each row execute function public.payments_protect_records();

create trigger payment_divergences_reject_truncate
  before truncate on public.payment_divergences
  for each statement execute function public.payments_protect_records();
