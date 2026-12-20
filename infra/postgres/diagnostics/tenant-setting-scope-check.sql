-- Shows, on a live session of the runtime role, the scope of the tenant setting.
-- Procedure: docs/operations/runbooks/tenant-context-leak-investigation.md
--
-- Run as nexus_app. It reads and writes no table: it only sets a session parameter inside a
-- transaction with a fixed, meaningless identifier and reads the parameter back.
--
-- Healthy result: the first and the last answers are true. The last one is the expression every
-- Row-Level Security policy uses; true means a statement issued after the transaction would be
-- shown no row of any tenant.
\pset pager off

\echo ==== 1. A new session has no tenant (expected: t)
select current_setting('app.tenant_id', true) is null as no_tenant_on_a_new_session;

\echo ==== 2. The value lives exactly as long as the transaction
begin;
select set_config('app.tenant_id', '00000000-0000-4000-8000-000000000000', true) as bound;
select current_setting('app.tenant_id', true) as inside_the_transaction;
commit;

\echo ==== 3. After the transaction the policies see no tenant (expected: t)
-- The raw value is an empty string, not NULL, once a transaction has set the parameter; that is
-- why every policy wraps it in NULLIF.
select nullif(current_setting('app.tenant_id', true), '')::uuid is null as policy_sees_no_tenant;
