-- Data fingerprint of the application tables (VAL-03): for every table of the public schema, the
-- number of rows and an MD5 over the rows in a stable order. Comparing it between the source
-- (taken with the backup) and the restored database proves that every row came back unchanged,
-- including the Liquibase history, which is what keeps migrations from being re-applied.
--
-- Must run as the cluster administrator: Row-Level Security filters every other role, so a count
-- made as the application would only see the rows of one tenant, or none. Read only.
select format(
         'select %L || ''|rows='' || count(*) || ''|md5='' || coalesce(md5(string_agg(t::text, %L order by t::text)), ''-'') from %I.%I t',
         'table|' || schemaname || '.' || tablename, E'\n', schemaname, tablename)
  from pg_tables
 where schemaname = 'public'
 order by tablename
\gexec
