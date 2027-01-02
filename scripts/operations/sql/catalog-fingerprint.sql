-- Impressão digital do catálogo do banco da aplicação Nexus (VAL-03).
--
-- Uma linha por fato do catálogo que importa para a segurança, em ordem estável, para que a
-- impressão de um banco restaurado possa ser comparada linha a linha com a que foi tirada da origem
-- quando o backup foi feito. Qualquer diferença em propriedade, privilégios, Row-Level Security,
-- políticas, funções de consulta (SECURITY DEFINER, search_path fixado, dono, concessões de
-- EXECUTE), triggers e se estão ligados (a trilha de auditoria, que só aceita acréscimo, depende de
-- um), colunas, constraints ou índices aparece como uma linha alterada. Uma impressão idêntica é o
-- que "o modelo de segurança sobreviveu à restauração" quer dizer na operação.
--
-- Os privilégios são comparados pelo efeito: uma ACL nula significa os privilégios padrão do objeto
-- (acldefault), então uma ACL explícita que concede exatamente o padrão é igual a ela, como é no
-- comportamento.
--
-- Alcance: as roles da aplicação (nexus_*), os três schemas da aplicação (public, lookup e
-- identity_profile, que tem a função SECURITY DEFINER que registra os nomes de exibição) e tudo o
-- que há neles. Precisa rodar com uma role que leia todas as linhas do catálogo (a administradora
-- do cluster, no procedimento de recuperação). Só lê.
with app_schemas as (
  select oid, nspname from pg_namespace where nspname in ('public', 'lookup', 'identity_profile')
),
lines as (
  -- Roles: os atributos que decidem se uma role consegue contornar o isolamento.
  select 'role|' || rolname || '|super=' || rolsuper || '|login=' || rolcanlogin
         || '|bypassrls=' || rolbypassrls || '|createrole=' || rolcreaterole
         || '|createdb=' || rolcreatedb || '|inherit=' || rolinherit as line
    from pg_roles where rolname like 'nexus\_%'
  union all
  -- Participações entre roles, com as suas opções (ADR-013: SET sem INHERIT, nunca ADMIN): toda
  -- participação que envolve uma role da aplicação, para que a concessão de uma a qualquer outro
  -- login seja vista. Uma exceção: os logins individuais de operadores da plataforma (GOV-35,
  -- PAY-06), membros de nexus_platform_operator ou de nexus_payment_operator, pertencem ao cluster
  -- e não ao dump. Depois de uma restauração eles são cadastrados de novo (runbooks de suspensão de
  -- organização e de tratamento de pagamento), e por isso só eles ficam de fora.
  select 'membership|' || pg_get_userbyid(m.roleid) || '>' || pg_get_userbyid(m.member)
         || '|admin=' || m.admin_option || '|inherit=' || m.inherit_option
         || '|set=' || m.set_option
    from pg_auth_members m
   where (pg_get_userbyid(m.roleid) like 'nexus\_%' or pg_get_userbyid(m.member) like 'nexus\_%')
     and not (pg_get_userbyid(m.roleid) in ('nexus_platform_operator', 'nexus_payment_operator')
              and pg_get_userbyid(m.member) not like 'nexus\_%')
  union all
  select 'schema|' || n.nspname || '|owner=' || pg_get_userbyid(n.nspowner)
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(n.nspacl, acldefault('n', n.nspowner))) a), '')
    from pg_namespace n join app_schemas s on s.oid = n.oid
  union all
  select 'relation|' || s.nspname || '.' || c.relname || '|kind=' || c.relkind::text
         || '|owner=' || pg_get_userbyid(c.relowner)
         || '|rls=' || c.relrowsecurity || '|force=' || c.relforcerowsecurity
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(c.relacl, acldefault(
                                     case when c.relkind = 'S' then 's'::"char" else 'r'::"char" end,
                                     c.relowner))) a), '')
         || '|options=' || coalesce(array_to_string(c.reloptions, ','), '')
    from pg_class c join app_schemas s on s.oid = c.relnamespace
   where c.relkind in ('r', 'p', 'v', 'm', 'f', 'S')
  union all
  select 'column|' || s.nspname || '.' || c.relname || '.' || a.attname
         || '|type=' || format_type(a.atttypid, a.atttypmod) || '|notnull=' || a.attnotnull
         || '|default=' || coalesce(pg_get_expr(d.adbin, d.adrelid), '')
         || '|acl=' || coalesce((select string_agg(x::text, ',' order by x::text)
                                   from unnest(a.attacl) x), '')
    from pg_attribute a
    join pg_class c on c.oid = a.attrelid
    join app_schemas s on s.oid = c.relnamespace
    left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum
   where c.relkind in ('r', 'p') and a.attnum > 0 and not a.attisdropped
  union all
  -- O PostgreSQL guarda uma constraint como árvore já interpretada e a imprime de volta com o
  -- agrupamento dele: "a BETWEEN 1 AND 3", escrito por um changeset, volta como ((a >= 1) AND (a <=
  -- 3)), e depois de uma restauração a mesma árvore pode sair com um par de parênteses a menos. Os
  -- parênteses são retirados antes da comparação; operadores, colunas, literais e a ordem deles
  -- continuam tendo de coincidir.
  select 'constraint|' || s.nspname || '.' || c.relname || '.' || k.conname
         || '|' || regexp_replace(pg_get_constraintdef(k.oid), '[()]', '', 'g')
    from pg_constraint k
    join pg_class c on c.oid = k.conrelid
    join app_schemas s on s.oid = c.relnamespace
  union all
  select 'index|' || i.schemaname || '.' || i.indexname || '|' || i.indexdef
    from pg_indexes i where i.schemaname in ('public', 'lookup', 'identity_profile')
  union all
  select 'policy|' || p.schemaname || '.' || p.tablename || '.' || p.policyname
         || '|cmd=' || p.cmd || '|permissive=' || p.permissive
         || '|roles=' || array_to_string(p.roles, ',')
         || '|using=' || coalesce(p.qual, '') || '|check=' || coalesce(p.with_check, '')
    from pg_policies p where p.schemaname in ('public', 'lookup', 'identity_profile')
  union all
  -- Funções de consulta: o corpo vira um hash, e os atributos de segurança aparecem por extenso.
  select 'function|' || s.nspname || '.' || p.oid::regprocedure::text
         || '|owner=' || pg_get_userbyid(p.proowner) || '|definer=' || p.prosecdef
         || '|volatility=' || p.provolatile::text || '|strict=' || p.proisstrict
         || '|config=' || coalesce(array_to_string(p.proconfig, ','), '')
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(p.proacl, acldefault('f', p.proowner))) a), '')
         || '|body_md5=' || md5(p.prosrc)
    from pg_proc p join app_schemas s on s.oid = p.pronamespace
  union all
  -- tgenabled 'O' é ligado; 'D' (desligado) tiraria em silêncio a proteção que só permite
  -- acréscimo.
  select 'trigger|' || s.nspname || '.' || c.relname || '|' || t.tgname
         || '|enabled=' || t.tgenabled::text || '|' || pg_get_triggerdef(t.oid)
    from pg_trigger t
    join pg_class c on c.oid = t.tgrelid
    join app_schemas s on s.oid = c.relnamespace
   where not t.tgisinternal
  union all
  select 'default_acl|' || pg_get_userbyid(d.defaclrole) || '|'
         || coalesce((select nspname from pg_namespace where oid = d.defaclnamespace), '*')
         || '|' || d.defaclobjtype::text || '|' || array_to_string(d.defaclacl, ',')
    from pg_default_acl d
)
select line from lines order by line;
