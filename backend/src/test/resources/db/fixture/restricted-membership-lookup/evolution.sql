--liquibase formatted sql

-- Exemplo de teste: como muda uma função de consulta já publicada, numa função só dele, para a
-- consulta de memberships que todos os outros testes exercitam nunca ser substituída. CREATE OR
-- REPLACE é recusado à role de migrations quando ela não é mais a dona da função, e isso é
-- intencional: uma consulta publicada só muda passando de novo por todos os passos da receita. A
-- dona do schema pode apagar uma função que não é dela, então a mudança é DROP + CREATE + revoke +
-- grant + passagem, numa transação só.

--changeset nexus-fixture:evolution-probe-published splitStatements:true
create function fixture_lookup_evolution.version_probe(p_value text)
  returns table (version text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$ select 'published'::text where p_value is not null $$;
revoke all on function fixture_lookup_evolution.version_probe(text) from public;
grant execute on function fixture_lookup_evolution.version_probe(text) to nexus_app;
grant create on schema fixture_lookup_evolution to nexus_lookup;
alter function fixture_lookup_evolution.version_probe(text) owner to nexus_lookup;
revoke create on schema fixture_lookup_evolution from nexus_lookup;
