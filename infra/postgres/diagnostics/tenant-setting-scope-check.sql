-- Mostra, numa sessão em uso da role de runtime, o alcance da configuração da organização.
-- Procedimento: docs/operations/runbooks/tenant-context-leak-investigation.md
--
-- Rode como nexus_app. Não lê nem grava tabela nenhuma: só define um parâmetro da sessão dentro de
-- uma transação, com um identificador fixo e sem significado, e lê o parâmetro de volta.
--
-- Resultado saudável: a primeira e a última respostas são true. A última é a expressão que toda
-- política de Row-Level Security usa; true quer dizer que um comando feito depois da transação não
-- veria linha de organização nenhuma.
\pset pager off

\echo ==== 1. A new session has no tenant (expected: t)
select current_setting('app.tenant_id', true) is null as no_tenant_on_a_new_session;

\echo ==== 2. The value lives exactly as long as the transaction
begin;
select set_config('app.tenant_id', '00000000-0000-4000-8000-000000000000', true) as bound;
select current_setting('app.tenant_id', true) as inside_the_transaction;
commit;

\echo ==== 3. After the transaction the policies see no tenant (expected: t)
-- O valor cru é um texto vazio, não NULL, depois que uma transação definiu o parâmetro; é por isso
-- que toda política o envolve em NULLIF.
select nullif(current_setting('app.tenant_id', true), '')::uuid is null as policy_sees_no_tenant;
