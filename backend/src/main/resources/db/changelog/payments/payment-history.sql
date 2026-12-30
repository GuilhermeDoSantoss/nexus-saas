--liquibase formatted sql

--changeset nexus:payments-history-index
--comment: The order of the payment history of an organization (PAY-10): newest first, ties by identifier.

-- Finished payments accumulate without bound, and every refused card is one more. The keyset
-- predicate (created_at, id) < (:createdAt, :id) and the order by match the columns of the index,
-- so a page reads the rows that it shows and one more, whatever the length of the history.
--
-- Creating the index holds the writes of the table until it ends. The wait for that lock is
-- bounded: then the migration fails with nothing changed and can be run again.
set local lock_timeout = '5s';

create index payments_history on public.payments (tenant_id, created_at desc, id desc);

--changeset nexus:payments-history-reads-divergences
--comment: The runtime role reads what the OWNER is shown of a divergence, and not its charge at the provider (PAY-10).

-- Until here the application only wrote divergences. Without them the history would say that a Pix
-- paid after its deadline expired, and nothing else, to the person who paid it.
--
-- provider_reference stays out: nobody outside the platform needs it. The policy of the table was
-- already the canonical one, for every command of the role, so only the privilege was missing.
grant select (tenant_id, id, payment_id, amount_cents, currency, reason, detected_at)
  on public.payment_divergences to nexus_app;

--changeset nexus:payments-history-reads-treatments
--comment: The runtime role reads what was done about a payment, and neither by whom nor under which request (PAY-10).

-- Until here the application had no privilege on this table. A divergence shown without its
-- treatment would say forever that the money is still to be solved, and a payment that was refunded
-- or charged back stays CONFIRMED: only this table tells it.
--
-- operator_id, reference and provider_reference stay out: they are of the platform's operation. The
-- role still writes nothing here, which is what keeps a treatment the act of a person (GOV-39).
grant select (tenant_id, payment_id, kind, divergence_id, outcome, treated_at)
  on public.payment_treatments to nexus_app;
