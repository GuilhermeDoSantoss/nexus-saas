--liquibase formatted sql

--changeset nexus:entitlements-paid-period-of-a-payment
--comment: A PRO period belongs to the payment that bought it (PAY-04): one period for each payment at most, never one without a payment, always with an end. Checked by TenantIsolationCatalog and PaidPeriodPersistenceIntegrationTest.

-- What changes: subscriptions gains the payment that activated the period. It is what makes "one
-- payment, one period" a rule of the database and not only of the code: whatever happens to the
-- locks of the application, the second period of the same payment is refused here.
--
-- The payment must be of the same organization (composite foreign key), so a period can never be
-- explained by somebody else's money. That it is CONFIRMED is not checked here, because a foreign
-- key cannot say it: the application confirms the payment and creates the period in one transaction,
-- and the recovery verifier looks for a period whose payment is not confirmed.
--
-- Why the paid period needs an end: a PRO period without one would be PRO forever, for one payment.
--
-- An existing PRO period without a payment makes this migration fail, with nothing changed. No
-- version of the application ever created one.
--
-- The order of the locks is part of the change. The foreign key also locks payments, and a purchase
-- of the version that is running writes its payment first and reads the subscriptions after it.
-- Taking subscriptions first would be a deadlock, and the customer could be the one to lose it. So
-- payments is locked first, as the purchase does.
--
-- Every project creation reads subscriptions, so each lock is waited for five seconds at most: then
-- the migration fails, with nothing changed, and can be run again. The rows are read once under the
-- lock, and there is one for each organization today.
set local lock_timeout = '5s';

lock table public.payments in share row exclusive mode;

alter table public.subscriptions
  add column payment_id uuid,
  add constraint subscriptions_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  add constraint subscriptions_paid_plan_has_payment
    check ((plan_code <> 'FREE') = (payment_id is not null)),
  add constraint subscriptions_paid_period_has_end
    check (plan_code = 'FREE' or ends_at is not null);

create unique index subscriptions_one_period_per_payment
  on public.subscriptions (tenant_id, payment_id)
  where payment_id is not null;

-- The runtime role may now start a bounded period for a payment. starts_at is written, and not the
-- default, because the period begins at the instant recorded as the confirmation of the payment.
-- status keeps its default: nothing in the application suspends a period (GOV-15). The payment is
-- written and never read back, so there is no SELECT on it.
grant insert (starts_at, ends_at, payment_id) on public.subscriptions to nexus_app;
