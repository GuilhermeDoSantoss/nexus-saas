-- Conferências de catálogo, somente leitura, para quando há suspeita de vazamento entre tenants.
-- Procedimento: docs/operations/runbooks/tenant-context-leak-investigation.md
--
-- Execute com uma role que leia o catálogo de todos os schemas (no ambiente local, o superusuário
-- do contêiner de desenvolvimento). Nada é gravado e nenhuma linha de negócio é lida.
--
-- Um bloco marcado com "expected: no row" encontrou um defeito quando devolve linhas: não há o que
-- interpretar. As exceções revisadas estão escritas na própria consulta. Os blocos marcados com
-- "to be read by a person" são o inventário completo, para quem investiga.
--
-- TenantIsolationDiagnosticsIntegrationTest executa este arquivo no banco recém-migrado e com cada
-- defeito provocado. Uma migration que muda o que é saudável precisa mudar este arquivo junto; sem
-- isso, o diagnóstico acusaria um banco íntegro no meio de um incidente.
\pset pager off

\echo ==== 1. Roles with an attribute nobody approved (expected: no row)
-- SUPERUSER e BYPASSRLS ignoram toda policy, o que sozinho explica um vazamento. Entram na conta as
-- roles da plataforma e os logins de quem opera. Das nossas, só a aplicação e o job de migração
-- entram com login; as donas de funções restritas nunca.
select r.rolname, r.rolcanlogin, r.rolsuper, r.rolbypassrls, r.rolcreaterole, r.rolcreatedb,
       r.rolreplication
  from pg_roles r
 where (r.rolname like 'nexus\_%'
        or exists (select 1
                     from pg_auth_members m
                     join pg_roles granted on granted.oid = m.roleid
                    where m.member = r.oid and granted.rolname like 'nexus\_%'))
   and (r.rolsuper or r.rolbypassrls or r.rolcreaterole or r.rolcreatedb or r.rolreplication
        or (r.rolcanlogin and r.rolname like 'nexus\_%'
            and r.rolname not in ('nexus_app', 'nexus_migrator')))
 order by r.rolname;

\echo ==== 2. Role memberships nobody approved (expected: no row)
-- Ser membro de uma role é herdar, ou poder assumir, o que as policies liberam para ela. Aprovadas:
-- o job de migração nas donas das funções, sem herdar e sem repassar, e os logins de operação nos
-- dois grupos de operadores. A role da aplicação nunca é membro de nenhuma.
select granted.rolname as granted_role, member.rolname as member, m.admin_option,
       m.inherit_option, m.set_option
  from pg_auth_members m
  join pg_roles granted on granted.oid = m.roleid
  join pg_roles member on member.oid = m.member
 where (granted.rolname like 'nexus\_%' or member.rolname like 'nexus\_%')
   and not (member.rolname = 'nexus_migrator'
            and granted.rolname in ('nexus_lookup', 'nexus_profile_writer', 'nexus_lifecycle',
                                    'nexus_payment_operations')
            and not m.admin_option and not m.inherit_option)
   and not (granted.rolname in ('nexus_platform_operator', 'nexus_payment_operator')
            and member.rolname not like 'nexus\_%'
            and not m.admin_option)
 order by 1, 2;

\echo ==== 3. Persistent defaults for any app.* setting (expected: no row)
-- ALTER ROLE ... SET e ALTER DATABASE ... SET dariam um tenant a toda sessão nova, antes de
-- qualquer transação vincular o seu: o escopo por transação deixaria de proteger.
select coalesce(d.datname, '(all databases)') as database,
       coalesce(r.rolname, '(all roles)') as role,
       s.setconfig
  from pg_db_role_setting s
  left join pg_database d on d.oid = s.setdatabase
  left join pg_roles r on r.oid = s.setrole
 where exists (select 1 from unnest(s.setconfig) as c(entry) where c.entry like 'app.%');

\echo ==== 4. Application tables that are not fully protected (expected: no row)
-- Proteção completa é RLS habilitado, FORCE e ao menos uma policy. Sem FORCE a dona da tabela não é
-- filtrada. Vale para toda tabela, inclusive as globais e a de organizações, que não têm tenant_id.
-- Só as duas do Liquibase ficam de fora: não guardam dado de negócio, e a aplicação não as lê.
select n.nspname as schema, c.relname as table_name, pg_get_userbyid(c.relowner) as owner,
       c.relrowsecurity as rls_enabled, c.relforcerowsecurity as rls_forced,
       (select count(*) from pg_policy p where p.polrelid = c.oid) as policies
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
 where c.relkind in ('r', 'p')
   and n.nspname not in ('pg_catalog', 'information_schema')
   and (n.nspname, c.relname) not in (('public', 'databasechangelog'),
                                      ('public', 'databasechangeloglock'))
   and (not c.relrowsecurity
        or not c.relforcerowsecurity
        or not exists (select 1 from pg_policy p where p.polrelid = c.oid))
 order by 1, 2;

\echo ==== 5. Policies that let the application past the tenant comparison (expected: no row)
-- Policies permissivas se somam com OR: basta uma mais larga para abrir a tabela inteira. Aceitas,
-- em tudo o que alcança a role da aplicação (por nome ou por PUBLIC), só a comparação com o tenant
-- da transação e três exceções revisadas: a leitura do catálogo de planos, que é igual para todos,
-- e o registro, sem leitura, de uma identidade e de um pedido de criação de organização.
-- A expressão ausente vira texto vazio: com NULL a comparação não daria verdadeiro nem falso, e a
-- policy sem predicado, justamente a mais larga, sumiria do resultado.
with canonical as (
  select '(NULLIF(current_setting(''app.tenant_id''::text, true), ''''::text))::uuid)' as tenant
),
reaching as (
  select n.nspname as schema, c.relname as table_name, p.polname as policy, p.polcmd as command,
         coalesce(pg_get_expr(p.polqual, p.polrelid), '') as using_expression,
         coalesce(pg_get_expr(p.polwithcheck, p.polrelid), '') as check_expression
    from pg_policy p
    join pg_class c on c.oid = p.polrelid
    join pg_namespace n on n.oid = c.relnamespace
   where p.polpermissive
     and (0 = any (p.polroles) or 'nexus_app'::regrole = any (p.polroles))
)
select r.*
  from reaching r cross join canonical
 where not (r.command = '*'
            and r.using_expression
                = case r.table_name when 'tenants' then '(id = ' else '(tenant_id = ' end || tenant
            and r.check_expression = r.using_expression)
   and not (r.table_name = 'plans' and r.command = 'r' and r.using_expression = 'true')
   and not (r.table_name = 'identities' and r.command = 'a' and r.check_expression = 'true')
   and not (r.table_name = 'provisioning_requests' and r.command = 'a'
            and r.check_expression = '(organization_id = ' || tenant)
 order by 1, 2, 3;

\echo ==== 6. Functions that could be a way around the tenant (expected: no row)
-- SECURITY DEFINER roda com os privilégios da dona, não de quem chama: é o caminho legítimo entre
-- tenants, e só é seguro com dona sem login, search_path fixo e execução negada a PUBLIC. As
-- funções de operação agem sobre a organização que o operador nomeia: a aplicação nunca as executa.
select n.nspname as schema, p.oid::regprocedure as function,
       pg_get_userbyid(p.proowner) as owner, p.proconfig as settings,
       p.proacl::text as privileges
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
 where n.nspname not in ('pg_catalog', 'information_schema')
   and p.prosecdef
   and (pg_get_userbyid(p.proowner) not in ('nexus_lookup', 'nexus_profile_writer',
                                            'nexus_lifecycle', 'nexus_payment_operations')
        or p.proconfig is distinct from array['search_path=pg_catalog, pg_temp']
        or p.proacl is null
        or exists (select 1
                     from aclexplode(p.proacl) x
                    where x.grantee = 0
                       or (x.grantee = 'nexus_app'::regrole
                           and pg_get_userbyid(p.proowner) in ('nexus_lifecycle',
                                                               'nexus_payment_operations'))))
 order by 1, 2;

\echo ==== 7. Objects owned by the runtime role (expected: no row)
-- A dona de uma tabela pode remover as policies dela e, sem FORCE, nem é filtrada por elas.
select n.nspname as schema, c.relname as object, c.relkind as kind
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
 where c.relowner = 'nexus_app'::regrole;

\echo ==== 8. Sessions of the runtime role (to be read by a person)
-- Uma transação aberta por muito tempo mantém o tenant vinculado e prende uma conexão do pool. É um
-- sintoma a explicar, não um vazamento.
select pid, state, xact_start, now() - xact_start as transaction_age,
       left(query, 60) as last_statement
  from pg_stat_activity
 where usename = 'nexus_app'
 order by xact_start nulls last;

\echo ==== 9. Every application role and operator login (to be read by a person)
select r.rolname, r.rolcanlogin,
       array(select granted.rolname
               from pg_auth_members m
               join pg_roles granted on granted.oid = m.roleid
              where m.member = r.oid
              order by 1) as member_of
  from pg_roles r
 where r.rolname like 'nexus\_%'
    or exists (select 1
                 from pg_auth_members m
                 join pg_roles granted on granted.oid = m.roleid
                where m.member = r.oid and granted.rolname like 'nexus\_%')
 order by r.rolname;

\echo ==== 10. Every policy (to be read by a person)
-- As policies das outras roles só valem dentro das funções do bloco 11.
select c.relname as table_name, p.polname as policy, p.polpermissive as permissive,
       p.polcmd as command,
       array(select rolname from pg_roles where oid = any (p.polroles) order by 1) as roles,
       pg_get_expr(p.polqual, p.polrelid) as using_expression,
       pg_get_expr(p.polwithcheck, p.polrelid) as check_expression
  from pg_policy p
  join pg_class c on c.oid = p.polrelid
 order by 1, 2;

\echo ==== 11. Every function that runs with the privileges of its owner (to be read by a person)
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner,
       array(select x.grantee::regrole::text
               from aclexplode(p.proacl) x
              where x.grantee <> p.proowner
              order by 1) as executed_by
  from pg_proc p
  join pg_namespace n on n.oid = p.pronamespace
 where n.nspname not in ('pg_catalog', 'information_schema') and p.prosecdef
 order by 2, 1;
