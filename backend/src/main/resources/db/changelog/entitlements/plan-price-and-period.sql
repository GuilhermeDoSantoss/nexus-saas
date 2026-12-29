--liquibase formatted sql

--changeset nexus:entitlements-plan-price-and-period
--comment: Price, currency and period of the paid plan (PAY-01, GOV-38) in the global plan catalog. The runtime role reads the new columns under the named exception of ADR-014 and still writes nothing. Checked by GlobalTableCatalog and PlanCatalogIntegrationTest.

-- What the columns are: the terms of one payment. PRO costs 4990 cents of Brazilian real for 30
-- days, in a single payment with no renewal (GOV-38: approved for development and homologation; no
-- real charge is authorized). The amount is an integer number of cents, never a fraction.
--
-- Why a plan without payment has no price, instead of a price of zero: a zero could be charged by
-- mistake, and nothing cannot. The constraint below ties the three columns to requires_payment, so
-- the catalog can hold neither a paid plan without a price nor a free plan with one.
--
-- Safe with the previous version of the application running: it selects the columns it knows by
-- name, and none of them changes. The DDL needs the table for itself for an instant, and every query
-- that reads the catalog, the project quota included, would queue behind it while it waits. So it
-- waits five seconds at most: then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

alter table public.plans
  add column price_cents bigint,
  add column currency    text,
  add column period_days integer;

-- FORCE applies to the owner too and no policy lets anyone write this table, so it is lifted for
-- this statement and restored right after. The DDL is transactional: no other session ever sees the
-- table unforced.
alter table public.plans no force row level security;

update public.plans
   set price_cents = 4990,
       currency    = 'BRL',
       period_days = 30
 where code = 'PRO';

alter table public.plans force row level security;

-- Written with "is null" and "is not null" on purpose: a check whose result is null passes, so a
-- comparison alone would accept a paid plan whose price is missing.
alter table public.plans
  add constraint plans_price_positive check (price_cents > 0),
  add constraint plans_currency_valid check (currency = 'BRL'),
  add constraint plans_period_positive check (period_days > 0),
  add constraint plans_paid_terms_complete check (
    (requires_payment
      and price_cents is not null and currency is not null and period_days is not null)
    or
    (not requires_payment
      and price_cents is null and currency is null and period_days is null)
  );

grant select (price_cents, currency, period_days) on public.plans to nexus_app;
