--liquibase formatted sql

--changeset nexus:payments-operations-roles-preconditions
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:2 select count(*) from pg_roles where rolname in ('nexus_payment_operations', 'nexus_payment_operator') and not rolcanlogin and not rolsuper and not rolbypassrls
--comment: The roles of the payment operations are provisioned by infrastructure (infra/postgres/init), never by a migration. An existing database needs the step of the migration failure runbook (GOV-35, GOV-39).
select 1;

--changeset nexus:payments-treatments-table
--comment: What a person did about a payment that the platform could not settle by itself (PAY-06, GOV-39), isolated by organization with Row-Level Security.

-- What a row is: one act of a platform operator about one payment. The platform never moves
-- money: the money goes back at the provider, by hand, and the row says that it was done, by whom
-- and under which request. The five kinds are the five things a person may state:
--   DIVERGENCE      money that did not fit the payment was returned, or there was none to return;
--   REFUND          the money of a confirmed payment was returned to the payer;
--   CHARGEBACK      the money of a confirmed payment was taken back through the payer's bank;
--   CHARGE_LOCATED  the charge whose answer was lost is this one at the provider. It is a claim,
--                   and the provider is asked about it before anything changes;
--   NOT_CHARGED     no money was taken for a card whose answer was lost.
--
-- What the database guarantees by itself: a divergence is treated once, a payment is refunded,
-- charged back or closed as not charged once, and a treatment belongs to a payment, and to a
-- divergence, of the same organization.
--
-- What is not here: any text written by the operator. The reference is the number of the request
-- (ticket, incident) where the explanation is, so no data of a payer reaches this table.
--
-- The order of the locks is part of the change. The unique constraint and the foreign keys lock
-- the divergences and the payments against writes, and the version that is running writes a payment
-- first and its divergence after it. Payments is locked first, as it does. Each lock is waited for
-- five seconds at most: then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

lock table public.payments in share row exclusive mode;

-- What lets a treatment name its divergence together with the payment, and never one of another.
alter table public.payment_divergences
  add constraint payment_divergences_of_a_payment unique (tenant_id, payment_id, id);

create table public.payment_treatments (
  tenant_id          uuid        not null,
  id                 uuid        not null,
  payment_id         uuid        not null,
  kind               text        not null,
  divergence_id      uuid,
  outcome            text,
  provider_reference text,
  operator_id        uuid        not null,
  -- The number of the request at the operator's side, also the correlation id of the audit event,
  -- so the trail and this record meet.
  reference          text        not null,
  treated_at         timestamptz not null,
  constraint payment_treatments_pkey primary key (tenant_id, id),
  constraint payment_treatments_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  constraint payment_treatments_divergence_fkey
    foreign key (tenant_id, payment_id, divergence_id)
    references public.payment_divergences (tenant_id, payment_id, id),
  constraint payment_treatments_operator_fkey
    foreign key (operator_id) references public.platform_operators (id),
  constraint payment_treatments_kind_valid
    check (kind in ('DIVERGENCE', 'REFUND', 'CHARGEBACK', 'CHARGE_LOCATED', 'NOT_CHARGED')),
  -- Each kind says exactly what it is about, and nothing else.
  constraint payment_treatments_divergence_consistent
    check ((kind = 'DIVERGENCE') = (divergence_id is not null)
      and (kind = 'DIVERGENCE') = (outcome is not null)),
  constraint payment_treatments_charge_consistent
    check ((kind = 'CHARGE_LOCATED') = (provider_reference is not null)),
  constraint payment_treatments_outcome_valid
    check (outcome in ('MONEY_RETURNED', 'NOTHING_TO_RETURN')),
  constraint payment_treatments_provider_reference_valid
    check (provider_reference ~ '^[A-Za-z0-9_-]{1,64}$'),
  constraint payment_treatments_reference_valid
    check (reference ~ '^[A-Za-z0-9][A-Za-z0-9._-]{7,63}$')
);

create unique index payment_treatments_one_per_divergence
  on public.payment_treatments (tenant_id, divergence_id)
  where divergence_id is not null;

-- The other kinds may repeat: a payment can have several divergences, and a charge can be located
-- again. The history of a payment needs no index of its own: the primary key already leads to the
-- few treatments that an organization will ever have.
create unique index payment_treatments_once_per_payment
  on public.payment_treatments (tenant_id, payment_id, kind)
  where kind in ('REFUND', 'CHARGEBACK', 'NOT_CHARGED');

alter table public.payment_treatments enable row level security;
alter table public.payment_treatments force row level security;

-- The canonical policy every tenant-scoped table carries (ISO-02). The runtime role receives no
-- privilege on the table: the application neither writes a treatment nor shows one.
create policy payment_treatments_tenant_isolation on public.payment_treatments
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Append-only, for everyone and by the same rule as the other financial records.
create trigger payment_treatments_reject_update_delete
  before update or delete on public.payment_treatments
  for each row execute function public.payments_protect_records();

create trigger payment_treatments_reject_truncate
  before truncate on public.payment_treatments
  for each statement execute function public.payments_protect_records();

--changeset nexus:payments-checks-located-charge
--comment: The charge that an operator says is the one of a payment whose answer was lost, for the next check to ask about (PAY-06).

-- It is a claim, kept apart from payments.provider_reference on purpose. The reference of a payment
-- is never replaced once known, so a mistyped one would hide the right one forever. The application
-- asks the provider about the located charge and only stores it as the reference when the provider
-- answers that it was paid for this very payment. A wrong claim changes nothing, and the next one
-- takes its place; payment_treatments keeps them all.
--
-- The runtime role reads the claim and cannot write one: what the application believes about a
-- charge comes from the provider, and what a person says comes only through the procedure below.
set local lock_timeout = '5s';

alter table public.payment_checks
  add column located_charge text,
  add column located_at     timestamptz,
  add constraint payment_checks_located_charge_valid
    check (located_charge ~ '^[A-Za-z0-9_-]{1,64}$'),
  add constraint payment_checks_claim_consistent
    check ((located_charge is null) = (located_at is null));

grant select (located_charge, located_at) on public.payment_checks to nexus_app;

grant select (tenant_id, payment_id, next_check_at, located_charge)
  on public.payment_checks to nexus_payment_operations;
grant update (next_check_at, located_charge, located_at)
  on public.payment_checks to nexus_payment_operations;
create policy payment_checks_operations on public.payment_checks
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

--changeset nexus:payments-operations-read-usage
--comment: What the owner of the payment operations (nexus_payment_operations) may do with the usage counter: lock it, never change it.

-- nexus_payment_operations has no login. Its privileges are exercised only through the SECURITY
-- DEFINER functions at the end of this file, which bind the transaction to one organization
-- (app.tenant_id) before touching anything. Its policies carry the canonical expression of the
-- runtime role, so even a defect in a function only reaches the organization it bound, and each
-- grant names its columns.
--
-- One changeset for each table, here and below: creating a policy locks the table against
-- everybody, and two of them in one transaction could deadlock with a purchase of the version that
-- is running, which takes the same tables in an order of its own.
--
-- The counter is the mutex of the plan of an organization (ADR-006). PostgreSQL asks for an UPDATE
-- privilege to lock a row; the check of the policy is false, so no row is ever written.
set local lock_timeout = '5s';

grant select (tenant_id) on public.usage to nexus_payment_operations;
grant update (updated_at) on public.usage to nexus_payment_operations;
create policy usage_payment_operations_lock on public.usage
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (false);

--changeset nexus:payments-operations-suspend-periods
--comment: The owner of the payment operations may suspend a paid period, and nothing else about a subscription (ADR-012).

-- The check of the policy says what the role is for: a period that it writes is SUSPENDED. It can
-- neither bring one back nor touch its dates. Whether a suspended period may ever come back is a
-- decision that nobody made yet (ADR-012), and it will need a change here.
set local lock_timeout = '5s';

grant select (tenant_id, id, status, ends_at, payment_id)
  on public.subscriptions to nexus_payment_operations;
grant update (status) on public.subscriptions to nexus_payment_operations;
create policy subscriptions_payment_operations on public.subscriptions
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
              and status = 'SUSPENDED');

--changeset nexus:payments-operations-cancel-payments
--comment: The owner of the payment operations may close a payment without money, and never confirm one (GOV-39).

-- The most important line of this file is the check below: no operator, and no defect in what an
-- operator runs, can turn a payment into a confirmed one. PRO is only ever activated by the
-- application, with the money shown by the provider.
--
-- It reads neither who asked for the payment nor its keys: the treatment does not need them.
set local lock_timeout = '5s';

grant select (tenant_id, id, amount_cents, currency, method, status, provider, provider_reference,
              expires_at, confirmed_at, created_at)
  on public.payments to nexus_payment_operations;
grant update (status, pix_code) on public.payments to nexus_payment_operations;
create policy payments_operations on public.payments
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
              and status = 'CANCELED');

--changeset nexus:payments-operations-status-history
--comment: The owner of the payment operations reads the history of a payment, and writes it only through the trigger of payments.

-- The trigger writes with the rights of whoever changed the payment, so the role needs the INSERT;
-- payments_protect_records refuses one that does not come from the trigger.
set local lock_timeout = '5s';

grant select (tenant_id, payment_id, version, from_status, to_status, changed_at)
  on public.payment_status_changes to nexus_payment_operations;
grant insert (tenant_id, payment_id, version, from_status, to_status, changed_at)
  on public.payment_status_changes to nexus_payment_operations;
create policy payment_status_changes_operations on public.payment_status_changes
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

--changeset nexus:payments-operations-divergences
--comment: The owner of the payment operations reads the divergences that are to be treated, and never writes one.

-- The lookup role reads which ones exist, of any organization: not how much, nor which charge.
set local lock_timeout = '5s';

grant select (tenant_id, id, payment_id, provider_reference, amount_cents, currency, reason,
              detected_at)
  on public.payment_divergences to nexus_payment_operations;
create policy payment_divergences_operations_read on public.payment_divergences
  for select to nexus_payment_operations
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant select (tenant_id, id, payment_id, reason, detected_at)
  on public.payment_divergences to nexus_lookup;
create policy payment_divergences_lookup_read on public.payment_divergences
  for select to nexus_lookup
  using (true);

--changeset nexus:payments-operations-treatments
--comment: The owner of the payment operations writes and reads the treatments; the lookup role only learns which divergences have one.

grant select (tenant_id, id, payment_id, kind, divergence_id, outcome, provider_reference,
              operator_id, reference, treated_at)
  on public.payment_treatments to nexus_payment_operations;
grant insert (tenant_id, id, payment_id, kind, divergence_id, outcome, provider_reference,
              operator_id, reference, treated_at)
  on public.payment_treatments to nexus_payment_operations;
create policy payment_treatments_operations on public.payment_treatments
  for all to nexus_payment_operations
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant select (tenant_id, divergence_id) on public.payment_treatments to nexus_lookup;
create policy payment_treatments_lookup_read on public.payment_treatments
  for select to nexus_lookup
  using (true);

--changeset nexus:payments-operations-audit
--comment: The owner of the payment operations writes its audit events, and never reads the trail.
set local lock_timeout = '5s';

grant insert (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id,
              occurred_at, correlation_id)
  on public.audit_events to nexus_payment_operations;
create policy audit_events_payment_operations_insert on public.audit_events
  for insert to nexus_payment_operations
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

--changeset nexus:payments-operations-operators
--comment: The owner of the payment operations reads the registry of the platform operators, as the owner of the lifecycle functions does (GOV-35).

-- UPDATE exists only because PostgreSQL asks for it to lock a row FOR SHARE. The policy reaches
-- only the row of the session and its check is false, so no row can be changed through this role.
set local lock_timeout = '5s';

grant usage on schema public to nexus_payment_operations;

grant select (id, handle, status, db_login) on public.platform_operators
  to nexus_payment_operations;
grant update (status) on public.platform_operators to nexus_payment_operations;
create policy platform_operators_payment_operations_read on public.platform_operators
  for select to nexus_payment_operations
  using (true);
create policy platform_operators_payment_operations_lock on public.platform_operators
  for update to nexus_payment_operations
  using (db_login = session_user::text)
  with check (false);

--changeset nexus:payments-lookup-payments-to-treat splitStatements:true
--comment: lookup.payments_to_treat: which payments, of any organization, wait for a person (PAY-06, ADR-013). The only lookup that the runtime role cannot execute.

-- Contract: at most p_limit rows (and never more than 100), the longest wait first. A divergence
-- without a treatment is one row, with its reason; a payment without an outcome for longer than it
-- should is another, WITHOUT_OUTCOME, by the same measure as lookup.overdue_payments. A payment
-- may appear for both. Identifiers, reason and instant: not how much, which charge nor who.
--
-- Why it is a lookup: an operator works for the platform, and the question is which organizations
-- have something to be done. Reading it through nexus_lookup keeps a single role that sees more
-- than one organization at a time (ADR-013). Everything after it, the details and the treatment,
-- happens inside the organization of the payment.
--
-- It is granted to the owner of the operator functions, which answers only to an active operator:
-- the application has no use for it and cannot ask.
grant select (tenant_id, id) on public.payments to nexus_lookup;

create function lookup.payments_to_treat(p_limit integer)
  returns table (tenant_id uuid, payment_id uuid, divergence_id uuid, reason text,
                 since timestamptz)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select w.tenant_id, w.payment_id, w.divergence_id, w.reason, w.since
    from (
      select d.tenant_id, d.payment_id, d.id as divergence_id, d.reason, d.detected_at as since
        from public.payment_divergences d
       where not exists (select 1
                           from public.payment_treatments t
                          where t.tenant_id = d.tenant_id and t.divergence_id = d.id)
      union all
      select p.tenant_id, p.id, null, 'WITHOUT_OUTCOME', p.created_at
        from public.payments p
       where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
         and coalesce(p.expires_at, p.created_at) < statement_timestamp() - interval '15 minutes'
    ) w
   order by w.since, w.payment_id
   limit least(p_limit, 100)
$$;

revoke all on function lookup.payments_to_treat(integer) from public;
grant usage on schema lookup to nexus_payment_operations;
grant execute on function lookup.payments_to_treat(integer) to nexus_payment_operations;
grant create on schema lookup to nexus_lookup;
alter function lookup.payments_to_treat(integer) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-lookup-untreated-divergences splitStatements:true
--comment: lookup.untreated_divergences: how many divergences wait for a person (PAY-06, OBS-02).

-- Contract: one number for the whole platform, for the alert that calls a person. Each one is money
-- of a customer that the platform cannot use, and that most of the time has to go back.
--
-- It counts the divergences themselves, and not the times one was found, so it goes down when, and
-- only when, somebody records what was done.
-- STRICT changes nothing without arguments; the catalog rule asks it of every lookup function.
create function lookup.untreated_divergences()
  returns bigint
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select count(*)
    from public.payment_divergences d
   where not exists (select 1
                       from public.payment_treatments t
                      where t.tenant_id = d.tenant_id and t.divergence_id = d.id)
$$;

revoke all on function lookup.untreated_divergences() from public;
grant execute on function lookup.untreated_divergences() to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.untreated_divergences() owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-operations-functions splitStatements:false
--comment: The operator functions of the payments: what is waiting, one payment in detail, and the four acts that a person may record (PAY-06, GOV-39). Run as nexus_payment_operations, by members of nexus_payment_operator only.

-- What holds for all of them, as in the lifecycle functions of the organizations (GOV-35):
--   who acts is the login of the session (session_user), never an argument, and it must be the
--   login of an ACTIVE operator;
--   the transaction is bound to one organization before anything of it is read or written. Only
--   payments_to_treat() sees more than one, through the lookup, and it writes nothing;
--   the record, the change of the payment or of the plan and the audit events are one transaction,
--   at one instant read after the locks. Any failure leaves everything as it was;
--   the fixed search_path and the qualified names keep the objects of the caller out.
--
-- SQLSTATE of each refusal, the same meaning as in the lifecycle functions:
--   NXO01  the login of the session is not an active operator;
--   NXO02  the organization has no such payment, or divergence;
--   NXO03  it is already so, or the state of the payment does not allow it;
--   NXO04  an argument is missing or is not one of the accepted values.
--
-- None of them moves money, and none of them can confirm a payment or start a period.

-- The operator behind the session. The row is locked FOR SHARE until the end of the transaction, so
-- disabling an operator waits for what they are doing, and what starts after it is refused.
create function public.acting_payment_operator()
  returns uuid
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator uuid;
begin
  select o.id into v_operator
    from public.platform_operators o
   where o.db_login = session_user::text
     and o.status = 'ACTIVE'
     for share;
  if not found then
    raise exception 'the session''s login is not an active platform operator'
      using errcode = 'NXO01';
  end if;
  return v_operator;
end;
$$;

-- One audit event of an operator, in the organization of the transaction.
create function public.record_payment_operation(
    p_tenant uuid, p_operator uuid, p_action text, p_resource_type text, p_resource uuid,
    p_at timestamptz, p_reference text)
  returns void
  language sql
  set search_path = pg_catalog, pg_temp
as $$
  insert into public.audit_events
      (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id,
       occurred_at, correlation_id)
    values (p_tenant, pg_catalog.gen_random_uuid(), p_operator, 'PLATFORM_OPERATOR', p_action,
            p_resource_type, p_resource::text, p_at, p_reference)
$$;

-- Records that money which did not fit its payment was dealt with.
--
-- p_outcome: MONEY_RETURNED when the operator returned it at the provider; NOTHING_TO_RETURN when
-- the provider's panel shows that there is no money there to return.
--
-- A payment that is still open only because of this money is closed too, as CANCELED. It happens
-- when another amount than the price was paid: the money never confirmed the payment, and the
-- provider, which shows it as paid, will never end it. Until then the organization cannot buy. The
-- payment is left alone while another divergence of its own charge waits, and always when the money
-- was of a second charge, because its own charge still has its own result.
--
-- The payment is locked against the confirmation, which writes the divergences under the same lock.
create function public.treat_payment_divergence(
    p_tenant uuid, p_divergence uuid, p_outcome text, p_reference text)
  returns table (payment_id uuid, payment_status text, period_suspended boolean,
                 treated_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator uuid := public.acting_payment_operator();
  v_payment  uuid;
  v_charge   text;
  v_own      text;
  v_status   text;
  v_at       timestamptz;
begin
  if p_tenant is null or p_divergence is null or p_outcome is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;
  if p_outcome not in ('MONEY_RETURNED', 'NOTHING_TO_RETURN') then
    raise exception 'the outcome is neither MONEY_RETURNED nor NOTHING_TO_RETURN'
      using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  select d.payment_id, d.provider_reference into v_payment, v_charge
    from public.payment_divergences d
   where d.tenant_id = p_tenant and d.id = p_divergence;
  if not found then
    raise exception 'the organization has no such divergence' using errcode = 'NXO02';
  end if;

  select p.status, p.provider_reference into v_status, v_own
    from public.payments p
   where p.tenant_id = p_tenant and p.id = v_payment
     for no key update;

  if exists (select 1 from public.payment_treatments t
              where t.tenant_id = p_tenant and t.divergence_id = p_divergence) then
    raise exception 'the divergence was already treated' using errcode = 'NXO03';
  end if;

  v_at := pg_catalog.clock_timestamp();

  insert into public.payment_treatments
      (tenant_id, id, payment_id, kind, divergence_id, outcome, operator_id, reference, treated_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), v_payment, 'DIVERGENCE', p_divergence,
            p_outcome, v_operator, p_reference, v_at);
  perform public.record_payment_operation(p_tenant, v_operator, 'payment.divergence_treated',
                                          'payment', v_payment, v_at, p_reference);

  if v_status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
      and v_charge = v_own
      and not exists (select 1
                        from public.payment_divergences d
                       where d.tenant_id = p_tenant and d.payment_id = v_payment
                         and d.provider_reference = v_own
                         and not exists (select 1
                                           from public.payment_treatments t
                                          where t.tenant_id = p_tenant
                                            and t.divergence_id = d.id)) then
    v_status := 'CANCELED';
    update public.payments p
       set status = v_status, pix_code = null
     where p.tenant_id = p_tenant and p.id = v_payment;
    perform public.record_payment_operation(p_tenant, v_operator, 'payment.canceled',
                                            'payment', v_payment, v_at, p_reference);
  end if;

  return query select v_payment, v_status, false, v_at;
end;
$$;

-- Records that the money of a confirmed payment left: returned to the payer (REFUND) or taken back
-- through the payer's bank (CHARGEBACK). Each one once for a payment; a payment may have both.
--
-- The payment stays CONFIRMED, because it was. What ends is the plan that it bought: its period
-- becomes SUSPENDED at this instant, if it is still running, and the organization is on FREE from
-- the next request on (ADR-012). Projects and data stay, and a new purchase is possible at once.
--
-- The locks follow the global order (ADR-006): the usage counter, which every creation of a project
-- takes before looking at the plan, then the period, then the payment.
create function public.record_payment_reversal(
    p_tenant uuid, p_payment uuid, p_kind text, p_reference text)
  returns table (payment_id uuid, payment_status text, period_suspended boolean,
                 treated_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator  uuid := public.acting_payment_operator();
  v_period    uuid;
  v_status    text;
  v_suspended boolean;
  v_at        timestamptz;
begin
  if p_tenant is null or p_payment is null or p_kind is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;
  if p_kind not in ('REFUND', 'CHARGEBACK') then
    raise exception 'the kind is neither REFUND nor CHARGEBACK' using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  perform 1 from public.usage u where u.tenant_id = p_tenant for update;
  select s.id into v_period
    from public.subscriptions s
   where s.tenant_id = p_tenant and s.payment_id = p_payment
     for no key update;

  select p.status into v_status
    from public.payments p
   where p.tenant_id = p_tenant and p.id = p_payment
     for no key update;
  if not found then
    raise exception 'the organization has no such payment' using errcode = 'NXO02';
  end if;
  if v_status <> 'CONFIRMED' then
    raise exception 'the payment is %, and only the money of a confirmed one can be reversed',
      v_status using errcode = 'NXO03';
  end if;
  if exists (select 1 from public.payment_treatments t
              where t.tenant_id = p_tenant and t.payment_id = p_payment and t.kind = p_kind) then
    raise exception 'the payment already has a %', p_kind using errcode = 'NXO03';
  end if;

  v_at := pg_catalog.clock_timestamp();

  insert into public.payment_treatments
      (tenant_id, id, payment_id, kind, operator_id, reference, treated_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), p_payment, p_kind, v_operator, p_reference,
            v_at);
  perform public.record_payment_operation(
    p_tenant, v_operator,
    case when p_kind = 'REFUND' then 'payment.refund_recorded'
         else 'payment.chargeback_recorded' end,
    'payment', p_payment, v_at, p_reference);

  update public.subscriptions s
     set status = 'SUSPENDED'
   where s.tenant_id = p_tenant and s.id = v_period
     and s.status = 'ACTIVE' and s.ends_at > v_at;
  v_suspended := found;
  if v_suspended then
    perform public.record_payment_operation(p_tenant, v_operator, 'subscription.suspended',
                                            'subscription', v_period, v_at, p_reference);
  end if;

  return query select p_payment, v_status, v_suspended, v_at;
end;
$$;

-- Has the application ask the provider right away about a charge that a person found there. It
-- changes nothing about the payment: only what the provider answers counts. Money found confirms the
-- payment, or is a divergence when the payment was already closed.
--
-- For a payment whose answer was lost, p_charge says which charge is its own, and a second call
-- replaces a mistyped one. A payment that knows its charge accepts that one only: it is how money
-- that the provider showed after our last look, or for a refused card, comes to be recorded. A
-- confirmed payment has nothing left to be found out.
create function public.locate_payment_charge(
    p_tenant uuid, p_payment uuid, p_charge text, p_reference text)
  returns table (payment_id uuid, payment_status text, period_suspended boolean,
                 treated_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator uuid := public.acting_payment_operator();
  v_status   text;
  v_own      text;
  v_at       timestamptz;
begin
  if p_tenant is null or p_payment is null or p_charge is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;
  if p_charge !~ '^[A-Za-z0-9_-]{1,64}$' then
    raise exception 'this is not the reference of a charge' using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  select p.status, p.provider_reference into v_status, v_own
    from public.payments p
   where p.tenant_id = p_tenant and p.id = p_payment
     for no key update;
  if not found then
    raise exception 'the organization has no such payment' using errcode = 'NXO02';
  end if;
  if v_status = 'CONFIRMED' then
    raise exception 'the payment is %', v_status using errcode = 'NXO03';
  end if;
  if v_own <> p_charge then
    raise exception 'the payment has another charge' using errcode = 'NXO03';
  end if;

  v_at := pg_catalog.clock_timestamp();

  insert into public.payment_treatments
      (tenant_id, id, payment_id, kind, provider_reference, operator_id, reference, treated_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), p_payment, 'CHARGE_LOCATED', p_charge,
            v_operator, p_reference, v_at);
  update public.payment_checks c
     set located_charge = p_charge, located_at = v_at, next_check_at = v_at
   where c.tenant_id = p_tenant and c.payment_id = p_payment;
  perform public.record_payment_operation(p_tenant, v_operator, 'payment.charge_located',
                                          'payment', p_payment, v_at, p_reference);

  return query select p_payment, v_status, false, v_at;
end;
$$;

-- Closes, as CANCELED, a card payment whose answer was lost and for which the provider's panel
-- shows that no money was taken: the charge is not there, or was refused. The organization is then
-- free to buy again.
--
-- Only a card without a known charge: with one, the provider is asked and answers; a Pix without
-- one ends by itself at its deadline, because nobody ever received its code. And only fifteen
-- minutes after it was created, when it is also counted as overdue: before that the answer may
-- still be on its way, and the organization would be free to be charged twice.
--
-- If the operator was wrong, the money is not lost: locate_payment_charge still accepts the
-- payment, and what the provider then shows is recorded as a late payment.
create function public.close_uncharged_payment(p_tenant uuid, p_payment uuid, p_reference text)
  returns table (payment_id uuid, payment_status text, period_suspended boolean,
                 treated_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator uuid := public.acting_payment_operator();
  v_payment  record;
  v_at       timestamptz;
begin
  if p_tenant is null or p_payment is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  select p.status, p.method, p.provider_reference, p.created_at into v_payment
    from public.payments p
   where p.tenant_id = p_tenant and p.id = p_payment
     for no key update;
  if not found then
    raise exception 'the organization has no such payment' using errcode = 'NXO02';
  end if;

  v_at := pg_catalog.clock_timestamp();

  if v_payment.status not in ('CREATED', 'PROCESSING') then
    raise exception 'the payment is %', v_payment.status using errcode = 'NXO03';
  end if;
  if v_payment.method = 'PIX' then
    raise exception 'a Pix ends by itself at its deadline' using errcode = 'NXO03';
  end if;
  if v_payment.provider_reference is not null then
    raise exception 'the charge of the payment is known, and the provider says how it ends'
      using errcode = 'NXO03';
  end if;
  if v_payment.created_at > v_at - interval '15 minutes' then
    raise exception 'the payment is recent, and its answer may still arrive'
      using errcode = 'NXO03';
  end if;

  insert into public.payment_treatments
      (tenant_id, id, payment_id, kind, operator_id, reference, treated_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), p_payment, 'NOT_CHARGED', v_operator,
            p_reference, v_at);
  update public.payments p
     set status = 'CANCELED'
   where p.tenant_id = p_tenant and p.id = p_payment;
  perform public.record_payment_operation(p_tenant, v_operator, 'payment.canceled',
                                          'payment', p_payment, v_at, p_reference);

  return query select p_payment, 'CANCELED'::text, false, v_at;
end;
$$;

-- What waits for a person, of any organization, the longest wait first (lookup.payments_to_treat).
create function public.payments_to_treat()
  returns table (organization_id uuid, payment_id uuid, divergence_id uuid, reason text,
                 since timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  perform public.acting_payment_operator();
  return query
    select w.tenant_id, w.payment_id, w.divergence_id, w.reason, w.since
      from lookup.payments_to_treat(100) w;
end;
$$;

-- One payment as it is now, with what is needed to find it in the provider's panel. No row when the
-- organization has no such payment.
create function public.payment_to_treat(p_tenant uuid, p_payment uuid)
  returns table (method text, status text, amount_cents bigint, currency text, provider text,
                 provider_reference text, located_charge text, created_at timestamptz,
                 expires_at timestamptz, confirmed_at timestamptz, next_check_at timestamptz,
                 period_status text, period_ends_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  perform public.acting_payment_operator();
  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);
  return query
    select p.method, p.status, p.amount_cents, p.currency, p.provider, p.provider_reference,
           c.located_charge, p.created_at, p.expires_at, p.confirmed_at, c.next_check_at,
           s.status, s.ends_at
      from public.payments p
      left join public.payment_checks c on c.tenant_id = p.tenant_id and c.payment_id = p.id
      left join public.subscriptions s on s.tenant_id = p.tenant_id and s.payment_id = p.id
     where p.tenant_id = p_tenant and p.id = p_payment;
end;
$$;

-- Everything recorded about one payment, oldest first: its statuses, the money that did not fit and
-- what each operator did.
create function public.payment_treatment_history(p_tenant uuid, p_payment uuid)
  returns table (happened_at timestamptz, event text, detail text, provider_reference text,
                 amount_cents bigint, currency text, divergence_id uuid, operator_handle text,
                 reference text)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  perform public.acting_payment_operator();
  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);
  return query
    select h.changed_at, 'STATUS'::text, h.to_status, null::text, null::bigint, null::text,
           null::uuid, null::text, null::text
      from public.payment_status_changes h
     where h.tenant_id = p_tenant and h.payment_id = p_payment
    union all
    select d.detected_at, 'DIVERGENCE_DETECTED', d.reason, d.provider_reference, d.amount_cents,
           d.currency, d.id, null, null
      from public.payment_divergences d
     where d.tenant_id = p_tenant and d.payment_id = p_payment
    union all
    select t.treated_at, t.kind, t.outcome, t.provider_reference, null, null, t.divergence_id,
           o.handle, t.reference
      from public.payment_treatments t
      join public.platform_operators o on o.id = t.operator_id
     where t.tenant_id = p_tenant and t.payment_id = p_payment
     order by 1, 2;
end;
$$;

-- EXECUTE for the group of the payment operators only. The two helpers are for the functions
-- themselves: nobody else executes them, so nobody writes an event of an operator by hand.
revoke all on function public.acting_payment_operator() from public;
revoke all on function
  public.record_payment_operation(uuid, uuid, text, text, uuid, timestamptz, text) from public;
revoke all on function public.treat_payment_divergence(uuid, uuid, text, text) from public;
revoke all on function public.record_payment_reversal(uuid, uuid, text, text) from public;
revoke all on function public.locate_payment_charge(uuid, uuid, text, text) from public;
revoke all on function public.close_uncharged_payment(uuid, uuid, text) from public;
revoke all on function public.payments_to_treat() from public;
revoke all on function public.payment_to_treat(uuid, uuid) from public;
revoke all on function public.payment_treatment_history(uuid, uuid) from public;

grant usage on schema public to nexus_payment_operator;
grant execute on function public.treat_payment_divergence(uuid, uuid, text, text)
  to nexus_payment_operator;
grant execute on function public.record_payment_reversal(uuid, uuid, text, text)
  to nexus_payment_operator;
grant execute on function public.locate_payment_charge(uuid, uuid, text, text)
  to nexus_payment_operator;
grant execute on function public.close_uncharged_payment(uuid, uuid, text)
  to nexus_payment_operator;
grant execute on function public.payments_to_treat() to nexus_payment_operator;
grant execute on function public.payment_to_treat(uuid, uuid) to nexus_payment_operator;
grant execute on function public.payment_treatment_history(uuid, uuid) to nexus_payment_operator;

-- The functions run as nexus_payment_operations. The new owner needs CREATE on the schema only for
-- the transfer (ADR-013, alternative A2); it is taken back in the same transaction.
grant create on schema public to nexus_payment_operations;
alter function public.acting_payment_operator() owner to nexus_payment_operations;
alter function public.record_payment_operation(uuid, uuid, text, text, uuid, timestamptz, text)
  owner to nexus_payment_operations;
alter function public.treat_payment_divergence(uuid, uuid, text, text)
  owner to nexus_payment_operations;
alter function public.record_payment_reversal(uuid, uuid, text, text)
  owner to nexus_payment_operations;
alter function public.locate_payment_charge(uuid, uuid, text, text)
  owner to nexus_payment_operations;
alter function public.close_uncharged_payment(uuid, uuid, text) owner to nexus_payment_operations;
alter function public.payments_to_treat() owner to nexus_payment_operations;
alter function public.payment_to_treat(uuid, uuid) owner to nexus_payment_operations;
alter function public.payment_treatment_history(uuid, uuid) owner to nexus_payment_operations;
revoke create on schema public from nexus_payment_operations;
