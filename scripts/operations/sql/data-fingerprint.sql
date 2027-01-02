-- Impressão digital dos dados das tabelas da aplicação (VAL-03): para cada tabela do schema public,
-- a quantidade de linhas e um MD5 das linhas numa ordem estável. Compará-la entre a origem (tirada
-- junto com o backup) e o banco restaurado prova que toda linha voltou sem mudança, inclusive o
-- histórico do Liquibase, que é o que impede migrations de serem aplicadas de novo.
--
-- Tem de rodar como o administrador do cluster: a Row-Level Security filtra toda outra role, então
-- uma contagem feita como a aplicação só veria as linhas de uma organização, ou nenhuma. Só
-- leitura.
select format(
         'select %L || ''|rows='' || count(*) || ''|md5='' || coalesce(md5(string_agg(t::text, %L order by t::text)), ''-'') from %I.%I t',
         'table|' || schemaname || '.' || tablename, E'\n', schemaname, tablename)
  from pg_tables
 where schemaname = 'public'
 order by tablename
\gexec
