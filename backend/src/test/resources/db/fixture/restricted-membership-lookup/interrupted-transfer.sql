--liquibase formatted sql

-- Exemplo de teste: um changeset que falha depois de conceder o CREATE temporário e antes de
-- retirá-lo. O Liquibase roda um changeset SQL formatado numa transação só, então a falha não pode
-- deixar rastro: nem função, nem CREATE para nexus_lookup, nem linha no histórico do changelog.

--changeset nexus-fixture:interrupted-lookup-transfer splitStatements:true
create function fixture_lookup.interrupted_lookup(p_value text)
  returns table (value text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$ select p_value $$;
revoke all on function fixture_lookup.interrupted_lookup(text) from public;
grant execute on function fixture_lookup.interrupted_lookup(text) to nexus_app;
grant create on schema fixture_lookup to nexus_lookup;
alter function fixture_lookup.interrupted_lookup(text) owner to nexus_lookup;
-- Faz as vezes de qualquer comando que falhe entre a passagem e o revoke.
select 1 / 0;
revoke create on schema fixture_lookup from nexus_lookup;
