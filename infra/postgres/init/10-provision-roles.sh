#!/bin/sh
# Cria as roles de banco do Nexus SaaS. Executado uma vez pela imagem oficial do PostgreSQL quando o
# diretório de dados é inicializado (docker-entrypoint-initdb.d), com privilégios de superusuário.
#
# Por que aqui, e não em um changeset do Liquibase: roles são objetos do cluster e criá-las exige
# CREATEROLE. A role de migrations não pode ter esse privilégio, e por isso a criação de roles é
# assunto de infraestrutura. O mesmo script é montado pelos testes de integração, o que mantém uma
# definição só do modelo de privilégios.
#
#   nexus_migrator  é dona dos objetos do schema e executa o Liquibase (DDL). Sem BYPASSRLS.
#   nexus_app       role de execução da aplicação. Não é dona de nada, sem BYPASSRLS, DML só por
#                   concessões explícitas feitas pelas migrations.
#   nexus_lookup    dona, sem login, das funções SECURITY DEFINER restritas de consulta no schema
#                   lookup (ADR-002, ADR-013). Não é dona de mais nada e não pode criar nada.
#   nexus_profile_writer
#                   dona, sem login, da única função SECURITY DEFINER que registra o nome de
#                   exibição de uma identidade no login (ADR-015, GOV-27). Só pode ler o emissor e o
#                   subject das identidades, e mudar só o nome de exibição delas.
#   nexus_lifecycle dona, sem login, das funções SECURITY DEFINER que suspendem, reativam e
#                   inspecionam uma organização (ORG-04, GOV-35). Só pode mudar as colunas de
#                   situação da organização a que a transação está presa, inserir o histórico e o
#                   evento de auditoria, e ler o registro de operadores.
#   nexus_platform_operator
#                   grupo, sem login, dos operadores da plataforma: EXECUTE nessas funções e mais
#                   nada. Cada operador tem uma role de login individual, membro deste grupo, criada
#                   pelo administrador segundo o runbook; as funções identificam o operador por esse
#                   login (session_user), nunca por um argumento.
#   nexus_payment_operations
#                   dona, sem login, das funções SECURITY DEFINER com que uma pessoa trata um
#                   pagamento que a plataforma não conseguiu resolver (PAY-06, GOV-39). Pode
#                   registrar o que foi feito, cancelar um pagamento e suspender o período que um
#                   pagamento comprou; nunca pode confirmar um pagamento nem iniciar um período.
#   nexus_payment_operator
#                   grupo, sem login, dos operadores que tratam pagamentos: EXECUTE nessas funções e
#                   mais nada. Separado de nexus_platform_operator, para que tratar pagamentos e
#                   suspender organizações sejam concedidos a uma pessoa um de cada vez.
set -eu

: "${NEXUS_DB_MIGRATOR_PASSWORD:?NEXUS_DB_MIGRATOR_PASSWORD must be set}"
: "${NEXUS_DB_APP_PASSWORD:?NEXUS_DB_APP_PASSWORD must be set}"

# As senhas viajam como variáveis do psql e são citadas por ele (:'name'), nunca interpoladas pelo
# shell no texto SQL.
psql -v ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v migrator_password="$NEXUS_DB_MIGRATOR_PASSWORD" \
  -v app_password="$NEXUS_DB_APP_PASSWORD" <<'SQL'
create role nexus_migrator login password :'migrator_password'
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_app login password :'app_password'
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_lookup nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

create role nexus_profile_writer nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

-- The migration role must be able to make nexus_lookup the owner of the lookup functions, which
-- requires membership with SET. INHERIT FALSE: it may assume the role explicitly but does not
-- carry its privileges implicitly. ADMIN is not granted, so the migration role can never hand
-- nexus_lookup to anyone else (in particular not to nexus_app). Membership alone is not
-- sufficient: the new owner of a function also needs CREATE on the function's schema, which
-- nexus_lookup only receives inside the migration transaction that transfers the function
-- (ADR-013, alternative A2).
grant nexus_lookup to nexus_migrator with inherit false, set true;

-- Same arrangement for the display name writer (ADR-015): the migration role creates the function
-- and hands it over, without ever carrying the writer's privileges or passing the role on.
grant nexus_profile_writer to nexus_migrator with inherit false, set true;

-- Lifecycle of organizations (ORG-04, GOV-35): the owner of the functions, handed over by the
-- migration role the same way, and the operators' group, which only executes them. Neither can log
-- in; neither bypasses Row-Level Security. The group gets CONNECT below so that its members (the
-- operators' own logins) can open a session.
create role nexus_lifecycle nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_lifecycle to nexus_migrator with inherit false, set true;

create role nexus_platform_operator nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

-- Treatment of payments (PAY-06, GOV-39): the same arrangement, with roles of its own.
create role nexus_payment_operations nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_payment_operations to nexus_migrator with inherit false, set true;

create role nexus_payment_operator nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;

-- Schema of the restricted lookups that run before a tenant context exists (ADR-013, ISO-03).
-- Created here because creating a schema needs CREATE on the database, which the migration role
-- deliberately lacks; it is owned by the migration role so that every later change (functions,
-- grants) is an ordinary changeset. A new schema grants nothing to PUBLIC; the privileges the
-- runtime role receives on it are granted by the changeset that relies on them. The schema only
-- ever holds lookup functions: tables in it would escape the tenant isolation checks.
create schema lookup authorization nexus_migrator;

-- Schema of the display name writer (ADR-015). Separate from lookup because the lookup schema
-- holds only read-only functions, a rule the build enforces. It holds exactly one function.
create schema identity_profile authorization nexus_migrator;

-- Only the two login roles and the operators' groups may connect; PUBLIC loses CONNECT and
-- TEMPORARY on the application database and CONNECT on the maintenance databases, so the
-- application roles cannot open a session anywhere else in the cluster. Superusers are not
-- affected.
select format('revoke all on database %I from public', current_database()) \gexec
revoke connect on database postgres from public;
revoke connect on database template1 from public;
select format('grant connect on database %I to nexus_migrator, nexus_app,'
              ' nexus_platform_operator, nexus_payment_operator', current_database()) \gexec

-- Migrations own the schema so they can create objects and manage its privileges.
alter schema public owner to nexus_migrator;
SQL
