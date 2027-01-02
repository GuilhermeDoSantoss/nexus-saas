--liquibase formatted sql

-- Exemplo de teste: a consulta de memberships criada exatamente como a ADR-013 (alternativa A2)
-- prescreve para a aplicação, um changeset, uma transação. Só os nomes dos schemas diferem dos da
-- aplicação (fixture_lookup no lugar de lookup, fixture_membership_lookup no lugar de public).

--changeset nexus-fixture:membership-lookup-function splitStatements:true
-- Contrato: as organizações em que uma identidade autenticada tem uma membership ACTIVE, com o
-- papel que tem em cada uma e a situação da organização. Nada mais sai da função: nem slug, nem
-- nome, nem outro membro, nem membership REVOKED (state-machines.md, seção 5: REVOKED encerra o
-- acesso). Uma organização SUSPENDED é devolvida com a situação dela, porque a decisão entre "403
-- suspensa" e "404 não é membro" é de quem chama (GOV-15).
--
-- Por que cada cláusula:
--   security definer             roda como nexus_lookup, a única role que lê entre organizações
--   set search_path = pg_catalog, pg_temp
--                                pg_temp por último, para nenhuma relação temporária se passar por
--                                uma tabela
--   language sql stable          sem SQL dinâmico; um comando de escrita no corpo é recusado (não
--                                garante só leitura: isso vem dos privilégios de nexus_lookup)
--   strict                       issuer ou subject NULL não devolve linha, em vez de corresponder
--   nomes com o schema           o corpo nunca depende do search_path de quem chama
--   igualdade em (issuer, subject)
--                                sem padrão de busca, portanto sem enumeração de identidades
create function fixture_lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, t.status
    from fixture_membership_lookup.identities i
    join fixture_membership_lookup.memberships m on m.identity_id = i.id
    join fixture_membership_lookup.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
     and m.status = 'ACTIVE'
   order by m.tenant_id
$$;

-- As funções criadas pela role de migrations já nascem sem EXECUTE para PUBLIC (privilégios padrão
-- da base do schema); o revoke mantém o changeset correto por si só.
revoke all on function fixture_lookup.memberships_of_principal(text, text) from public;

-- Concedido enquanto a role de migrations ainda é a dona da função: depois da passagem ela não
-- consegue mais mudar os privilégios da função.
grant execute on function fixture_lookup.memberships_of_principal(text, text) to nexus_app;

-- A nova dona precisa de CREATE no schema para o ALTER ... OWNER TO dar certo. Ele só existe dentro
-- desta transação: nenhuma outra sessão o vê, e uma falha em qualquer ponto desta migration o
-- desfaz junto com todo o resto.
grant create on schema fixture_lookup to nexus_lookup;
alter function fixture_lookup.memberships_of_principal(text, text) owner to nexus_lookup;
revoke create on schema fixture_lookup from nexus_lookup;
