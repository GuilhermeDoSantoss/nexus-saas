--liquibase formatted sql

--changeset nexus:payments-checks-table
--comment: When each payment is to be asked about at its provider (PAY-06, GOV-40), isolated by organization with Row-Level Security.

-- What a row is: the appointment of one payment with the reconciliation. next_check_at says when
-- the provider is to be asked again, and null says that there is nothing left to find out. The rule
-- that chooses the instant is the domain's (PaymentCheck).
--
-- What the row protects: whoever takes a check moves next_check_at forward in the same short
-- transaction, before the provider is called. So two instances of the application never take the
-- same check, and one that stops halfway only delays the next: nothing has to be released.
--
-- Why not columns of payments: every update of a payment moves its version and its change time, and
-- those say when something happened to the payment. Being asked about changes nothing in it.
--
-- The foreign key locks payments against writes while it is created. It waits five seconds at most:
-- then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

create table public.payment_checks (
  tenant_id     uuid        not null,
  payment_id    uuid        not null,
  -- The last time a check was taken; null until the first.
  checked_at    timestamptz,
  -- The first check: by then the request that created the payment has long ended.
  next_check_at timestamptz default clock_timestamp() + interval '1 minute',
  constraint payment_checks_pkey primary key (tenant_id, payment_id),
  constraint payment_checks_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id)
);

-- Serves the question "what is due now?", which is asked across organizations by the lookup below.
create index payment_checks_due
  on public.payment_checks (next_check_at)
  where next_check_at is not null;

alter table public.payment_checks enable row level security;
alter table public.payment_checks force row level security;

create policy payment_checks_tenant_isolation on public.payment_checks
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- INSERT names neither instant: the first check is always the default above. Nothing is deleted, or
-- the payment would never be looked at again.
grant select (tenant_id, payment_id, checked_at, next_check_at)
  on public.payment_checks to nexus_app;
grant insert (tenant_id, payment_id) on public.payment_checks to nexus_app;
grant update (checked_at, next_check_at) on public.payment_checks to nexus_app;

--changeset nexus:payments-schedule-first-check splitStatements:false
--comment: Every payment is born with its first check, and the ones that already exist receive theirs (PAY-06).

-- By a trigger, in the statement that creates the payment, like its history: no path of the
-- application can create a charge that nobody will ever ask about.
--
-- Both parts are one changeset on purpose. The application of the previous release may be selling
-- while this runs, and the first statement below keeps payments to this transaction until it ends:
-- no payment can be created after the copy and before the trigger. That statement comes first
-- because it takes the strongest lock of them all. Reaching it later, already holding a weaker one,
-- could deadlock with a sale in progress.
set local lock_timeout = '5s';

-- FORCE applies to the owner too, and no policy lets it read payments or write checks, so it is
-- lifted for the copy and restored right after. The DDL is transactional: no other session ever
-- sees the tables unforced.
alter table public.payments no force row level security;
alter table public.payment_checks no force row level security;

create function public.payments_schedule_first_check()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  insert into public.payment_checks (tenant_id, payment_id) values (new.tenant_id, new.id);
  return null;
end
$$;

revoke all on function public.payments_schedule_first_check() from public;

create trigger payments_schedule_first_check
  after insert on public.payments
  for each row execute function public.payments_schedule_first_check();

-- Due at once, whatever their status: the domain decides what each one still needs. A confirmed
-- payment has nothing left to find out.
insert into public.payment_checks (tenant_id, payment_id, next_check_at)
select p.tenant_id, p.id, case when p.status <> 'CONFIRMED' then clock_timestamp() end
  from public.payments p;

alter table public.payment_checks force row level security;
alter table public.payments force row level security;

--changeset nexus:payments-checks-lookup-reads
--comment: What the two lookups of the reconciliation read, for the lookup role only (ADR-013). Declared in ApprovedLookupAccess.APPLICATION.

-- Of payments, only what tells whether one has been without an outcome for too long: not whose it
-- is, how much it is, nor its charge at the provider.
set local lock_timeout = '5s';

grant select (tenant_id, payment_id, next_check_at) on public.payment_checks to nexus_lookup;
create policy payment_checks_lookup_read on public.payment_checks
  for select to nexus_lookup
  using (true);

grant select (status, created_at, expires_at) on public.payments to nexus_lookup;
create policy payments_lookup_read on public.payments
  for select to nexus_lookup
  using (true);

--changeset nexus:payments-lookup-payments-to-check splitStatements:true
--comment: lookup.payments_to_check: which payments, of any organization, are due to be asked about at the provider (PAY-06, ADR-013).

-- Contract: the identifiers of at most p_limit payments (and never more than 100) whose check is
-- due, the longest wait first. Nothing else about them: no status, amount, person or charge.
--
-- Unlike the other lookups, this one does not answer about something the caller already knows: the
-- routine that asks has no organization, and what it needs is precisely which ones have work. What
-- it reveals is two random identifiers for each row. Reading or changing the payment still takes a
-- transaction of its organization, under Row-Level Security.
--
-- It takes nothing: two instances may be told the same row, and only one of them takes the check.
-- statement_timestamp(), not clock_timestamp(): it is stable, so the index can be used.
create function lookup.payments_to_check(p_limit integer)
  returns table (tenant_id uuid, payment_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select c.tenant_id, c.payment_id
    from public.payment_checks c
   where c.next_check_at <= statement_timestamp()
   order by c.next_check_at
   limit least(p_limit, 100)
$$;

revoke all on function lookup.payments_to_check(integer) from public;
grant execute on function lookup.payments_to_check(integer) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.payments_to_check(integer) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-lookup-overdue-payments splitStatements:true
--comment: lookup.overdue_payments: how many payments have been without an outcome for longer than they should (PAY-06, OBS-02).

-- Contract: one number for the whole platform, for the alert that calls a person. A payment without
-- an outcome keeps its organization from buying, and no timer frees one whose card may have been
-- charged (ADR-007, section 3).
--
-- Fifteen minutes: after the deadline for a Pix, which until then waits for its payer, and after
-- the creation for a card. It counts the payments themselves, and not what the reconciliation did, so
-- it also tells when the reconciliation is not running. The condition on the status is the one of
-- the index payments_one_open_per_organization, which holds the few payments still open: the
-- question costs the same however many payments were ever made.
-- STRICT changes nothing without arguments; the catalog rule asks it of every lookup function.
create function lookup.overdue_payments()
  returns bigint
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select count(*)
    from public.payments p
   where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
     and coalesce(p.expires_at, p.created_at) < statement_timestamp() - interval '15 minutes'
$$;

revoke all on function lookup.overdue_payments() from public;
grant execute on function lookup.overdue_payments() to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.overdue_payments() owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
